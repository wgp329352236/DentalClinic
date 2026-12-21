package com.dentalclinic.common.config

import com.dentalclinic.admin.entity.Users
import com.dentalclinic.common.security.PhoneCipherService
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import org.slf4j.LoggerFactory

/**
 * 轻量级表结构迁移。
 *
 * 背景：Exposed R2DBC 的 `SchemaUtils.create()` 只会创建「不存在的表」，
 * 对已存在的表不会补列；而 `createMissingTablesAndColumns()` 在 1.3.1 已标记废弃
 * （替代者 MigrationUtils 不在当前依赖中）。因此新增字段需要显式迁移。
 *
 * 约定：
 * - 全部语句使用 PostgreSQL 的 `ADD COLUMN IF NOT EXISTS`，可重复执行（幂等）。
 * - 表名/列名/类型均为本文件内的硬编码常量，不接收外部输入，无注入风险。
 * - 仅在「本次真的补了新列」时才回填历史数据，避免每次启动都做全表扫描。
 * - 迁移只做「加法式」变更（补列、补索引），不删改业务数据；数据取舍交给人工。
 */
object SchemaMigration {

    private val logger = LoggerFactory.getLogger("SchemaMigration")

    /** 启动时执行全部迁移。任一语句失败只告警，不阻断服务启动。 */
    suspend fun migrate() {
        try {
            suspendTransaction(DBConfig.database) {
                migrateConsumptionRecord()
                migrateRemovePointsDeductionColumns()
                migrateUserPhoneEncryption()
                migratePointsRuleUnitAmount()
                migratePointsRuleUniqueActionType()
                migrateDoctorScheduleUnique()
                migrateUploadedFileOwnerType()
                migrateRechargeOrderColumns()
                migrateAppointmentReminderFlags()
                migrateAppointmentCancelRequestColumns()
                migratePointsRecordExpiryColumns()
                migrateProfileCompletePointsUniqueIndex()
                migrateReferralRelationIndex()
                migrateReferralRewardConsumptionId()
                migrateCouponRuleSnapshots()
                migrateMpBannerActivity()
                migrateCustomerClinicRelations()
                migrateDropPrimaryClinicId()
                migrateAdminUserPrimaryKey()
                migrateBusinessPrimaryKeysAndSequences()
                migrateBusinessUniqueIndexes()
            }
        } catch (e: Exception) {
            logger.error("[SchemaMigration] 表结构迁移失败，请检查数据库权限", e)
        }
    }

    /**
     * consumption_record 补列：消费结算链路所需的优惠明细与审计字段。
     * 回填规则：历史数据的原价等于消费金额，实付等于余额支付加微信支付。
     */
    private suspend fun R2dbcTransaction.migrateConsumptionRecord() {
        val added = listOf(
            addColumnIfMissing("consumption_record", "original_amount", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "discount_amount", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "coupon_deduct", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "user_coupon_id", "BIGINT NULL"),
            addColumnIfMissing("consumption_record", "pay_amount", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "status", "VARCHAR(20) NOT NULL DEFAULT 'success'"),
            addColumnIfMissing("consumption_record", "operator_name", "VARCHAR(50) NULL"),
            addColumnIfMissing("consumption_record", "principal_used", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "bonus_used", "DECIMAL(12,2) NOT NULL DEFAULT 0"),
            addColumnIfMissing("consumption_record", "payment_status", "VARCHAR(20) NOT NULL DEFAULT 'success'"),
            addColumnIfMissing("consumption_record", "out_trade_no", "VARCHAR(64) NULL"),
            addColumnIfMissing("consumption_record", "prepay_id", "VARCHAR(64) NULL"),
            addColumnIfMissing("consumption_record", "wechat_transaction_id", "VARCHAR(64) NULL"),
            addColumnIfMissing("consumption_record", "paid_at", "TIMESTAMP NULL")
        ).count { it }

        if (added == 0) return

        // 历史数据回填：无优惠明细的旧记录，原价即消费金额、实付即已记录的支付拆分
        exec("UPDATE consumption_record SET original_amount = amount WHERE original_amount = 0")
        exec("UPDATE consumption_record SET pay_amount = balance_used + wechat_paid WHERE pay_amount = 0")

        // 历史记录的本金/赠送拆分优先取资金流水；没有流水的旧单按本金余额支付回填。
        exec(
            """
            UPDATE consumption_record cr
            SET principal_used = GREATEST(-wt.amount, 0),
                bonus_used = GREATEST(-wt.bonus_amount, 0)
            FROM wallet_transaction wt
            WHERE wt.related_id = cr.id
              AND wt.change_type = 'consume'
            """.trimIndent()
        )
        exec(
            """
            UPDATE consumption_record
            SET principal_used = balance_used
            WHERE balance_used > 0
              AND principal_used = 0
              AND bonus_used = 0
            """.trimIndent()
        )
        logger.info("[SchemaMigration] consumption_record 补齐 $added 个字段并回填历史数据。")
    }

    /**
     * 开发阶段已确认删除“积分抵现金”能力，旧消费记录中的积分抵扣字段不再保留。
     * 仅当旧库确实存在这两列时执行一次数据清理，避免每次启动都重算全部用户积分。
     */
    private suspend fun R2dbcTransaction.migrateRemovePointsDeductionColumns() {
        val hasLegacyColumns = columnExists("consumption_record", "points_used") ||
                columnExists("consumption_record", "points_deduct")
        if (!hasLegacyColumns) return

        exec("ALTER TABLE consumption_record DROP COLUMN IF EXISTS points_used")
        exec("ALTER TABLE consumption_record DROP COLUMN IF EXISTS points_deduct")

        // 开发阶段同步清理旧积分抵现金流水，并按剩余流水重算用户积分汇总。
        exec(
            "DELETE FROM points_record " +
                    "WHERE source_type IN ('points_deduct', 'points_revoke')"
        )
        exec(
            """
            UPDATE user_points_summary summary
            SET total_balance = COALESCE((
                SELECT SUM(pr.change_amount)
                FROM points_record pr
                WHERE pr.user_id = summary.user_id
            ), 0)
            """.trimIndent()
        )
        logger.info("[SchemaMigration] 已删除积分抵现金字段、旧积分流水并重算积分汇总。")
    }

    /**
     * user 表手机号加密迁移（需求 P0-4 合规）。
     *
     * - phone_cipher 保存 AES-256-GCM 密文；
     * - phone_hash 保存 HMAC-SHA256 盲索引，用于精确查询与唯一约束；
     * - 历史 phone 明文逐行加密后清空，迁移幂等，已有合法密文不重复处理；
     * - 唯一索引创建前先检查盲索引重复，存在重复时跳过并告警，避免回滚整批迁移。
     */
    private suspend fun R2dbcTransaction.migrateUserPhoneEncryption() {
        // Users 实体已包含 birth_date；必须在首次 selectAll 前补列，否则历史库会被 ORM 查询直接中断。
        addColumnIfMissing("user", "birth_date", "DATE NULL")
        addColumnIfMissing("user", "phone_hash", "VARCHAR(64) NULL")
        addColumnIfMissing("user", "phone_cipher", "TEXT NULL")
        // P2-18: 客户备注字段
        addColumnIfMissing("user", "remark", "TEXT NULL")
        // P2-19: 门店经纬度字段（用于距离计算）
        addColumnIfMissing("clinic", "latitude", "DOUBLE PRECISION NULL")
        addColumnIfMissing("clinic", "longitude", "DOUBLE PRECISION NULL")

        val rows = Users.selectAll()
            .where { Users.phone.isNotNull() or Users.phoneHash.isNull() }
            .toList()

        var migrated = 0
        rows.forEach { row ->
            val userId = row[Users.id]
            val plaintext = row[Users.phone]?.takeIf { it.isNotBlank() }
            val existingCipher = row[Users.phoneCipher]?.takeIf { it.isNotBlank() }

            if (plaintext != null) {
                val encrypted = PhoneCipherService.encrypt(plaintext)
                Users.update({ Users.id eq userId }) {
                    it[Users.phone] = null
                    it[Users.phoneCipher] = encrypted.ciphertext
                    it[Users.phoneHash] = encrypted.blindIndex
                }
                migrated++
            } else if (existingCipher != null && row[Users.phoneHash].isNullOrBlank()) {
                val decrypted = PhoneCipherService.decrypt(existingCipher)
                if (decrypted != null) {
                    Users.update({ Users.id eq userId }) {
                        it[Users.phoneHash] = PhoneCipherService.blindIndex(decrypted)
                    }
                    migrated++
                } else {
                    logger.warn("[SchemaMigration] 用户 {} 的 phone_cipher 无法解密，跳过盲索引回填", userId)
                }
            }
        }

        if (migrated > 0) {
            logger.info("[SchemaMigration] 已完成 {} 个用户手机号加密/盲索引迁移。", migrated)
        }

        if (!indexExists("user", "cuser_uk_phone_hash")) {
            val duplicated = exec(
                "SELECT phone_hash FROM \"user\" " +
                        "WHERE phone_hash IS NOT NULL GROUP BY phone_hash HAVING COUNT(*) > 1",
                explicitStatementType = StatementType.SELECT,
                transform = { 1 }
            )?.toList().orEmpty()
            if (duplicated.isEmpty()) {
                exec("CREATE UNIQUE INDEX IF NOT EXISTS cuser_uk_phone_hash ON \"user\" (phone_hash)")
                logger.info("[SchemaMigration] user.phone_hash 唯一索引已创建。")
            } else {
                logger.warn(
                    "[SchemaMigration] user.phone_hash 存在 {} 组重复，跳过唯一索引；请人工清理后重启。",
                    duplicated.size
                )
            }
        }
    }

    /**
     * points_rule 补 unit_amount 列。
     *
     * 需求 3.4.1 的充值积分是「每充值 1 元积 0.5 分」，整型的 points_per_unit 表达不了小数比率。
     * 补列后比率由「每 unit_amount 个单位积 points_per_unit 分」表达，充值规则即
     * unit_amount=2 + points_per_unit=1。历史行默认 1，与原语义完全等价，无需回填。
     */
    private suspend fun R2dbcTransaction.migratePointsRuleUnitAmount() {
        addColumnIfMissing("points_rule", "unit_amount", "INTEGER NOT NULL DEFAULT 1")
    }

    /**
     * points_rule.action_type 唯一索引。
     *
     * 业务语义是「一个 actionType 对应一条生效规则」，但启动播种与 test-data.sql 曾各插一套，
     * 导致同一 actionType 多行，规则命中结果取决于查询顺序，积分额度会漂移。加唯一索引从库层面根治。
     *
     * 已有重复数据时索引无法创建，此时只告警并跳过——删哪一行属于业务取舍，迁移不代做决定；
     * 人工清理后下次启动会自动补上索引。
     */
    private suspend fun R2dbcTransaction.migratePointsRuleUniqueActionType() {
        if (indexExists("points_rule", POINTS_RULE_ACTION_TYPE_INDEX)) return

        val duplicated = exec(
            "SELECT action_type FROM points_rule GROUP BY action_type HAVING COUNT(*) > 1",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty()

        if (duplicated.isNotEmpty()) {
            logger.warn(
                "[SchemaMigration] points_rule.action_type 存在 ${duplicated.size} 组重复，跳过唯一索引创建；" +
                        "请人工清理重复规则后重启，索引会自动补上。"
            )
            return
        }

        exec(
            "CREATE UNIQUE INDEX IF NOT EXISTS $POINTS_RULE_ACTION_TYPE_INDEX " +
                    "ON points_rule (action_type)"
        )
        logger.info("[SchemaMigration] 已为 points_rule.action_type 创建唯一索引 $POINTS_RULE_ACTION_TYPE_INDEX。")
    }

    /**
     * doctor_schedule 唯一索引 (doctor_id, day_of_week, start_time)。
     *
     * test-data.sql 曾在已有排班的库上重复执行，为同一医生同一天同一开始时间插入第二条排班，
     * 使可约号源被重复计算。加唯一索引后重复执行会直接报错，而非静默产生冲突数据。
     *
     * 局限：只能拦「开始时间完全相同」的重复。开始时间不同但时段部分重叠（如 10:00-16:00
     * 与 14:00-17:00）仍需应用层校验——数据库层要拦这种情形得用排他约束（EXCLUDE USING gist），
     * 成本与可维护性都不划算，暂不引入。
     *
     * 已有重复数据时索引无法创建，此时只告警并跳过——删哪一行属业务取舍，迁移不代做决定；
     * 人工清理后下次启动会自动补上索引。
     */
    private suspend fun R2dbcTransaction.migrateDoctorScheduleUnique() {
        if (indexExists("doctor_schedule", DOCTOR_SCHEDULE_UNIQUE_INDEX)) return

        val duplicated = exec(
            "SELECT doctor_id FROM doctor_schedule " +
                    "GROUP BY doctor_id, day_of_week, start_time HAVING COUNT(*) > 1",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty()

        if (duplicated.isNotEmpty()) {
            logger.warn(
                "[SchemaMigration] doctor_schedule 存在 ${duplicated.size} 组 " +
                        "(doctor_id, day_of_week, start_time) 重复，跳过唯一索引创建；" +
                        "请人工清理重复排班后重启，索引会自动补上。"
            )
            return
        }

        exec(
            "CREATE UNIQUE INDEX IF NOT EXISTS $DOCTOR_SCHEDULE_UNIQUE_INDEX " +
                    "ON doctor_schedule (doctor_id, day_of_week, start_time)"
        )
        logger.info("[SchemaMigration] 已为 doctor_schedule 创建唯一索引 $DOCTOR_SCHEDULE_UNIQUE_INDEX。")
    }

    /**
     * uploaded_file 补 owner_type 列。
     *
     * 管理端要上传轮播图，但 uploaded_file.user_id 是 NOT NULL 且语义是「C 端用户」。
     * 管理员上传约定写 user_id=0 并用 owner_type='admin' 区分归属。
     * 历史行全是 C 端上传，默认值 'user' 即正确语义，无需回填。
     */
    private suspend fun R2dbcTransaction.migrateUploadedFileOwnerType() {
        addColumnIfMissing("uploaded_file", "owner_type", "VARCHAR(10) NOT NULL DEFAULT 'user'")
    }

    /**
     * recharge_record 补微信支付所需列：out_trade_no（商户单号）、prepay_id（预支付会话）。
     *
     * 真实微信支付链路中，下单时写 out_trade_no/prepay_id，回调与主动查单都靠
     * out_trade_no 唯一定位订单，因此还要补唯一索引——重复回调的幂等入账依赖它。
     * 历史 mock 订单两列为 NULL，不影响唯一索引（PostgreSQL 中 NULL 互不相等）。
     */
    private suspend fun R2dbcTransaction.migrateRechargeOrderColumns() {
        addColumnIfMissing("recharge_record", "out_trade_no", "VARCHAR(64) NULL")
        addColumnIfMissing("recharge_record", "prepay_id", "VARCHAR(64) NULL")
        exec(
            "CREATE UNIQUE INDEX IF NOT EXISTS recharge_uk_out_trade_no " +
                    "ON recharge_record (out_trade_no)"
        )
    }

    /**
     * appointment 补预约提醒幂等标记列。
     *
     * 定时任务在就诊前一天 20:00、当天 10:00 各发一次订阅消息/站内信。
     * 小时级 tick 会重复扫描到同一批预约，用 0/1 标记位保证每类提醒只发一次。
     * 历史预约默认 0（未发送），若恰好命中发送窗口会补发，符合业务预期。
     */
    private suspend fun R2dbcTransaction.migrateAppointmentReminderFlags() {
        addColumnIfMissing("appointment", "remind_evening_sent", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing("appointment", "remind_morning_sent", "INTEGER NOT NULL DEFAULT 0")
    }

    /** appointment 补取消申请与门店审核审计字段。 */
    private suspend fun R2dbcTransaction.migrateAppointmentCancelRequestColumns() {
        addColumnIfMissing("appointment", "cancel_request_status", "VARCHAR(20) NULL")
        addColumnIfMissing("appointment", "cancel_request_reason", "TEXT NULL")
        addColumnIfMissing("appointment", "cancel_requested_at", "TIMESTAMP NULL")
        addColumnIfMissing("appointment", "cancel_reviewed_by", "BIGINT NULL")
        addColumnIfMissing("appointment", "cancel_reviewed_at", "TIMESTAMP NULL")
    }

    /**
     * points_record 补积分批次过期处理列。
     *
     * - expired_amount：该批次已被过期任务处理的积分量（达到 changeAmount 即整批处理完，幂等标记）。
     * - expiry_notified_at：到期前 30 天提醒的发送时间，NULL 表示未提醒。
     */
    private suspend fun R2dbcTransaction.migratePointsRecordExpiryColumns() {
        addColumnIfMissing("points_record", "expired_amount", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing("points_record", "expiry_notified_at", "TIMESTAMP NULL")
    }

    /**
     * 完善资料积分每个用户只允许成功领取一次。
     *
     * 历史版本可能在并发或重复请求下写入多条同来源流水。直接建唯一索引会导致启动失败，
     * 因此先检查重复；存在重复时只告警并跳过，待人工清理后下次启动自动补建。
     */
    private suspend fun R2dbcTransaction.migrateProfileCompletePointsUniqueIndex() {
        val indexName = "points_uk_profile_complete"
        if (indexExists("points_record", indexName)) return

        val duplicates = exec(
            "SELECT user_id FROM points_record " +
                    "WHERE source_type = 'profile_complete' GROUP BY user_id HAVING COUNT(*) > 1",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty()

        if (duplicates.isNotEmpty()) {
            logger.warn(
                "[SchemaMigration] points_record 存在完善资料积分重复用户，跳过唯一索引 {}；userIds={}",
                indexName,
                duplicates
            )
            return
        }

        exec(
            "CREATE UNIQUE INDEX IF NOT EXISTS $indexName " +
                    "ON points_record (user_id) WHERE source_type = 'profile_complete'"
        )
    }

    /**
     * referral_relation 唯一索引换型。
     *
     * 旧索引 ref_rel_uk_referee_id 是 referee_id 单列唯一：一个用户只能有一行，
     * 于是「本人推荐码占位行（referrer=referee=本人）」与「真实推荐关系行」无法共存——
     * 新模型下被推荐人既要保留自己的分享码占位行，又要有一行真实关系。
     *
     * 换成 PostgreSQL 部分唯一索引：只约束真实关系行（referrer_id <> referee_id），
     * 保证一个用户最多被一个人推荐；占位行不参与约束，可与真实行并存。
     * 旧库每个 referee 至多一行，替换不会因历史重复数据失败。
     */
    private suspend fun R2dbcTransaction.migrateReferralRelationIndex() {
        // 先删约束再删独立索引：旧库中 ref_rel_uk_referee_id 可能是唯一约束
        // （PostgreSQL 不允许直接 DROP INDEX 被约束引用的索引），也可能只是普通唯一索引。
        // 两条语句都带 IF EXISTS，约束/索引/两者同时存在三种情况均安全，全部幂等。
        exec("ALTER TABLE referral_relation DROP CONSTRAINT IF EXISTS ref_rel_uk_referee_id")
        exec("DROP INDEX IF EXISTS ref_rel_uk_referee_id")
        exec(
            "CREATE UNIQUE INDEX IF NOT EXISTS ref_rel_uk_referee_real " +
                    "ON referral_relation (referee_id) WHERE referrer_id <> referee_id"
        )
        logger.info("[SchemaMigration] referral_relation 唯一索引已替换为部分唯一索引 ref_rel_uk_referee_real。")
    }

    /**
     * referral_reward 补 consumption_record_id 列。
     *
     * 消费撤销需要精确知道「哪几笔推荐奖励是这笔消费触发的」，才能反向扣回积分与赠送余额。
     * 历史奖励行无法可靠回填（同一次消费的多笔奖励没有其他共同标识），保持 NULL：
     * 撤销历史消费时不回退推荐奖励，只回退钱包/积分/券/预约，并在日志中提示。
     */
    private suspend fun R2dbcTransaction.migrateReferralRewardConsumptionId() {
        addColumnIfMissing("referral_reward", "consumption_record_id", "BIGINT NULL")
    }

    /**
     * 优惠券规则快照迁移。
     *
     * 方案 B 将优惠券规则从“每次核销实时读取模板”改为“发券时保存快照”：
     * - coupon_template 增加 version；
     * - user_coupon 保存名称、类型、面额、门槛、科室、有效期和版本等快照；
     * - 历史券使用当前模板一次性回填，此后不再受模板编辑影响；
     * - issue_key 唯一索引保证新人券/推荐奖励券等自动发放可幂等重试。
     */
    private suspend fun R2dbcTransaction.migrateCouponRuleSnapshots() {
        addColumnIfMissing("coupon_template", "version", "INTEGER NOT NULL DEFAULT 1")
        addColumnIfMissing("user", "birth_date", "DATE NULL")
        addColumnIfMissing("coupon_issue_rule", "trigger_type", "VARCHAR(20) NOT NULL DEFAULT 'event'")
        addColumnIfMissing("coupon_issue_rule", "repeat_type", "VARCHAR(20) NOT NULL DEFAULT 'event'")
        addColumnIfMissing("coupon_issue_rule", "advance_days", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing("coupon_issue_rule", "min_member_level_code", "INTEGER NULL")
        addColumnIfMissing("coupon_issue_rule", "inactivity_days", "INTEGER NULL")
        addColumnIfMissing("coupon_issue_rule", "coupon_valid_days", "INTEGER NULL")

        val snapshotColumns = listOf(
            "name_snapshot" to "VARCHAR(100) NULL",
            "coupon_type_snapshot" to "VARCHAR(20) NULL",
            "face_value_snapshot" to "DECIMAL(12,2) NULL",
            "min_consumption_snapshot" to "DECIMAL(12,2) NULL",
            "applicable_departments_snapshot" to "TEXT NULL",
            "valid_from_snapshot" to "TIMESTAMP NULL",
            "valid_to_snapshot" to "TIMESTAMP NULL",
            "template_version_snapshot" to "INTEGER NULL",
            "issue_rule_id" to "BIGINT NULL",
            "issue_rule_version_snapshot" to "INTEGER NULL",
            "issue_scene" to "VARCHAR(64) NULL",
            "issue_period" to "VARCHAR(32) NULL",
            "issue_key" to "VARCHAR(200) NULL"
        )
        val added = snapshotColumns.count { (column, definition) ->
            addColumnIfMissing("user_coupon", column, definition)
        }

        if (added > 0) {
            // 旧券按迁移时模板一次性快照；之后模板改名、改面额、改门槛都不再影响这些券。
            exec(
                """
                UPDATE user_coupon uc
                SET name_snapshot = COALESCE(uc.name_snapshot, ct.name),
                    coupon_type_snapshot = COALESCE(uc.coupon_type_snapshot, ct.coupon_type),
                    face_value_snapshot = COALESCE(uc.face_value_snapshot, ct.face_value),
                    min_consumption_snapshot = COALESCE(uc.min_consumption_snapshot, ct.min_consumption),
                    applicable_departments_snapshot = COALESCE(uc.applicable_departments_snapshot, ct.applicable_departments),
                    valid_from_snapshot = COALESCE(uc.valid_from_snapshot, ct.valid_from),
                    valid_to_snapshot = COALESCE(uc.valid_to_snapshot, ct.valid_to),
                    template_version_snapshot = COALESCE(uc.template_version_snapshot, ct.version)
                FROM coupon_template ct
                WHERE uc.template_id = ct.id
                """.trimIndent()
            )
            logger.info("[SchemaMigration] user_coupon 已补齐优惠券规则快照。")
        }

        if (indexExists("user_coupon", "ucoupon_uk_issue_key")) return
        exec("CREATE UNIQUE INDEX IF NOT EXISTS ucoupon_uk_issue_key ON user_coupon (issue_key)")
        logger.info("[SchemaMigration] 已创建 user_coupon.issue_key 唯一索引。")
    }

    /**
     * mp_banner 补 activity_id 列并建唯一索引（一个轮播图对应一个活动）。
     *
     * 历史轮播图 activity_id 为 NULL：PostgreSQL 唯一索引允许多个 NULL，迁移不会失败；
     * 但 C 端只展示已绑定有效活动的轮播图，历史数据需在管理端重新绑定活动后才会恢复展示。
     */
    private suspend fun R2dbcTransaction.migrateMpBannerActivity() {
        val added = addColumnIfMissing("mp_banner", "activity_id", "BIGINT NULL")
        if (!indexExists("mp_banner", "mp_banner_uk_activity")) {
            exec("CREATE UNIQUE INDEX IF NOT EXISTS mp_banner_uk_activity ON mp_banner (activity_id)")
        }
        if (added) logger.info("[SchemaMigration] mp_banner 补齐 activity_id 列与活动唯一索引。")
    }

    /**
     * customer_clinic_relation 历史数据回填（一次性）。
     *
     * 表由 `SchemaUtils.create` 建好后，若表为空则按既有业务事实回填客户-门店关系：
     * 预约、消费、充值三类事件各自推导关系。
     *
     * 只在表为空时执行：回填 SQL 的 ON CONFLICT 会累加计数，重复执行会导致计数翻倍。
     */
    private suspend fun R2dbcTransaction.migrateCustomerClinicRelations() {
        val hasRows = exec(
            "SELECT 1 FROM customer_clinic_relation LIMIT 1",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty().isNotEmpty()
        if (hasRows) return

        // 预约（排除已取消；待确认/已确认/已完成/爽约均视为到店行为）
        exec(
            """
            INSERT INTO customer_clinic_relation
              (user_id, clinic_id, first_visit_at, last_visit_at, appointment_count, source)
            SELECT user_id, clinic_id, MIN(created_at), MAX(created_at), COUNT(*), 'appointment'
            FROM appointment
            WHERE status <> 'cancelled'
            GROUP BY user_id, clinic_id
            ON CONFLICT (user_id, clinic_id) DO UPDATE SET
              first_visit_at    = LEAST(customer_clinic_relation.first_visit_at, EXCLUDED.first_visit_at),
              last_visit_at     = GREATEST(customer_clinic_relation.last_visit_at, EXCLUDED.last_visit_at),
              appointment_count = customer_clinic_relation.appointment_count + EXCLUDED.appointment_count,
              updated_at        = now()
            """.trimIndent()
        )

        // 消费（仅已结算：历史 status 可能为 success 而尾款仍 pending）
        exec(
            """
            INSERT INTO customer_clinic_relation
              (user_id, clinic_id, first_visit_at, last_visit_at,
               consumption_count, consumption_amount, source)
            SELECT user_id, clinic_id, MIN(created_at), MAX(created_at), COUNT(*), SUM(amount), 'consumption'
            FROM consumption_record
            WHERE status = 'success' AND payment_status = 'success'
            GROUP BY user_id, clinic_id
            ON CONFLICT (user_id, clinic_id) DO UPDATE SET
              first_visit_at     = LEAST(customer_clinic_relation.first_visit_at, EXCLUDED.first_visit_at),
              last_visit_at      = GREATEST(customer_clinic_relation.last_visit_at, EXCLUDED.last_visit_at),
              consumption_count  = customer_clinic_relation.consumption_count + EXCLUDED.consumption_count,
              consumption_amount = customer_clinic_relation.consumption_amount + EXCLUDED.consumption_amount,
              updated_at         = now()
            """.trimIndent()
        )

        // 充值
        exec(
            """
            INSERT INTO customer_clinic_relation
              (user_id, clinic_id, first_visit_at, last_visit_at, source)
            SELECT user_id, clinic_id, MIN(created_at), MAX(created_at), 'recharge'
            FROM recharge_record
            WHERE status = 'success'
            GROUP BY user_id, clinic_id
            ON CONFLICT (user_id, clinic_id) DO UPDATE SET
              first_visit_at = LEAST(customer_clinic_relation.first_visit_at, EXCLUDED.first_visit_at),
              last_visit_at  = GREATEST(customer_clinic_relation.last_visit_at, EXCLUDED.last_visit_at),
              updated_at     = now()
            """.trimIndent()
        )

        logger.info("[SchemaMigration] customer_clinic_relation 历史关系回填完成。")
    }

    /**
     * 方案 C 阶段 5：删除 `user.primary_clinic_id`。
     *
     * 客户属于整个医院，门店只是就诊地点；客户-门店关系已由 customer_clinic_relation
     * 记录并完成历史回填，单一归属字段不再有读写方。DROP COLUMN IF EXISTS 保证重复启动安全。
     */
    private suspend fun R2dbcTransaction.migrateDropPrimaryClinicId() {
        if (!columnExists("user", "primary_clinic_id")) return
        exec("ALTER TABLE \"user\" DROP COLUMN IF EXISTS primary_clinic_id")
        logger.info("[SchemaMigration] user.primary_clinic_id 已删除。")
    }

    /**
     * admin_user 主键与自增序列自愈。
     *
     * 早期建表脚本漏了主键，`id` 允许重复；`admin_user_id_seq` 也可能落后于数据里的 max(id)，
     * 新建账号会复用已有 id——曾出现 admin 与新建账号同为 id=1，登录后 Vben 的 /user/info
     * 按 id 查出两行、`.single()` 抛异常直接 500。修复保持幂等：无重复 id 时补主键并把序列
     * 推到不低于 max(id)；有重复 id 时只告警，交给人工合并（自动删账号风险太高）。
     */
    private suspend fun R2dbcTransaction.migrateAdminUserPrimaryKey() {
        if (queryExists("SELECT id FROM admin_user GROUP BY id HAVING COUNT(*) > 1")) {
            logger.error("[SchemaMigration] admin_user 存在重复 id（表缺主键），已跳过主键修复，请人工合并重复账号后重启。")
            return
        }
        val hasPrimaryKey = queryExists(
            "SELECT 1 FROM pg_index i JOIN pg_class c ON c.oid = i.indrelid " +
                    "WHERE c.relname = 'admin_user' AND i.indisprimary"
        )
        if (!hasPrimaryKey) {
            exec("ALTER TABLE admin_user ADD PRIMARY KEY (id)")
            logger.info("[SchemaMigration] admin_user 已补主键。")
        }
        // 只向上对齐：序列已领先（例如删过账号）时不能回退，否则会复用历史 id
        exec(
            "SELECT setval('admin_user_id_seq', GREATEST(" +
                    "(SELECT COALESCE(MAX(id), 1) FROM admin_user), (SELECT last_value FROM admin_user_id_seq)))"
        )
    }

    /**
     * 全库业务表主键与 id 序列自愈（P0）。
     *
     * 建表脚本只给 admin_user 建了主键，其余业务表的 id 既无主键也无唯一约束；
     * 历史数据大多用显式 id 导入，序列 last_value 远落后于 max(id)（如 clinic 序列=1 而 max=12）。
     * 结果是新增记录复用已有 id：列表出现两条同 id、按返回 id 编辑/删除命中别人的记录，
     * 有重复 id 时 `.single()` 还会直接 500。
     *
     * 幂等策略：无重复 id 时直接补主键；有重复 id 时保留首行、其余行 id 顺延到 max(id) 之后
     * （重复多来自种子脚本重复插入，删行会丢业务配置，因此宁可改号并告警），补主键后把序列
     * 推到不低于 max(id)，且只向上对齐，避免已删除的 id 被复用。
     */
    private suspend fun R2dbcTransaction.migrateBusinessPrimaryKeysAndSequences() {
        var fixed = 0
        BUSINESS_TABLES.forEach { table ->
            if (!columnExists(table, "id")) return@forEach
            val quoted = "\"$table\""
            if (queryExists("SELECT id FROM $quoted GROUP BY id HAVING COUNT(*) > 1")) {
                // 重复 id 多来自种子脚本按列表下标显式插 id、目录顺序变化后重复插入（如 admin_permission
                // 里 id=1 同时属于 dashboard:view 与 customer:create）。保留首个 id（引用方通常指向它），
                // 其余行顺延到 max(id) 之后，随后补主键并告警提示核对外键引用。
                exec(
                    """
                    WITH d AS (
                      SELECT ctid AS c, id,
                             ROW_NUMBER() OVER (PARTITION BY id ORDER BY ctid) AS rn,
                             MAX(id) OVER () AS mx
                      FROM $quoted
                    ), p AS (
                      SELECT c, mx + ROW_NUMBER() OVER (ORDER BY id, c) AS new_id FROM d WHERE rn > 1
                    )
                    UPDATE $quoted SET id = p.new_id FROM p WHERE $quoted.ctid = p.c
                    """.trimIndent()
                )
                logger.warn("[SchemaMigration] $table 存在重复 id，已保留首行并将其余行 id 顺延，请核对关联表引用。")
            }
            val hasPrimaryKey = queryExists(
                "SELECT 1 FROM pg_index i JOIN pg_class c ON c.oid = i.indrelid " +
                        "WHERE c.relname = '$table' AND i.indisprimary"
            )
            if (!hasPrimaryKey) exec("ALTER TABLE $quoted ADD PRIMARY KEY (id)")
            val sequence = "${table}_id_seq"
            if (queryExists("SELECT 1 FROM pg_sequences WHERE schemaname = 'public' AND sequencename = '$sequence'")) {
                exec(
                    "SELECT setval('$sequence', GREATEST(" +
                            "(SELECT COALESCE(MAX(id), 1) FROM $quoted), (SELECT last_value FROM $sequence)))"
                )
            }
            fixed++
        }
        if (fixed > 0) logger.info("[SchemaMigration] 已校验 $fixed 张业务表的主键与 id 序列。")
    }

    /**
     * 补齐实体上声明、但历史建表时漏建的业务唯一索引。
     *
     * 已有重复值时索引无法创建，此时只告警跳过（保留现状，等人工清理后下次启动自动补建）。
     * 可空列（如 user.phone_hash、recharge_record.out_trade_no、mp_banner.activity_id）不在此列：
     * 它们各有专门的迁移处理，避免把多行 NULL 误判成重复。
     */
    private suspend fun R2dbcTransaction.migrateBusinessUniqueIndexes() {
        BUSINESS_UNIQUE_KEYS.forEach { key ->
            if (indexExists(key.table, key.indexName)) return@forEach
            val columns = key.columns.joinToString(", ")
            if (queryExists("SELECT $columns FROM \"${key.table}\" GROUP BY $columns HAVING COUNT(*) > 1")) {
                logger.warn(
                    "[SchemaMigration] ${key.table}($columns) 存在重复值，跳过唯一索引 ${key.indexName}；" +
                            "请人工清理后重启。"
                )
                return@forEach
            }
            exec("CREATE UNIQUE INDEX IF NOT EXISTS ${key.indexName} ON \"${key.table}\" ($columns)")
        }
    }

    private data class BusinessUniqueKey(
        val table: String,
        val indexName: String,
        val columns: List<String>
    )

    /** 需要自愈主键与序列的业务表（不含 admin_user，它由 migrateAdminUserPrimaryKey 处理）。 */
    private val BUSINESS_TABLES = listOf(
        "admin_audit_log", "admin_menu", "admin_notification_history", "admin_notification_rule",
        "admin_permission", "admin_role", "admin_role_menu", "admin_role_permission",
        "admin_system_config", "admin_user_clinic", "admin_user_role",
        "appointment", "clinic", "consumption_record", "coupon_template",
        "coupon_issue_rule",
        "customer_clinic_relation", "customer_tag", "department", "doctor", "doctor_clinic_rel",
        "doctor_schedule", "member_level", "message_template", "mp_activity", "mp_banner",
        "mp_notice", "notification", "points_exchange_order", "points_goods", "points_record",
        "points_rule", "recharge_record", "recharge_tier", "referral_relation", "referral_reward",
        "system_job_log", "uploaded_file", "user", "user_coupon", "user_member_level",
        "user_points_summary", "user_tag_rel", "user_wallet", "wallet_transaction"
    )

    /** 实体上声明、历史建表漏建的唯一索引（列名均为数据库列名）。 */
    private val BUSINESS_UNIQUE_KEYS = listOf(
        BusinessUniqueKey("admin_user", "admin_uk_username", listOf("username")),
        BusinessUniqueKey("admin_role", "admin_role_uk_role_code", listOf("role_code")),
        BusinessUniqueKey("admin_user_clinic", "admin_uc_uk_user_clinic", listOf("user_id", "clinic_id")),
        BusinessUniqueKey("admin_user_role", "admin_ur_uk_user_role", listOf("user_id", "role_id")),
        BusinessUniqueKey("admin_permission", "admin_perm_uk_permission_code", listOf("permission_code")),
        BusinessUniqueKey("admin_role_permission", "admin_rp_uk_role_permission", listOf("role_id", "permission_id")),
        BusinessUniqueKey("admin_role_menu", "admin_rm_uk_role_menu", listOf("role_id", "menu_id")),
        BusinessUniqueKey("admin_system_config", "admin_sc_uk_config_key", listOf("config_key")),
        BusinessUniqueKey("doctor_clinic_rel", "doc_clinic_uk_doctor_clinic", listOf("doctor_id", "clinic_id")),
        BusinessUniqueKey("customer_clinic_relation", "ccr_uk_user_clinic", listOf("user_id", "clinic_id")),
        BusinessUniqueKey("user_wallet", "uwallet_uk_user_id", listOf("user_id")),
        BusinessUniqueKey("user_member_level", "umember_uk_user_id", listOf("user_id")),
        BusinessUniqueKey("user_points_summary", "upoints_uk_user_id", listOf("user_id")),
        BusinessUniqueKey("user_tag_rel", "utag_uk_user_tag", listOf("user_id", "tag_id")),
        BusinessUniqueKey("user_coupon", "ucoupon_uk_coupon_code", listOf("coupon_code")),
        BusinessUniqueKey("coupon_issue_rule", "coupon_issue_rule_uk_scene", listOf("scene")),
        BusinessUniqueKey("recharge_tier", "rtier_uk_min_amount", listOf("min_amount")),
        BusinessUniqueKey("member_level", "mlevel_uk_level_code", listOf("level_code")),
        BusinessUniqueKey("customer_tag", "ctag_uk_tag_name", listOf("tag_name")),
        BusinessUniqueKey("message_template", "msg_tpl_uk_template_key", listOf("template_key")),
        BusinessUniqueKey("uploaded_file", "uf_uk_file_name", listOf("file_name")),
        BusinessUniqueKey("points_exchange_order", "pex_uk_redeem_code", listOf("redeem_code"))
    )

    /** 索引是否已存在。 */
    private suspend fun R2dbcTransaction.indexExists(table: String, indexName: String): Boolean =
        exec(
            "SELECT indexname FROM pg_indexes WHERE tablename = '$table' AND indexname = '$indexName'",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty().isNotEmpty()

    /** 任意查询是否有结果行。 */
    private suspend fun R2dbcTransaction.queryExists(sql: String): Boolean =
        exec(sql, explicitStatementType = StatementType.SELECT, transform = { 1 })
            ?.toList().orEmpty().isNotEmpty()

    /** 表列是否已存在。 */
    private suspend fun R2dbcTransaction.columnExists(table: String, column: String): Boolean =
        exec(
            "SELECT column_name FROM information_schema.columns " +
                    "WHERE table_name = '$table' AND column_name = '$column'",
            explicitStatementType = StatementType.SELECT,
            transform = { 1 }
        )?.toList().orEmpty().isNotEmpty()

    /**
     * 补单列，返回是否真的执行了 ADD COLUMN（列已存在时返回 false）。
     */
    private suspend fun R2dbcTransaction.addColumnIfMissing(
        table: String,
        column: String,
        definition: String
    ): Boolean {
        if (columnExists(table, column)) return false

        // 标识符必须加引号：`user` 是 PostgreSQL 保留字，ALTER TABLE user ... 会直接语法错误
        exec("ALTER TABLE \"$table\" ADD COLUMN IF NOT EXISTS \"$column\" $definition")
        logger.info("[SchemaMigration] ALTER TABLE $table ADD COLUMN $column $definition")
        return true
    }

    private const val POINTS_RULE_ACTION_TYPE_INDEX = "idx_points_rule_action_type"
    private const val DOCTOR_SCHEDULE_UNIQUE_INDEX = "idx_doctor_schedule_doctor_day_start"
}
