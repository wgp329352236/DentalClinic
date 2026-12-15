package com.dentalclinic.common

import com.dentalclinic.admin.entity.Appointments
import com.dentalclinic.admin.entity.ConsumptionRecords
import com.dentalclinic.admin.entity.CustomerClinicRelations
import com.dentalclinic.admin.entity.MANUAL_CUSTOMER_OPENID_PREFIX
import com.dentalclinic.admin.entity.MemberLevels
import com.dentalclinic.admin.entity.Notifications
import com.dentalclinic.admin.entity.PointsExchangeOrders
import com.dentalclinic.admin.entity.PointsRecords
import com.dentalclinic.admin.entity.RechargeRecords
import com.dentalclinic.admin.entity.ReferralRelations
import com.dentalclinic.admin.entity.ReferralRewards
import com.dentalclinic.admin.entity.UploadedFiles
import com.dentalclinic.admin.entity.UserCoupons
import com.dentalclinic.admin.entity.UserMemberLevels
import com.dentalclinic.admin.entity.UserPointsSummary
import com.dentalclinic.admin.entity.UserTagRels
import com.dentalclinic.admin.entity.UserWallets
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.admin.entity.WalletTransactions
import com.dentalclinic.admin.util.ConflictException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.common.security.PhoneCipherService
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 客户身份处理：手机号重复时的档案接管（登录 / bind-phone 共用）与门店端手工合并档案。
 *
 * 背景：同一自然人常存在两份档案——门店前台先建档（占位 openid、没有微信身份），
 * 之后本人用同一手机号授权登录，手机号唯一索引随即撞车（409）。
 * 「谁保留、谁消失、业务数据怎么搬」的规则集中在这里定义一次，
 * 避免登录与补绑两条链路各写一套规则而互相打架。
 *
 * 约定：所有方法都是事务内方法（不自行开启事务），调用方负责包在 `dbQuery { }` 里，
 * 使档案清理、数据迁移与随后的 token 签发要么一起成功、要么一起回滚。
 */
object CustomerIdentityService : BaseService() {

    /** 号码已被真实微信账号占用（而非门店占位档案）时的统一文案。 */
    const val PHONE_OWNED_BY_WECHAT = "该手机号已绑定其他微信账号，请联系门店核实处理"

    /** 号码属于门店档案，但当前账号已有业务数据，只能走门店合并。 */
    const val NEED_STORE_MERGE = "该手机号已是门店客户档案，但当前微信账号也有业务数据，请联系门店合并档案"

    /** 按手机号盲索引查客户档案；唯一索引保证至多一条。 */
    suspend fun findByPhone(phone: String): ResultRow? =
        Users.selectAll()
            .where { Users.phoneHash eq PhoneCipherService.blindIndex(phone) }
            .toList()
            .singleOrNull()

    /**
     * 是否空号：除了注册时初始化的钱包行，没有任何业务痕迹，且钱包与积分都是 0。
     *
     * 只有空号才能被「删号让位」——把有业务数据的账号删掉等于销毁病历与账目。
     * 站内消息不算业务痕迹（系统通知），随空号一起清理。
     */
    suspend fun isBlankAccount(userId: Long): Boolean {
        val wallet = UserWallets.selectAll()
            .where { UserWallets.userId eq userId }
            .toList()
            .singleOrNull()
        if (wallet != null &&
            (wallet[UserWallets.balance] > BigDecimal.ZERO || wallet[UserWallets.bonusBalance] > BigDecimal.ZERO)
        ) {
            return false
        }
        if (pointsBalanceOf(userId) != 0) return false
        return !hasBusinessRecord(userId)
    }

    /**
     * 身份转移：门店占位档案接管当前微信身份，返回保留档案的 userId。
     *
     * [currentUserId] 为当前微信账号的档案 ID；首次登录（还没有任何档案）时传 null，
     * 此时只把占位 openid 换成真实微信身份。
     * 调用方须保证门店档案是「占位 openid」，并对 [currentUserId] 走过 [isBlankAccount]
     * 校验——把有业务数据的账号删掉等于销毁病历与账目。
     * 保留档案里门店已填的资料（姓名、手机号等）一律不动，只补空缺的微信资料。
     */
    suspend fun takeOverStoreProfile(
        holder: ResultRow,
        currentUserId: Long?,
        openid: String,
        unionid: String?,
        nickname: String?,
        avatar: String?,
        gender: Int?
    ): Long {
        val holderId = holder[Users.id]
        if (holderId == currentUserId) return holderId
        if (!holder[Users.openid].startsWith(MANUAL_CUSTOMER_OPENID_PREFIX)) {
            throw ConflictException(PHONE_OWNED_BY_WECHAT)
        }
        if (holder[Users.status] == 0) {
            throw ConflictException("该手机号关联的门店档案已注销，请让门店重新建档")
        }
        // 先删空号：它的 openid 正是接下来要写给档案的那一个，留着会撞 cuser_uk_openid
        if (currentUserId != null) deleteBlankAccount(currentUserId)
        Users.update({ Users.id eq holderId }) {
            it[Users.openid] = openid
            it[Users.unionid] = unionid ?: holder[Users.unionid]
            it[Users.lastLoginAt] = LocalDateTime.now()
            it[Users.updatedAt] = LocalDateTime.now()
            if (holder[Users.nickname] == null) nickname?.takeIf { v -> v.isNotBlank() }?.let { v -> it[Users.nickname] = v }
            if (holder[Users.avatar] == null) avatar?.takeIf { v -> v.isNotBlank() }?.let { v -> it[Users.avatar] = v }
            if (holder[Users.gender] == null) gender?.takeIf { g -> g == 1 || g == 2 }?.let { v -> it[Users.gender] = v }
        }
        return holderId
    }

    /**
     * 合并两份客户档案：业务数据全部并入 [targetId]，随后删除 [sourceId]，不可撤销。
     *
     * 用于「两份档案都已产生业务数据、无法自动让位」的例外情况，由管理端人工确认后调用。
     */
    suspend fun mergeInto(targetId: Long, sourceId: Long, reason: String, operatorName: String?) {
        if (targetId == sourceId) throw ValidationException("保留档案与被合并档案不能是同一个客户")
        val target = Users.selectAll().where { Users.id eq targetId }.toList().singleOrNull()
            ?: throw ValidationException("保留的客户档案不存在")
        val source = Users.selectAll().where { Users.id eq sourceId }.toList().singleOrNull()
            ?: throw ValidationException("被合并的客户档案不存在")
        val note = reason.trim().ifEmpty { "管理端合并客户档案 #$sourceId → #$targetId" }

        fillProfileGaps(target, source)
        movePhoneIfNeeded(target, source)
        mergeWallet(targetId, sourceId, note, operatorName)
        mergePoints(targetId, sourceId, note)
        mergeMemberLevel(targetId, sourceId)
        mergeTags(targetId, sourceId)
        mergeClinicRelations(targetId, sourceId)
        moveBusinessRows(targetId, sourceId)
        mergeReferrals(target, source)
        deleteSourceRows(sourceId)
    }

    // ==================== 内部实现 ====================

    /** 当前是否有业务痕迹（预约/消费/充值/资金流水/积分/兑换/券/会员等级/门店关系/标签/推荐）。 */
    private suspend fun hasBusinessRecord(userId: Long): Boolean =
        CustomerClinicRelations.selectAll().where { CustomerClinicRelations.userId eq userId }.count() > 0 ||
            WalletTransactions.selectAll().where { WalletTransactions.userId eq userId }.count() > 0 ||
            RechargeRecords.selectAll().where { RechargeRecords.userId eq userId }.count() > 0 ||
            UserMemberLevels.selectAll().where { UserMemberLevels.userId eq userId }.count() > 0 ||
            UserTagRels.selectAll().where { UserTagRels.userId eq userId }.count() > 0 ||
            ConsumptionRecords.selectAll().where { ConsumptionRecords.userId eq userId }.count() > 0 ||
            Appointments.selectAll().where { Appointments.userId eq userId }.count() > 0 ||
            PointsRecords.selectAll().where { PointsRecords.userId eq userId }.count() > 0 ||
            PointsExchangeOrders.selectAll().where { PointsExchangeOrders.userId eq userId }.count() > 0 ||
            UserCoupons.selectAll().where { UserCoupons.userId eq userId }.count() > 0 ||
            ReferralRelations.selectAll().where {
                (ReferralRelations.refereeId eq userId) or (ReferralRelations.referrerId eq userId)
            }.count() > 0

    /**
     * 物理删除空档案：钱包、积分汇总、站内消息、上传文件一并清理，最后删 users 行。
     *
     * 只允许对 [isBlankAccount] 为 true 的档案调用——业务数据不在这里处理，
     * 有痕迹的档案一律走逻辑删除。
     */
    suspend fun deleteBlankAccount(userId: Long) {
        UserWallets.deleteWhere { UserWallets.userId eq userId }
        UserPointsSummary.deleteWhere { UserPointsSummary.userId eq userId }
        Notifications.deleteWhere { Notifications.userId eq userId }
        UploadedFiles.deleteWhere { UploadedFiles.userId eq userId }
        Users.deleteWhere { Users.id eq userId }
    }

    /** 用来源档案补齐保留档案的空缺资料；保留档案已有值的一律不覆盖。 */
    private suspend fun fillProfileGaps(target: ResultRow, source: ResultRow) {
        Users.update({ Users.id eq target[Users.id] }) {
            if (target[Users.realName] == null) source[Users.realName]?.let { v -> it[Users.realName] = v }
            if (target[Users.nickname] == null) source[Users.nickname]?.let { v -> it[Users.nickname] = v }
            if (target[Users.gender] == null) source[Users.gender]?.let { v -> it[Users.gender] = v }
            if (target[Users.age] == null) source[Users.age]?.let { v -> it[Users.age] = v }
            if (target[Users.birthDate] == null) source[Users.birthDate]?.let { v -> it[Users.birthDate] = v }
            if (target[Users.avatar] == null) source[Users.avatar]?.let { v -> it[Users.avatar] = v }
            if (target[Users.remark] == null) source[Users.remark]?.let { v -> it[Users.remark] = v }
            it[Users.updatedAt] = LocalDateTime.now()
        }
    }

    /**
     * 手机号归并：保留档案没有号码、来源有时把号码迁过去。
     *
     * cuser_uk_phone_hash 是唯一索引，同一事务内两行同时持有同一盲索引也会冲突，
     * 所以必须先清空来源再写目标。
     */
    private suspend fun movePhoneIfNeeded(target: ResultRow, source: ResultRow) {
        val targetPhone = PhoneCipherService.readPhone(target[Users.phoneCipher], target[Users.phone])
        val sourcePhone = PhoneCipherService.readPhone(source[Users.phoneCipher], source[Users.phone])
        if (targetPhone != null || sourcePhone == null) return
        Users.update({ Users.id eq source[Users.id] }) {
            it[Users.phone] = null
            it[Users.phoneCipher] = null
            it[Users.phoneHash] = null
        }
        Users.update({ Users.id eq target[Users.id] }) {
            it[Users.phone] = null
            it[Users.phoneCipher] = source[Users.phoneCipher] ?: PhoneCipherService.encrypt(sourcePhone).ciphertext
            it[Users.phoneHash] = source[Users.phoneHash] ?: PhoneCipherService.blindIndex(sourcePhone)
            it[Users.updatedAt] = LocalDateTime.now()
        }
    }

    /**
     * 钱包合并：余额相加，来源的历史资金流水整体改挂到保留档案。
     *
     * 「流水逐笔累加 = 当前余额」的对账等式必须继续成立，因此流水只改归属、不新增金额；
     * 只有来源有余额时再补一条 0 金额的 adjust 流水，说明余额为什么变大，
     * 避免出现「余额凭空增加却找不到任何相关记录」。
     */
    private suspend fun mergeWallet(targetId: Long, sourceId: Long, note: String, operatorName: String?) {
        val sourceWallet = UserWallets.selectAll()
            .where { UserWallets.userId eq sourceId }
            .toList()
            .singleOrNull()
        val sourceBalance = sourceWallet?.get(UserWallets.balance) ?: BigDecimal.ZERO
        val sourceBonus = sourceWallet?.get(UserWallets.bonusBalance) ?: BigDecimal.ZERO
        // 流水先并档，之后的余额变动都记在保留档案名下
        WalletTransactions.update({ WalletTransactions.userId eq sourceId }) { it[WalletTransactions.userId] = targetId }

        val targetWallet = UserWallets.selectAll()
            .where { UserWallets.userId eq targetId }
            .toList()
            .singleOrNull()
        if (targetWallet == null) {
            UserWallets.insert {
                it[UserWallets.userId] = targetId
                it[UserWallets.balance] = BigDecimal.ZERO
                it[UserWallets.bonusBalance] = BigDecimal.ZERO
                it[UserWallets.version] = 0
            }
        }
        val mergedBalance = (targetWallet?.get(UserWallets.balance) ?: BigDecimal.ZERO) + sourceBalance
        val mergedBonus = (targetWallet?.get(UserWallets.bonusBalance) ?: BigDecimal.ZERO) + sourceBonus
        if (sourceBalance.signum() != 0 || sourceBonus.signum() != 0) {
            UserWallets.update({ UserWallets.userId eq targetId }) {
                it[UserWallets.balance] = mergedBalance
                it[UserWallets.bonusBalance] = mergedBonus
                it[UserWallets.version] = (targetWallet?.get(UserWallets.version) ?: 0) + 1
                it[UserWallets.updatedAt] = LocalDateTime.now()
            }
            recordWalletTransaction(
                userId = targetId,
                changeType = "adjust",
                amount = BigDecimal.ZERO,
                balanceBefore = mergedBalance,
                balanceAfter = mergedBalance,
                bonusBefore = mergedBonus,
                bonusAfter = mergedBonus,
                reason = "$note（承接余额 ¥$sourceBalance、赠送 ¥$sourceBonus，历史流水已并入本档案）",
                operatorName = operatorName
            )
        }
        if (sourceWallet != null) UserWallets.deleteWhere { UserWallets.userId eq sourceId }
    }

    /**
     * 积分合并：来源的积分流水整体改挂到保留档案，汇总余额取两者之和。
     *
     * 同钱包口径，流水只改归属保证「流水累加 = 余额」；来源有积分时补一条 0 变动流水说明并档。
     */
    private suspend fun mergePoints(targetId: Long, sourceId: Long, note: String) {
        val targetPoints = pointsBalanceOf(targetId)
        val sourcePoints = pointsBalanceOf(sourceId)
        PointsRecords.update({ PointsRecords.userId eq sourceId }) { it[PointsRecords.userId] = targetId }
        val total = targetPoints + sourcePoints
        if (sourcePoints != 0) {
            PointsRecords.insert {
                it[PointsRecords.userId] = targetId
                it[PointsRecords.changeAmount] = 0
                it[PointsRecords.balanceAfter] = total
                it[PointsRecords.sourceType] = "merge"
                it[PointsRecords.description] = "$note（承接积分 $sourcePoints，历史流水已并入本档案）"
                it[PointsRecords.expiresAt] = LocalDateTime.now().plusYears(1)
            }
        }
        val summary = UserPointsSummary.selectAll()
            .where { UserPointsSummary.userId eq targetId }
            .toList()
            .singleOrNull()
        if (summary != null) {
            UserPointsSummary.update({ UserPointsSummary.userId eq targetId }) {
                it[UserPointsSummary.totalBalance] = total
                it[UserPointsSummary.updatedAt] = LocalDateTime.now()
            }
        } else if (total != 0) {
            UserPointsSummary.insert {
                it[UserPointsSummary.userId] = targetId
                it[UserPointsSummary.totalBalance] = total
            }
        }
        UserPointsSummary.deleteWhere { UserPointsSummary.userId eq sourceId }
    }

    private suspend fun pointsBalanceOf(userId: Long): Int {
        val summary = UserPointsSummary.selectAll()
            .where { UserPointsSummary.userId eq userId }
            .toList()
            .singleOrNull()
        if (summary != null) return summary[UserPointsSummary.totalBalance]
        return PointsRecords.selectAll()
            .where { PointsRecords.userId eq userId }
            .toList()
            .sumOf { it[PointsRecords.changeAmount] }
    }

    /** 会员等级合并：取两者中更高的等级，累计消费相加。 */
    private suspend fun mergeMemberLevel(targetId: Long, sourceId: Long) {
        val sourceLevel = UserMemberLevels.selectAll()
            .where { UserMemberLevels.userId eq sourceId }
            .toList()
            .singleOrNull() ?: return
        val targetLevel = UserMemberLevels.selectAll()
            .where { UserMemberLevels.userId eq targetId }
            .toList()
            .singleOrNull()
        if (targetLevel == null) {
            UserMemberLevels.update({ UserMemberLevels.id eq sourceLevel[UserMemberLevels.id] }) {
                it[UserMemberLevels.userId] = targetId
            }
            return
        }
        val codes = MemberLevels.selectAll()
            .toList()
            .associate { it[MemberLevels.id] to it[MemberLevels.levelCode] }
        val keepSource = (codes[sourceLevel[UserMemberLevels.levelId]] ?: 0) >
            (codes[targetLevel[UserMemberLevels.levelId]] ?: 0)
        UserMemberLevels.update({ UserMemberLevels.id eq targetLevel[UserMemberLevels.id] }) {
            it[UserMemberLevels.accumulatedConsumption] = targetLevel[UserMemberLevels.accumulatedConsumption] +
                sourceLevel[UserMemberLevels.accumulatedConsumption]
            it[UserMemberLevels.lastYearConsumption] = targetLevel[UserMemberLevels.lastYearConsumption] +
                sourceLevel[UserMemberLevels.lastYearConsumption]
            if (keepSource) {
                it[UserMemberLevels.levelId] = sourceLevel[UserMemberLevels.levelId]
                it[UserMemberLevels.effectiveFrom] = sourceLevel[UserMemberLevels.effectiveFrom]
            }
            it[UserMemberLevels.updatedAt] = LocalDateTime.now()
        }
        UserMemberLevels.deleteWhere { UserMemberLevels.id eq sourceLevel[UserMemberLevels.id] }
    }

    /** 标签合并：并集，重复标签只保留一份（user_tag_rel 上 userId+tagId 唯一）。 */
    private suspend fun mergeTags(targetId: Long, sourceId: Long) {
        val targetTagIds = UserTagRels.selectAll()
            .where { UserTagRels.userId eq targetId }
            .toList()
            .map { it[UserTagRels.tagId] }
            .toSet()
        UserTagRels.selectAll()
            .where { UserTagRels.userId eq sourceId }
            .toList()
            .filter { it[UserTagRels.tagId] !in targetTagIds }
            .forEach { rel ->
                UserTagRels.update({ UserTagRels.id eq rel[UserTagRels.id] }) {
                    it[UserTagRels.userId] = targetId
                }
            }
        UserTagRels.deleteWhere { UserTagRels.userId eq sourceId }
    }

    /** 门店关系合并：同一门店累计计数与金额相加，首次/最近到店时间取区间，其余关系直接改挂。 */
    private suspend fun mergeClinicRelations(targetId: Long, sourceId: Long) {
        CustomerClinicRelations.selectAll()
            .where { CustomerClinicRelations.userId eq sourceId }
            .toList()
            .forEach { rel ->
                val clinicId = rel[CustomerClinicRelations.clinicId]
                val existing = CustomerClinicRelations.selectAll()
                    .where {
                        (CustomerClinicRelations.userId eq targetId) and
                            (CustomerClinicRelations.clinicId eq clinicId)
                    }
                    .toList()
                    .singleOrNull()
                if (existing == null) {
                    CustomerClinicRelations.update({ CustomerClinicRelations.id eq rel[CustomerClinicRelations.id] }) {
                        it[CustomerClinicRelations.userId] = targetId
                    }
                    return@forEach
                }
                CustomerClinicRelations.update({ CustomerClinicRelations.id eq existing[CustomerClinicRelations.id] }) {
                    it[CustomerClinicRelations.firstVisitAt] =
                        minOf(existing[CustomerClinicRelations.firstVisitAt], rel[CustomerClinicRelations.firstVisitAt])
                    it[CustomerClinicRelations.lastVisitAt] =
                        maxOf(existing[CustomerClinicRelations.lastVisitAt], rel[CustomerClinicRelations.lastVisitAt])
                    it[CustomerClinicRelations.appointmentCount] =
                        existing[CustomerClinicRelations.appointmentCount] + rel[CustomerClinicRelations.appointmentCount]
                    it[CustomerClinicRelations.consumptionCount] =
                        existing[CustomerClinicRelations.consumptionCount] + rel[CustomerClinicRelations.consumptionCount]
                    it[CustomerClinicRelations.consumptionAmount] =
                        existing[CustomerClinicRelations.consumptionAmount] + rel[CustomerClinicRelations.consumptionAmount]
                    it[CustomerClinicRelations.updatedAt] = LocalDateTime.now()
                }
                CustomerClinicRelations.deleteWhere { CustomerClinicRelations.id eq rel[CustomerClinicRelations.id] }
            }
    }

    /** 业务单据改挂：这些表只有 user_id 关联，直接换归属即可（资金/积分流水已在各自方法内处理）。 */
    private suspend fun moveBusinessRows(targetId: Long, sourceId: Long) {
        Appointments.update({ Appointments.userId eq sourceId }) { it[Appointments.userId] = targetId }
        ConsumptionRecords.update({ ConsumptionRecords.userId eq sourceId }) { it[ConsumptionRecords.userId] = targetId }
        RechargeRecords.update({ RechargeRecords.userId eq sourceId }) { it[RechargeRecords.userId] = targetId }
        UserCoupons.update({ UserCoupons.userId eq sourceId }) { it[UserCoupons.userId] = targetId }
        Notifications.update({ Notifications.userId eq sourceId }) { it[Notifications.userId] = targetId }
        PointsExchangeOrders.update({ PointsExchangeOrders.userId eq sourceId }) {
            it[PointsExchangeOrders.userId] = targetId
        }
        UploadedFiles.update({ (UploadedFiles.userId eq sourceId) and (UploadedFiles.ownerType eq "user") }) {
            it[UploadedFiles.userId] = targetId
        }
    }

    /**
     * 推荐关系合并。
     *
     * referee_id 上有部分唯一索引（ref_rel_uk_referee_real，referrer_id <> referee_id），
     * 意味着「每个被推荐人至多只有一个真实推荐人」。因此不能像早期实现那样按条件批量 UPDATE：
     * - 来源档案存在多条自荐关系时，一次性把 referrer 改成保留档案，会让同一个 referee
     *   瞬间出现多条真实关系，直接撞唯一索引（生产即表现为「服务器内部错误」）；
     * - 某位被推荐人同时被来源与保留档案推荐时同样会撞。
     *
     * 改为逐条判定：能改挂的改挂，会撞索引或合并后失去意义的作废，并连带清理其推荐奖励；
     * 最后统一删除合并后变成自荐的关系与奖励。
     */
    private suspend fun mergeReferrals(target: ResultRow, source: ResultRow) {
        val targetId = target[Users.id]
        val sourceId = source[Users.id]
        val voidedRelationIds = mutableListOf<Long>()

        // 来源作为推荐人：逐条改挂到保留档案；被推荐人已由保留档案推荐过的只能作废
        val targetRefereeIds = ReferralRelations.selectAll()
            .where { ReferralRelations.referrerId eq targetId }
            .toList()
            .map { it[ReferralRelations.refereeId] }
            .toSet()
        ReferralRelations.selectAll()
            .where { ReferralRelations.referrerId eq sourceId }
            .toList()
            .forEach { rel ->
                val relationId = rel[ReferralRelations.id]
                val refereeId = rel[ReferralRelations.refereeId]
                // 自荐（来源推荐自己）与「来源推荐了保留档案」合并后都变成自荐，直接作废
                if (refereeId == sourceId || refereeId == targetId || refereeId in targetRefereeIds) {
                    ReferralRelations.deleteWhere { ReferralRelations.id eq relationId }
                    voidedRelationIds += relationId
                } else {
                    ReferralRelations.update({ ReferralRelations.id eq relationId }) {
                        it[ReferralRelations.referrerId] = targetId
                    }
                    ReferralRewards.update({ ReferralRewards.relationId eq relationId }) {
                        it[ReferralRewards.referrerId] = targetId
                    }
                }
            }

        // 来源作为被推荐人：保留档案已有推荐人时作废来源的，否则改挂到保留档案
        val targetHasReferrer = ReferralRelations.selectAll()
            .where {
                (ReferralRelations.refereeId eq targetId) and (ReferralRelations.referrerId neq targetId)
            }
            .count() > 0
        ReferralRelations.selectAll()
            .where {
                (ReferralRelations.refereeId eq sourceId) and (ReferralRelations.referrerId neq sourceId)
            }
            .toList()
            .forEach { rel ->
                val relationId = rel[ReferralRelations.id]
                // referrerId == targetId 表示原本就是「保留档案推荐来源」，合并后成自荐，同样作废
                if (targetHasReferrer || rel[ReferralRelations.referrerId] == targetId) {
                    ReferralRelations.deleteWhere { ReferralRelations.id eq relationId }
                    voidedRelationIds += relationId
                } else {
                    ReferralRelations.update({ ReferralRelations.id eq relationId }) {
                        it[ReferralRelations.refereeId] = targetId
                    }
                    ReferralRewards.update({ ReferralRewards.relationId eq relationId }) {
                        it[ReferralRewards.refereeId] = targetId
                    }
                }
            }

        // 作废关系的奖励一并清理，避免留下指向已删关系的孤儿奖励
        voidedRelationIds.forEach { relationId ->
            ReferralRewards.deleteWhere { ReferralRewards.relationId eq relationId }
        }

        // 其余奖励兜底改挂（含历史上未关联关系的奖励行）
        ReferralRewards.update({ ReferralRewards.referrerId eq sourceId }) {
            it[ReferralRewards.referrerId] = targetId
        }
        ReferralRewards.update({ ReferralRewards.refereeId eq sourceId }) {
            it[ReferralRewards.refereeId] = targetId
        }

        // 合并后变成自荐的关系与奖励一并删除
        ReferralRelations.selectAll()
            .where { (ReferralRelations.referrerId eq targetId) and (ReferralRelations.refereeId eq targetId) }
            .toList()
            .forEach { selfRel ->
                val relationId = selfRel[ReferralRelations.id]
                ReferralRelations.deleteWhere { ReferralRelations.id eq relationId }
                ReferralRewards.deleteWhere { ReferralRewards.relationId eq relationId }
            }
        ReferralRewards.deleteWhere {
            (ReferralRewards.referrerId eq targetId) and (ReferralRewards.refereeId eq targetId)
        }

        // Users.referred_by 同步：其他人的推荐人指向保留档案
        Users.update({ Users.referredBy eq sourceId }) { it[Users.referredBy] = targetId }
        val targetReferrer = target[Users.referredBy]
        val sourceReferrer = source[Users.referredBy]
        if (targetReferrer == sourceId) {
            // 原来推荐人就是来源档案本身，合并后变成自荐
            Users.update({ Users.id eq targetId }) { it[Users.referredBy] = null }
        } else if (targetReferrer == null && sourceReferrer != null && sourceReferrer != targetId) {
            Users.update({ Users.id eq targetId }) { it[Users.referredBy] = sourceReferrer }
        }
    }

    /** 删除来源档案残留的附属行与档案本身（业务数据已在前面改挂）。 */
    private suspend fun deleteSourceRows(sourceId: Long) {
        UserTagRels.deleteWhere { UserTagRels.userId eq sourceId }
        UserMemberLevels.deleteWhere { UserMemberLevels.userId eq sourceId }
        CustomerClinicRelations.deleteWhere { CustomerClinicRelations.userId eq sourceId }
        UserWallets.deleteWhere { UserWallets.userId eq sourceId }
        UserPointsSummary.deleteWhere { UserPointsSummary.userId eq sourceId }
        ReferralRelations.deleteWhere {
            (ReferralRelations.referrerId eq sourceId) or (ReferralRelations.refereeId eq sourceId)
        }
        ReferralRewards.deleteWhere {
            (ReferralRewards.referrerId eq sourceId) or (ReferralRewards.refereeId eq sourceId)
        }
        Users.deleteWhere { Users.id eq sourceId }
    }
}
