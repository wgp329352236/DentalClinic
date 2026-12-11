package com.dentalclinic.admin.service

import com.dentalclinic.admin.auth.ClinicScope
import com.dentalclinic.admin.entity.PointsRecords
import com.dentalclinic.admin.entity.PointsRules
import com.dentalclinic.admin.entity.UserPointsSummary
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.admin.util.ConflictException
import com.dentalclinic.admin.util.NotFoundException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.security.PhoneCipherService
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.case
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.countDistinct
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.sum
import org.jetbrains.exposed.v1.core.times
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.r2dbc.andWhere
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.select
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Admin points management service.
 */
class AdminPointsService : BaseService() {

    /**
     * Get all points rules.
     */
    suspend fun getPointsRules(): List<PointsRuleDto> = dbQuery {
        PointsRules.selectAll()
                .orderBy(PointsRules.id, SortOrder.ASC)
                .toList()
                .map { row ->
                    PointsRuleDto(
                        id = row[PointsRules.id],
                        ruleName = row[PointsRules.ruleName],
                        ruleType = row[PointsRules.ruleType],
                        actionType = row[PointsRules.actionType],
                        pointsPerUnit = row[PointsRules.pointsPerUnit],
                        unitDescription = row[PointsRules.unitDescription],
                        dailyLimit = row[PointsRules.dailyLimit],
                        monthlyLimit = row[PointsRules.monthlyLimit],
                        validityMonths = row[PointsRules.validityMonths],
                        status = row[PointsRules.status]
                    )
                }
    }

    /**
     * Create a new points rule.
     */
    suspend fun createPointsRule(request: CreatePointsRuleRequest): Long = dbQuery {
        assertActionTypeAvailable(request.actionType)
        PointsRules.insert {
                it[ruleName] = request.ruleName
                it[ruleType] = request.ruleType
                it[actionType] = request.actionType
                it[pointsPerUnit] = request.pointsPerUnit
                it[unitDescription] = request.unitDescription
                it[dailyLimit] = request.dailyLimit
                it[monthlyLimit] = request.monthlyLimit
                it[validityMonths] = request.validityMonths
                it[status] = request.status
            } get PointsRules.id
    }

    /**
     * Update an existing points rule.
     */
    suspend fun updatePointsRule(id: Long, request: UpdatePointsRuleRequest): Unit = dbQuery {
        val exists = PointsRules.selectAll()
            .where { PointsRules.id eq id }
            .count() > 0
        if (!exists) throw NotFoundException("积分规则不存在")
        assertActionTypeAvailable(request.actionType, excludeId = id)
        PointsRules.update({ PointsRules.id eq id }) {
                it[ruleName] = request.ruleName
                it[ruleType] = request.ruleType
                it[actionType] = request.actionType
                it[pointsPerUnit] = request.pointsPerUnit
                it[unitDescription] = request.unitDescription
                it[dailyLimit] = request.dailyLimit
                it[monthlyLimit] = request.monthlyLimit
                it[validityMonths] = request.validityMonths
                it[status] = request.status
            }
    }

    /**
     * 删除积分规则。
     *
     * 已被积分流水引用（source_type 等于该规则的 actionType）时拒绝物理删除：
     * 删掉规则会让历史流水失去口径来源，且后续按同一 actionType 查询规则会落空。
     * 这类规则应改为停用（status=0），而不是删除。
     */
    suspend fun deletePointsRule(id: Long): Unit = dbQuery {
        val rule = PointsRules.selectAll()
            .where { PointsRules.id eq id }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("积分规则不存在")

        val actionType = rule[PointsRules.actionType]
        val referenced = PointsRecords.selectAll()
            .where { PointsRecords.sourceType eq actionType }
            .count()
        if (referenced > 0) {
            throw ConflictException(
                "规则类型「$actionType」已被 $referenced 条积分流水引用，无法删除，建议改为停用"
            )
        }

        PointsRules.deleteWhere { PointsRules.id eq id }
    }

    /**
     * 校验 actionType 尚未被其它规则占用。
     *
     * points_rule.action_type 上有唯一索引（见 SchemaMigration），直接撞索引会抛数据库异常变成 500，
     * 这里提前拦下给出可读的 409。业务语义是「一个 actionType 只能对应一条规则」，
     * 多行时消费/推荐等链路取哪一条取决于查询顺序，积分额度会漂移。
     *
     * @param excludeId 更新场景下排除自身
     */
    private suspend fun assertActionTypeAvailable(actionType: String, excludeId: Long? = null) {
        val conflict = PointsRules.selectAll()
            .where { PointsRules.actionType eq actionType }
            .toList()
            .firstOrNull { it[PointsRules.id] != excludeId }
        if (conflict != null) {
            throw ConflictException(
                "积分规则类型「$actionType」已存在（规则ID ${conflict[PointsRules.id]}），同一类型只能配置一条"
            )
        }
    }

    /**
     * Add points to a user. Public API for other admin services to call.
     * Delegates to BaseService.addPointsToUser for the core logic.
     *
     * @param sourceId 业务来源ID（如消费记录ID），写入积分流水便于溯源
     * @return the new balance after adjustment
     */
    suspend fun addPoints(
        userId: Long,
        amount: Int,
        sourceType: String,
        description: String,
        validityMonths: Int = 12,
        sourceId: Long? = null
    ): Int = addPointsToUser(userId, amount, sourceType, description, validityMonths, sourceId)

    /**
     * Adjust user's points manually (admin operation with validation).
     */
    suspend fun adjustUserPoints(userId: Long, amount: Int, reason: String, operator: String): Unit = dbQuery {
        // Pre-check: validate balance won't go negative
        val currentBalance = getCurrentPointsBalance(userId)
        val newBalance = currentBalance + amount
        if (newBalance < 0) {
            // 积分不足是可预期的业务校验，必须抛 ValidationException 走 400：
            // 抛 IllegalArgumentException 会落入 StatusPages 的 exception<Exception> 兜底，
            // 管理员只看到「服务器内部错误」而丢失了余额提示，日志还被记成未处理异常。
            throw ValidationException("积分余额不足，当前余额：$currentBalance")
        }

        addPoints(
            userId = userId,
            amount = amount,
            sourceType = "admin_adjust",
            description = "管理员手动调整：$reason（操作人：$operator）"
        )
    }

    /**
     * 解析 yyyy-MM-dd 的日期筛选参数。
     *
     * 格式非法时抛 ValidationException（400），而不是让 DateTimeParseException
     * 落入 500 兜底：传错日期是调用方的输入问题，不是服务器故障。
     *
     * @param endOfDay true 补 23:59:59（含当天），false 补 00:00:00
     */
    private fun parseDateFilter(date: String, endOfDay: Boolean): LocalDateTime =
        try {
            LocalDateTime.parse(date + if (endOfDay) "T23:59:59" else "T00:00:00")
        } catch (e: DateTimeParseException) {
            throw ValidationException("日期格式应为 yyyy-MM-dd，收到：$date")
        }

    /** Read current points balance for a user (summary or fallback to records sum). */
    private suspend fun getCurrentPointsBalance(userId: Long): Int {
        val summary = UserPointsSummary.selectAll()
            .where { UserPointsSummary.userId eq userId }
            .toList()
            .singleOrNull()
            ?.get(UserPointsSummary.totalBalance)
        if (summary != null && summary != 0) return summary

        return PointsRecords.selectAll()
            .where { PointsRecords.userId eq userId }
            .toList()
            .sumOf { it[PointsRecords.changeAmount] }
    }

    /**
     * 积分流水来源的展示文案。
     *
     * sourceType 是内部口径（规则 actionType 与业务写入共用），直接展示英文对运营不友好。
     * 这里集中做中文化，未知来源统一兜底为「积分变动」，避免各端各写一套字典导致口径漂移。
     */
    private fun pointsSourceLabel(sourceType: String): String = when (sourceType) {
        "consumption" -> "消费积分"
        "recharge" -> "充值积分"
        "checkin" -> "每日签到"
        // 历史/demo 数据遗留别名：规则 actionType 与签到流水旧口径
        "signup" -> "每日签到"
        "referral" -> "推荐奖励"
        "profile_complete" -> "完善资料"
        "review" -> "就诊评价"
        "referral_registration" -> "推荐注册奖励"
        "referral_manual_reward" -> "手动发放推荐奖励"
        "referral_revoke" -> "推荐奖励扣回"
        "points_exchange" -> "积分兑换"
        "points_deduct" -> "积分抵扣"
        "points_revoke" -> "积分抵扣返还"
        "consumption_revoke" -> "消费撤销扣回"
        "points_expired" -> "积分过期"
        "admin_adjust" -> "管理员调整"
        "merge" -> "档案合并"
        else -> "积分变动"
    }

    /**
     * 按关键字命中客户 ID：姓名/昵称模糊匹配，完整手机号走盲索引精确匹配，
     * 纯数字同时按用户 ID 精确匹配（兼容运营按 ID 查账）。
     *
     * @param allowedUserIds 受限账号的可见客户范围，null 表示不限
     */
    private suspend fun findUserIdsByKeyword(
        keyword: String,
        allowedUserIds: List<Long>?
    ): List<Long> {
        val pattern = "%${keyword.lowercase()}%"
        var condition: Op<Boolean> =
            (Users.nickname.lowerCase() like pattern) or (Users.realName.lowerCase() like pattern)
        // 手机号密文不可做 LIKE，只支持完整号码精确匹配
        if (PhoneCipherService.isValidMainlandMobile(keyword)) {
            condition = condition or (Users.phoneHash eq PhoneCipherService.blindIndex(keyword))
        }
        keyword.toLongOrNull()?.let { condition = condition or (Users.id eq it) }

        var userQuery = Users.selectAll().where { condition }
        if (allowedUserIds != null) {
            userQuery = userQuery.andWhere { Users.id inList allowedUserIds }
        }
        return userQuery.toList().map { it[Users.id] }
    }

    /** 客户显示名：真实姓名优先，缺省回退昵称。 */
    private fun resolveUserName(user: ResultRow?): String? =
        user?.get(Users.realName)?.takeIf { it.isNotBlank() }
            ?: user?.get(Users.nickname)?.takeIf { it.isNotBlank() }

    /**
     * 构造积分流水筛选条件。
     *
     * 关键字无命中时返回 null，调用方直接返回空结果；userId 精确查（展开明细）优先于关键字。
     * 汇总与明细共用同一套条件，保证「汇总条数」与「展开后条数」一致。
     */
    private suspend fun buildRecordConditions(
        userId: Long?,
        keyword: String?,
        sourceType: String?,
        startDate: String?,
        endDate: String?,
        scopedUserIds: List<Long>?
    ): List<Op<Boolean>>? {
        val conditions = mutableListOf<Op<Boolean>>()
        if (userId != null) {
            conditions += PointsRecords.userId eq userId
        } else {
            val trimmedKeyword = keyword?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmedKeyword != null) {
                val matchedUserIds = findUserIdsByKeyword(trimmedKeyword, scopedUserIds)
                if (matchedUserIds.isEmpty()) return null
                conditions += PointsRecords.userId inList matchedUserIds
            } else if (scopedUserIds != null) {
                conditions += PointsRecords.userId inList scopedUserIds
            }
        }
        if (sourceType != null) conditions += PointsRecords.sourceType eq sourceType
        if (startDate != null) {
            conditions += PointsRecords.createdAt greaterEq parseDateFilter(startDate, endOfDay = false)
        }
        if (endDate != null) {
            conditions += PointsRecords.createdAt lessEq parseDateFilter(endDate, endOfDay = true)
        }
        return conditions
    }

    /**
     * 按客户维度聚合积分流水（管理端积分记录主表）。
     *
     * 口径与筛选同源：来源/时间条件同时作用于累计获得、累计消耗、流水条数与最近变动时间；
     * 当前积分余额取 user_points_summary 的全量余额，不受筛选影响。
     */
    suspend fun getPointsUsers(
        keyword: String?,
        sourceType: String?,
        startDate: String?,
        endDate: String?,
        page: Int,
        pageSize: Int,
        scope: ClinicScope
    ): PointsUsersResponse = dbQuery {
        val empty = PointsUsersResponse(emptyList(), 0, page, pageSize)
        if (scope.isEmpty) return@dbQuery empty

        // 受限账号先收敛到授权门店客户；关键字结果再与此范围取交集，避免越权看到其他门店客户流水
        val scopedUserIds: List<Long>? = if (scope.all) null else restrictedScopedUserIds(scope)
        if (scopedUserIds != null && scopedUserIds.isEmpty()) return@dbQuery empty

        val conditions = buildRecordConditions(null, keyword, sourceType, startDate, endDate, scopedUserIds)
            ?: return@dbQuery empty
        val condition = conditions.reduceOrNull { acc, op -> acc and op } ?: Op.TRUE

        val earned = case()
            .When(PointsRecords.changeAmount greater 0, PointsRecords.changeAmount)
            .Else(0)
            .sum()
        val spent = case()
            .When(PointsRecords.changeAmount less 0, PointsRecords.changeAmount * -1)
            .Else(0)
            .sum()
        val recordCount = PointsRecords.id.count()
        val lastChangeAt = PointsRecords.createdAt.max()
        val distinctUsers = PointsRecords.userId.countDistinct()

        val total = PointsRecords
            .select(distinctUsers)
            .where(condition)
            .firstOrNull()?.get(distinctUsers) ?: 0L
        if (total == 0L) return@dbQuery empty

        val rows = PointsRecords
            .select(PointsRecords.userId, earned, spent, recordCount, lastChangeAt)
            .where(condition)
            .groupBy(PointsRecords.userId)
            .orderBy(lastChangeAt, SortOrder.DESC)
            .limit(pageSize)
            .offset((page - 1).toLong())
            .toList()
        if (rows.isEmpty()) {
            return@dbQuery PointsUsersResponse(emptyList(), total, page, pageSize)
        }

        val userIds = rows.map { it[PointsRecords.userId] }
        val usersById = Users.selectAll()
            .where { Users.id inList userIds }
            .toList()
            .associateBy { it[Users.id] }
        val balances = UserPointsSummary.selectAll()
            .where { UserPointsSummary.userId inList userIds }
            .toList()
            .associate { it[UserPointsSummary.userId] to it[UserPointsSummary.totalBalance] }

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val items = rows.map { row ->
            val userId = row[PointsRecords.userId]
            val user = usersById[userId]
            PointsUserSummaryDto(
                userId = userId,
                userName = resolveUserName(user),
                userPhone = PhoneCipherService.readPhone(
                    user?.get(Users.phoneCipher),
                    user?.get(Users.phone)
                ),
                currentBalance = balances[userId] ?: 0,
                totalEarned = row[earned] ?: 0,
                totalSpent = row[spent] ?: 0,
                recordCount = row[recordCount] ?: 0L,
                lastChangeAt = row[lastChangeAt]?.format(formatter) ?: ""
            )
        }

        PointsUsersResponse(list = items, total = total, page = page, pageSize = pageSize)
    }

    /**
     * Get points records with filters.
     *
     * @param userId 指定客户（展开明细用），传入时忽略关键字
     * @param keyword 用户姓名/手机号/用户ID 关键字
     */
    suspend fun getPointsRecords(
        keyword: String?,
        userId: Long?,
        sourceType: String?,
        startDate: String?,
        endDate: String?,
        page: Int,
        pageSize: Int,
        scope: ClinicScope
    ): PointsRecordsResponse = dbQuery {
        val empty = PointsRecordsResponse(emptyList(), 0, page, pageSize)
        if (scope.isEmpty) return@dbQuery empty
        if (userId != null) requireUserInScope(userId, scope)

        val scopedUserIds: List<Long>? = if (scope.all) null else restrictedScopedUserIds(scope)
        if (scopedUserIds != null && scopedUserIds.isEmpty()) return@dbQuery empty

        val conditions = buildRecordConditions(userId, keyword, sourceType, startDate, endDate, scopedUserIds)
            ?: return@dbQuery empty

        var query = PointsRecords.selectAll()
        conditions.forEach { condition -> query = query.andWhere { condition } }

        val total = query.count()

        val rows = query
            .orderBy(PointsRecords.createdAt, SortOrder.DESC)
            .limit(pageSize).offset((page - 1).toLong())
            .toList()

        // 批量取当页用户，避免逐条查询；手机号与客户列表一致，走密文解密读取
        val userIds = rows.map { it[PointsRecords.userId] }.distinct()
        val usersById = if (userIds.isEmpty()) {
            emptyMap()
        } else {
            Users.selectAll()
                .where { Users.id inList userIds }
                .toList()
                .associateBy { it[Users.id] }
        }

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val records = rows.map { row ->
            val user = usersById[row[PointsRecords.userId]]
            PointsRecordAdminDto(
                id = row[PointsRecords.id],
                userId = row[PointsRecords.userId],
                userName = resolveUserName(user),
                userPhone = PhoneCipherService.readPhone(
                    user?.get(Users.phoneCipher),
                    user?.get(Users.phone)
                ),
                changeAmount = row[PointsRecords.changeAmount],
                balanceAfter = row[PointsRecords.balanceAfter],
                sourceType = row[PointsRecords.sourceType],
                sourceLabel = pointsSourceLabel(row[PointsRecords.sourceType]),
                description = row[PointsRecords.description],
                expiresAt = row[PointsRecords.expiresAt].format(formatter),
                createdAt = row[PointsRecords.createdAt].format(formatter)
            )
        }

        PointsRecordsResponse(
            list = records,
            total = total,
            page = page,
            pageSize = pageSize
        )
    }
}

// DTOs

@Serializable
data class PointsRuleDto(
    val id: Long,
    val ruleName: String,
    val ruleType: String,
    val actionType: String,
    val pointsPerUnit: Int,
    val unitDescription: String?,
    val dailyLimit: Int?,
    val monthlyLimit: Int?,
    val validityMonths: Int,
    val status: Int
)

@Serializable
data class CreatePointsRuleRequest(
    val ruleName: String,
    val ruleType: String,
    val actionType: String,
    val pointsPerUnit: Int,
    /** 以下三项可空即「不限」，必须带默认值：前端留空时不会发送该键，缺默认值会反序列化失败 */
    val unitDescription: String? = null,
    val dailyLimit: Int? = null,
    val monthlyLimit: Int? = null,
    val validityMonths: Int = 12,
    val status: Int = 1
)

@Serializable
data class UpdatePointsRuleRequest(
    val ruleName: String,
    val ruleType: String,
    val actionType: String,
    val pointsPerUnit: Int,
    /** 编辑时表单中为 NULL 的可选项不会出现在请求体里，缺默认值会反序列化失败 */
    val unitDescription: String? = null,
    val dailyLimit: Int? = null,
    val monthlyLimit: Int? = null,
    val validityMonths: Int = 12,
    val status: Int = 1
)

@Serializable
data class PointsAdjustRequest(
    val amount: Int,
    val reason: String
)

@Serializable
data class PointsRecordAdminDto(
    val id: Long,
    val userId: Long,
    /** 真实姓名优先，缺省回退昵称；均为空时由前端回退展示用户 ID */
    val userName: String?,
    val userPhone: String?,
    val changeAmount: Int,
    val balanceAfter: Int,
    val sourceType: String,
    /** sourceType 的中文展示文案 */
    val sourceLabel: String,
    val description: String?,
    val expiresAt: String,
    val createdAt: String
)

@Serializable
data class PointsRecordsResponse(
    val list: List<PointsRecordAdminDto>,
    val total: Long,
    val page: Int,
    val pageSize: Int
)

/** 积分记录主表：一个客户一行，汇总口径受同一套筛选条件约束。 */
@Serializable
data class PointsUserSummaryDto(
    val userId: Long,
    val userName: String?,
    val userPhone: String?,
    /** 全量积分余额（不受来源/时间筛选影响） */
    val currentBalance: Int,
    val totalEarned: Int,
    val totalSpent: Int,
    val recordCount: Long,
    val lastChangeAt: String
)

@Serializable
data class PointsUsersResponse(
    val list: List<PointsUserSummaryDto>,
    val total: Long,
    val page: Int,
    val pageSize: Int
)
