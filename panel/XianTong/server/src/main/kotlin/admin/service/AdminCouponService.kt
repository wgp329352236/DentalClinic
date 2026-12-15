package com.dentalclinic.admin.service

import com.dentalclinic.admin.auth.ClinicScope
import com.dentalclinic.admin.entity.Appointments
import com.dentalclinic.admin.entity.CouponIssueRules
import com.dentalclinic.admin.entity.CouponTemplates
import com.dentalclinic.admin.entity.MemberLevels
import com.dentalclinic.admin.entity.UserCoupons
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.admin.util.NotFoundException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.CouponIssuanceService
import com.dentalclinic.common.CouponIssueRuleService
import com.dentalclinic.common.CouponRuleValidator
import com.dentalclinic.common.CouponUseChannel
import com.dentalclinic.common.security.PhoneCipherService
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.r2dbc.andWhere
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Admin coupon management service.
 */
class AdminCouponService : BaseService() {

    /**
     * Get all coupon templates.
     */
    suspend fun getCouponTemplates(): List<CouponTemplateDto> = dbQuery {
        CouponTemplates.selectAll()
            .orderBy(CouponTemplates.createdAt, SortOrder.DESC)
            .toList()
            .map { row ->
                CouponTemplateDto(
                    id = row[CouponTemplates.id],
                    name = row[CouponTemplates.name],
                    couponType = row[CouponTemplates.couponType],
                    faceValue = row[CouponTemplates.faceValue].toDouble(),
                    minConsumption = row[CouponTemplates.minConsumption].toDouble(),
                    applicableDepartments = row[CouponTemplates.applicableDepartments],
                    validFrom = row[CouponTemplates.validFrom].format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                    validTo = row[CouponTemplates.validTo].format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                    totalQuantity = row[CouponTemplates.totalQuantity],
                    issuedQuantity = row[CouponTemplates.issuedQuantity],
                    usedQuantity = row[CouponTemplates.usedQuantity],
                    version = row[CouponTemplates.version],
                    status = row[CouponTemplates.status]
                )
            }
    }

    /**
     * Create a new coupon template.
     */
    suspend fun createCouponTemplate(request: CreateCouponTemplateRequest): Long = dbQuery {
        CouponTemplates.insert {
            it[name] = request.name
            it[couponType] = request.couponType
            it[faceValue] = request.faceValue.toBigDecimal()
            it[minConsumption] = request.minConsumption.toBigDecimal()
            it[applicableDepartments] = request.applicableDepartments
            it[validFrom] = LocalDateTime.parse(request.validFrom + "T00:00:00")
            it[validTo] = LocalDateTime.parse(request.validTo + "T23:59:59")
            it[totalQuantity] = request.totalQuantity
            it[issuedQuantity] = 0
            it[usedQuantity] = 0
            it[version] = 1
            it[status] = request.status
        } get CouponTemplates.id
    }

    /**
     * Update a coupon template.
     */
    suspend fun updateCouponTemplate(id: Long, request: UpdateCouponTemplateRequest): Unit = dbQuery {
        CouponTemplates.update({ CouponTemplates.id eq id }) {
            it[name] = request.name
            it[couponType] = request.couponType
            it[faceValue] = request.faceValue.toBigDecimal()
            it[minConsumption] = request.minConsumption.toBigDecimal()
            it[applicableDepartments] = request.applicableDepartments
            it[validFrom] = LocalDateTime.parse(request.validFrom + "T00:00:00")
            it[validTo] = LocalDateTime.parse(request.validTo + "T23:59:59")
            it[totalQuantity] = request.totalQuantity
            it[version] = CouponTemplates.version + 1
            it[status] = request.status
        }
    }

    /**
     * Grant coupons to specific users manually.
     */
    suspend fun grantCouponsToUsers(
        templateId: Long,
        userIds: List<Long>,
        operator: String,
        scope: ClinicScope
    ): GrantResult = dbQuery {
        // 同一请求里的重复客户只发一张券，库存计算和发放循环必须共用这份去重结果。
        val distinctUserIds = userIds.distinct()

        // 先验证全部目标客户，任一越权/不存在就整体拒绝，避免出现部分发放。
        distinctUserIds.forEach { userId -> requireUserInScope(userId, scope) }

        // Check if template exists
        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq templateId }
            .toList()
            .singleOrNull()
            ?: return@dbQuery GrantResult.Error("优惠券模板不存在")

        if (template[CouponTemplates.status] != 1) {
            return@dbQuery GrantResult.Error("优惠券模板已停用，不能发放")
        }
        if (template[CouponTemplates.validTo].isBefore(LocalDateTime.now())) {
            return@dbQuery GrantResult.Error("优惠券模板已过期，不能发放")
        }

        // Check stock
        val issuedQuantity = template[CouponTemplates.issuedQuantity]
        val totalQuantity = template[CouponTemplates.totalQuantity]
        val remaining = totalQuantity - issuedQuantity

        if (remaining < distinctUserIds.size) {
            return@dbQuery GrantResult.Error("库存不足，剩余：$remaining，需要：${distinctUserIds.size}")
        }

        var successCount = 0
        val failedUsers = mutableListOf<Long>()

        for (userId in distinctUserIds) {
            try {
                when (CouponIssuanceService.issueToUser(
                    templateId = templateId,
                    userId = userId,
                    issueScene = "admin_grant",
                    requireStarted = false
                )) {
                    is CouponIssuanceService.Result.Error -> failedUsers.add(userId)
                    is CouponIssuanceService.Result.Success -> successCount++
                }
            } catch (e: Exception) {
                failedUsers.add(userId)
            }
        }

        if (failedUsers.isEmpty()) {
            GrantResult.Success(successCount)
        } else {
            GrantResult.PartialSuccess(successCount, failedUsers)
        }
    }

    /**
     * Get coupon usage statistics.
     */
    suspend fun getCouponStatistics(templateId: Long? = null): CouponStatisticsDto = dbQuery {
        val templates = if (templateId != null) {
            CouponTemplates.selectAll().where { CouponTemplates.id eq templateId }.toList()
        } else {
            CouponTemplates.selectAll().toList()
        }

        var totalIssued = 0
        var totalUsed = 0
        var totalRemaining = 0

        for (template in templates) {
            val issued = template[CouponTemplates.issuedQuantity]
            val used = template[CouponTemplates.usedQuantity]
            val total = template[CouponTemplates.totalQuantity]

            totalIssued += issued
            totalUsed += used
            totalRemaining += (total - issued)
        }

        val usageRate = if (totalIssued > 0) {
            (totalUsed.toDouble() / totalIssued.toDouble()) * 100
        } else 0.0

        CouponStatisticsDto(
            totalTemplates = templates.size,
            totalIssued = totalIssued,
            totalUsed = totalUsed,
            totalRemaining = totalRemaining,
            usageRate = String.format("%.2f", usageRate).toDouble()
        )
    }

    /**
     * Scan and redeem coupon by QR data.
     */
    suspend fun scanAndRedeemCoupon(
        qrData: String,
        orderAmount: Double?,
        appointmentId: Long?,
        operator: String,
        scope: ClinicScope
    ): ScanRedeemResult = dbQuery {
        // Parse QR data: couponCode|userId|couponId
        val parts = qrData.split("|")
        if (parts.size != 3) {
            return@dbQuery ScanRedeemResult.Error("无效的二维码格式")
        }

        val couponCode = parts[0]
        val userId = parts[1].toLongOrNull() ?: return@dbQuery ScanRedeemResult.Error("无效的用户ID")
        val couponId = parts[2].toLongOrNull() ?: return@dbQuery ScanRedeemResult.Error("无效的优惠券ID")

        // 核销权限以券持有人所属门店为准；越权异常不能被下方业务异常兜底吞成 400。
        requireUserInScope(userId, scope)

        try {
            val appointment = appointmentId?.let { id ->
                val row = Appointments.selectAll()
                    .where { (Appointments.id eq id) and (Appointments.userId eq userId) }
                    .forUpdate()
                    .toList()
                    .singleOrNull()
                    ?: return@dbQuery ScanRedeemResult.Error("关联预约不存在或不属于该客户")
                if (!scope.all && row[Appointments.clinicId] !in scope.clinicIds) {
                    return@dbQuery ScanRedeemResult.Error("关联预约不在当前账号的门店数据范围内")
                }
                row
            }

            when (val validation = CouponRuleValidator.validate(
                userId = userId,
                channel = CouponUseChannel.SCAN,
                userCouponId = couponId,
                couponCode = couponCode,
                amount = orderAmount?.toBigDecimal(),
                appointment = appointment
            )) {
                is CouponRuleValidator.Result.Error -> ScanRedeemResult.Error(validation.message)
                is CouponRuleValidator.Result.Success -> {
                    if (!CouponRuleValidator.markUsed(validation, appointmentId)) {
                        return@dbQuery ScanRedeemResult.Error("优惠券已使用或已过期")
                    }
                    ScanRedeemResult.Success(
                        couponName = validation.couponName,
                        faceValue = validation.faceValue.toDouble()
                    )
                }
            }
        } catch (e: Exception) {
            ScanRedeemResult.Error("核销失败: ${e.message}")
        }
    }

    /**
     * 分页查询用户优惠券记录（支持按客户关键字/用户ID/模板/状态筛选）。
     *
     * @param keyword 客户姓名/手机号/用户ID 关键字，与 userId 同时传入时以 userId 精确查为准
     */
    suspend fun getUserCoupons(
        keyword: String?,
        userId: Long?,
        templateId: Long?,
        status: String?,
        page: Int,
        pageSize: Int,
        scope: ClinicScope
    ): UserCouponsResponse = dbQuery {
        val empty = UserCouponsResponse(list = emptyList(), total = 0, page = page, pageSize = pageSize)
        if (userId != null) {
            requireUserInScope(userId, scope)
        }

        var query = UserCoupons.selectAll()
        val scopedUserIds = if (scope.all) null else restrictedScopedUserIds(scope)
        val trimmedKeyword = keyword?.trim()?.takeIf { it.isNotEmpty() }

        if (userId != null) {
            query = query.andWhere { UserCoupons.userId eq userId }
        } else if (trimmedKeyword != null) {
            val matchedUserIds = findUserIdsByKeyword(trimmedKeyword, scopedUserIds)
            if (matchedUserIds.isEmpty()) return@dbQuery empty
            query = query.andWhere { UserCoupons.userId inList matchedUserIds }
        } else if (scopedUserIds != null) {
            if (scopedUserIds.isEmpty()) return@dbQuery empty
            query = query.andWhere { UserCoupons.userId inList scopedUserIds }
        }
        if (templateId != null) {
            query = query.andWhere { UserCoupons.templateId eq templateId }
        }
        if (!status.isNullOrBlank()) {
            query = query.andWhere { UserCoupons.status eq status }
        }

        val total = query.count()
        val rows = query
            .orderBy(UserCoupons.createdAt, SortOrder.DESC)
            .limit(pageSize).offset((page - 1).toLong())
            .toList()

        // 批量加载模板名称，避免 N+1 查询
        val templateIds = rows.map { it[UserCoupons.templateId] }.distinct()
        val templateMap = if (templateIds.isNotEmpty()) {
            CouponTemplates.selectAll()
                .where { CouponTemplates.id inList templateIds }
                .toList()
                .associateBy { it[CouponTemplates.id] }
        } else emptyMap()

        // 批量加载用户信息，手机号与客户列表一致，走密文解密读取
        val userIdsInPage = rows.map { it[UserCoupons.userId] }.distinct()
        val usersById = if (userIdsInPage.isEmpty()) {
            emptyMap()
        } else {
            Users.selectAll()
                .where { Users.id inList userIdsInPage }
                .toList()
                .associateBy { it[Users.id] }
        }

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val list = rows.map { row ->
            val template = templateMap[row[UserCoupons.templateId]]
            val user = usersById[row[UserCoupons.userId]]
            UserCouponAdminDto(
                id = row[UserCoupons.id],
                userId = row[UserCoupons.userId],
                userName = resolveUserName(user),
                userPhone = PhoneCipherService.readPhone(
                    user?.get(Users.phoneCipher),
                    user?.get(Users.phone)
                ),
                templateId = row[UserCoupons.templateId],
                couponName = row[UserCoupons.nameSnapshot]
                    ?: template?.get(CouponTemplates.name)
                    ?: "未知优惠券",
                couponCode = row[UserCoupons.couponCode],
                // 展示发券时快照；模板实时字段只用于迁移前旧券兜底。
                couponType = row[UserCoupons.couponTypeSnapshot]
                    ?: template?.get(CouponTemplates.couponType),
                faceValue = row[UserCoupons.faceValueSnapshot]?.toDouble()
                    ?: template?.get(CouponTemplates.faceValue)?.toDouble(),
                minConsumption = row[UserCoupons.minConsumptionSnapshot]?.toDouble()
                    ?: template?.get(CouponTemplates.minConsumption)?.toDouble(),
                validTo = row[UserCoupons.validToSnapshot]?.format(formatter)
                    ?: template?.get(CouponTemplates.validTo)?.format(formatter),
                issueScene = row[UserCoupons.issueScene],
                issuePeriod = row[UserCoupons.issuePeriod],
                status = row[UserCoupons.status],
                usedAt = row[UserCoupons.usedAt]?.format(formatter),
                createdAt = row[UserCoupons.createdAt].format(formatter)
            )
        }

        UserCouponsResponse(list = list, total = total, page = page, pageSize = pageSize)
    }

    /**
     * 删除优惠券模板。已发放过的模板禁止物理删除，避免破坏用户券的引用完整性。
     */
    suspend fun deleteCouponTemplate(id: Long): DeleteCouponResult = dbQuery {
        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq id }
            .toList()
            .singleOrNull()
            ?: return@dbQuery DeleteCouponResult.Error("优惠券模板不存在")

        val issued = template[CouponTemplates.issuedQuantity]
        if (issued > 0) {
            return@dbQuery DeleteCouponResult.Error("该模板已发放 $issued 张，无法删除，建议改为停用")
        }

        val ruleCount = CouponIssueRules.selectAll()
            .where { CouponIssueRules.templateId eq id }
            .count()
        if (ruleCount > 0) {
            return@dbQuery DeleteCouponResult.Error("该模板已被 $ruleCount 条自动发券规则引用，请先调整或删除规则")
        }

        CouponTemplates.deleteWhere { CouponTemplates.id eq id }
        DeleteCouponResult.Success
    }

    /**
     * 撤销一张已发放但未核销的用户优惠券。
     *
     * 仅允许撤销「未使用」的券：已核销的券代表一笔已完成的抵扣，撤销会破坏
     * 消费记录里的 user_coupon_id 引用与模板 used_quantity 口径，应由消费撤销链路处理。
     * 撤销同时回退模板的 issued_quantity，使库存与在途券数量重新对齐。
     */
    suspend fun revokeUserCoupon(id: Long, scope: ClinicScope): Unit = dbQuery {
        val coupon = UserCoupons.selectAll()
            .where { UserCoupons.id eq id }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("优惠券发放记录不存在")

        requireUserInScope(coupon[UserCoupons.userId], scope)

        if (coupon[UserCoupons.status] != "unused") {
            throw ValidationException(
                "仅未使用的优惠券可撤销，当前状态为「${couponStatusText(coupon[UserCoupons.status])}」"
            )
        }

        UserCoupons.deleteWhere { UserCoupons.id eq id }

        CouponIssuanceService.decrementIssuedQuantity(coupon[UserCoupons.templateId])
    }

    /** 查询所有自动发券规则。 */
    suspend fun getCouponIssueRules(): List<CouponIssueRuleDto> = dbQuery {
        val rules = CouponIssueRules.selectAll()
            .orderBy(CouponIssueRules.id, SortOrder.ASC)
            .toList()
        val templateIds = rules.map { it[CouponIssueRules.templateId] }.distinct()
        val templates = if (templateIds.isEmpty()) emptyMap() else {
            CouponTemplates.selectAll()
                .where { CouponTemplates.id inList templateIds }
                .toList()
                .associateBy { it[CouponTemplates.id] }
        }
        val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        rules.map { row ->
            val template = templates[row[CouponIssueRules.templateId]]
            CouponIssueRuleDto(
                id = row[CouponIssueRules.id],
                scene = row[CouponIssueRules.scene],
                templateId = row[CouponIssueRules.templateId],
                templateName = template?.get(CouponTemplates.name) ?: "已删除模板",
                beneficiaryType = row[CouponIssueRules.beneficiaryType],
                triggerType = row[CouponIssueRules.triggerType],
                repeatType = row[CouponIssueRules.repeatType],
                advanceDays = row[CouponIssueRules.advanceDays],
                minMemberLevelCode = row[CouponIssueRules.minMemberLevelCode],
                inactivityDays = row[CouponIssueRules.inactivityDays],
                couponValidDays = row[CouponIssueRules.couponValidDays],
                quantity = row[CouponIssueRules.quantity],
                perUserLimit = row[CouponIssueRules.perUserLimit],
                enabled = row[CouponIssueRules.enabled],
                validFrom = row[CouponIssueRules.validFrom]?.format(dateFormatter),
                validTo = row[CouponIssueRules.validTo]?.format(dateFormatter),
                version = row[CouponIssueRules.version]
            )
        }
    }

    /** 发券规则可用的会员等级选项，复用 coupon:view 权限，避免额外依赖会员等级管理权限。 */
    suspend fun getCouponMemberLevelOptions(): List<CouponMemberLevelOptionDto> = dbQuery {
        MemberLevels.selectAll()
            .where { MemberLevels.status eq 1 }
            .orderBy(MemberLevels.levelCode, SortOrder.ASC)
            .toList()
            .map { row ->
                CouponMemberLevelOptionDto(
                    levelCode = row[MemberLevels.levelCode],
                    levelName = row[MemberLevels.levelName]
                )
            }
    }

    /** 新建自动发券规则。场景、触发方式和重复方式由业务触发器约束。 */
    suspend fun createCouponIssueRule(request: CouponIssueRuleRequest): Long = dbQuery {
        val policy = validateIssueRuleRequest(request)
        val exists = CouponIssueRules.selectAll()
            .where { CouponIssueRules.scene eq request.scene }
            .count() > 0
        if (exists) throw ValidationException("该发券场景已存在规则，请直接编辑")

        CouponIssueRules.insert {
            it[scene] = request.scene
            it[templateId] = request.templateId
            it[beneficiaryType] = policy.beneficiary
            it[triggerType] = policy.triggerType
            it[repeatType] = policy.repeatType
            it[advanceDays] = request.advanceDays
            it[minMemberLevelCode] = request.minMemberLevelCode
            it[inactivityDays] = request.inactivityDays
            it[couponValidDays] = request.couponValidDays
            it[quantity] = request.quantity
            it[perUserLimit] = request.perUserLimit
            it[enabled] = request.enabled
            it[validFrom] = parseRuleDate(request.validFrom, endOfDay = false)
            it[validTo] = parseRuleDate(request.validTo, endOfDay = true)
            it[version] = 1
        } get CouponIssueRules.id
    }

    /** 编辑自动发券规则；版本递增后，新发券按新规则，历史券继续使用旧快照。 */
    suspend fun updateCouponIssueRule(id: Long, request: CouponIssueRuleRequest): Unit = dbQuery {
        val rule = CouponIssueRules.selectAll()
            .where { CouponIssueRules.id eq id }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("发券规则不存在")
        val policy = validateIssueRuleRequest(request, excludeRuleId = id)

        CouponIssueRules.update({ CouponIssueRules.id eq rule[CouponIssueRules.id] }) {
            it[scene] = request.scene
            it[templateId] = request.templateId
            it[beneficiaryType] = policy.beneficiary
            it[triggerType] = policy.triggerType
            it[repeatType] = policy.repeatType
            it[advanceDays] = request.advanceDays
            it[minMemberLevelCode] = request.minMemberLevelCode
            it[inactivityDays] = request.inactivityDays
            it[couponValidDays] = request.couponValidDays
            it[quantity] = request.quantity
            it[perUserLimit] = request.perUserLimit
            it[enabled] = request.enabled
            it[validFrom] = parseRuleDate(request.validFrom, endOfDay = false)
            it[validTo] = parseRuleDate(request.validTo, endOfDay = true)
            it[version] = rule[CouponIssueRules.version] + 1
            it[updatedAt] = LocalDateTime.now()
        }
    }

    /** 删除自动发券规则；已经产生过用户券的规则只允许停用，避免历史溯源丢失。 */
    suspend fun deleteCouponIssueRule(id: Long): Unit = dbQuery {
        val issued = UserCoupons.selectAll()
            .where { UserCoupons.issueRuleId eq id }
            .count()
        if (issued > 0) throw ValidationException("该规则已发放 $issued 张券，无法删除，请改为停用")
        CouponIssueRules.deleteWhere { CouponIssueRules.id eq id }
    }

    private suspend fun validateIssueRuleRequest(
        request: CouponIssueRuleRequest,
        excludeRuleId: Long? = null
    ): IssueScenePolicy {
        val policy = supportedIssueScenes[request.scene]
            ?: throw ValidationException("不支持的发券场景：${request.scene}")
        if (request.triggerType != policy.triggerType) {
            throw ValidationException("该场景必须使用 ${policy.triggerType} 触发方式")
        }
        if (request.repeatType != policy.repeatType) {
            throw ValidationException("该场景必须使用 ${policy.repeatType} 重复方式")
        }
        if (request.advanceDays < 0) throw ValidationException("提前天数不能小于 0")
        if (request.minMemberLevelCode != null && request.minMemberLevelCode < 1) {
            throw ValidationException("最低会员等级必须大于 0")
        }
        if (request.couponValidDays != null && request.couponValidDays <= 0) {
            throw ValidationException("券有效期天数必须大于 0")
        }
        if (request.scene == CouponIssueRuleService.Scene.INACTIVE_WINBACK &&
            (request.inactivityDays == null || request.inactivityDays <= 0)
        ) {
            throw ValidationException("沉睡召回规则必须填写大于 0 的未到店天数")
        }
        if (request.quantity <= 0) throw ValidationException("每次发放数量必须大于 0")
        if (request.perUserLimit < 0) throw ValidationException("每人限领数量不能小于 0")

        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq request.templateId }
            .toList()
            .singleOrNull()
            ?: throw ValidationException("优惠券模板不存在")
        if (template[CouponTemplates.status] != 1 && request.enabled == 1) {
            throw ValidationException("启用中的发券规则不能绑定停用模板")
        }

        val start = parseRuleDate(request.validFrom, endOfDay = false)
        val end = parseRuleDate(request.validTo, endOfDay = true)
        if (start != null && end != null && start.isAfter(end)) {
            throw ValidationException("发券规则开始日期不能晚于结束日期")
        }

        val duplicated = CouponIssueRules.selectAll()
            .where { CouponIssueRules.scene eq request.scene }
            .toList()
            .any { it[CouponIssueRules.id] != excludeRuleId }
        if (duplicated) throw ValidationException("该发券场景已存在规则")
        return policy
    }

    private fun parseRuleDate(value: String?, endOfDay: Boolean): LocalDateTime? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { LocalDateTime.parse(raw + if (endOfDay) "T23:59:59" else "T00:00:00") }
            .getOrElse { throw ValidationException("发券规则日期格式应为 yyyy-MM-dd") }
    }

    private data class IssueScenePolicy(
        val beneficiary: String,
        val triggerType: String,
        val repeatType: String
    )

    private val supportedIssueScenes = mapOf(
        CouponIssueRuleService.Scene.REGISTRATION_NEW_USER to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.EVENT_USER,
            CouponIssueRuleService.Trigger.EVENT,
            CouponIssueRuleService.Repeat.EVENT
        ),
        CouponIssueRuleService.Scene.MEMBER_LEVEL_UPGRADE to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.EVENT_USER,
            CouponIssueRuleService.Trigger.EVENT,
            CouponIssueRuleService.Repeat.ROLLING
        ),
        CouponIssueRuleService.Scene.BIRTHDAY_ANNUAL to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.EVENT_USER,
            CouponIssueRuleService.Trigger.SCHEDULE,
            CouponIssueRuleService.Repeat.ANNUAL
        ),
        CouponIssueRuleService.Scene.INACTIVE_WINBACK to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.EVENT_USER,
            CouponIssueRuleService.Trigger.SCHEDULE,
            CouponIssueRuleService.Repeat.ROLLING
        ),
        CouponIssueRuleService.Scene.REFEREE_FIRST_CONSUMPTION to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.EVENT_USER,
            CouponIssueRuleService.Trigger.EVENT,
            CouponIssueRuleService.Repeat.EVENT
        ),
        CouponIssueRuleService.Scene.REFERRER_FIRST_CONSUMPTION to IssueScenePolicy(
            CouponIssueRuleService.Beneficiary.REFERRER,
            CouponIssueRuleService.Trigger.EVENT,
            CouponIssueRuleService.Repeat.EVENT
        )
    )

    private fun couponStatusText(status: String): String = when (status) {
        "unused" -> "未使用"
        "used" -> "已使用"
        "expired" -> "已过期"
        else -> status
    }

}

// DTOs

@Serializable
data class CouponTemplateDto(
    val id: Long,
    val name: String,
    val couponType: String,
    val faceValue: Double,
    val minConsumption: Double,
    val applicableDepartments: String?,
    val validFrom: String,
    val validTo: String,
    val totalQuantity: Int,
    val issuedQuantity: Int,
    val usedQuantity: Int,
    val version: Int,
    val status: Int
)

@Serializable
data class CreateCouponTemplateRequest(
    val name: String,
    val couponType: String,
    val faceValue: Double,
    val minConsumption: Double = 0.0,
    val applicableDepartments: String? = null,
    val validFrom: String,
    val validTo: String,
    val totalQuantity: Int,
    val status: Int = 1
)

@Serializable
data class UpdateCouponTemplateRequest(
    val name: String,
    val couponType: String,
    val faceValue: Double,
    val minConsumption: Double = 0.0,
    val applicableDepartments: String? = null,
    val validFrom: String,
    val validTo: String,
    val totalQuantity: Int,
    val status: Int = 1
)

@Serializable
data class GrantCouponsRequest(
    val templateId: Long,
    val userIds: List<Long>
)

sealed class GrantResult {
    @Serializable
    data class Success(val count: Int) : GrantResult()
    @Serializable
    data class PartialSuccess(val successCount: Int, val failedUsers: List<Long>) : GrantResult()
    @Serializable
    data class Error(val message: String) : GrantResult()
}

@Serializable
data class CouponStatisticsDto(
    val totalTemplates: Int,
    val totalIssued: Int,
    val totalUsed: Int,
    val totalRemaining: Int,
    val usageRate: Double
)

@Serializable
data class ScanRedeemRequest(
    val qrData: String, // Format: couponCode|userId|couponId
    /** 现金券或有门槛券核销时填写的订单金额 */
    val orderAmount: Double? = null,
    /** 券限科室或服务券需要绑定时填写的预约 ID */
    val appointmentId: Long? = null
)

@Serializable
data class CouponIssueRuleDto(
    val id: Long,
    val scene: String,
    val templateId: Long,
    val templateName: String,
    val beneficiaryType: String,
    val triggerType: String,
    val repeatType: String,
    val advanceDays: Int,
    val minMemberLevelCode: Int?,
    val inactivityDays: Int?,
    val couponValidDays: Int?,
    val quantity: Int,
    val perUserLimit: Int,
    val enabled: Int,
    val validFrom: String?,
    val validTo: String?,
    val version: Int
)

@Serializable
data class CouponMemberLevelOptionDto(
    val levelCode: Int,
    val levelName: String
)

@Serializable
data class CouponIssueRuleRequest(
    val scene: String,
    val templateId: Long,
    val triggerType: String,
    val repeatType: String,
    val advanceDays: Int = 0,
    val minMemberLevelCode: Int? = null,
    val inactivityDays: Int? = null,
    val couponValidDays: Int? = null,
    val quantity: Int = 1,
    val perUserLimit: Int = 1,
    val enabled: Int = 0,
    val validFrom: String? = null,
    val validTo: String? = null
)

/**
 * 扫码核销成功后的回执。
 *
 * 必须用具名 DTO：`mapOf("couponName" to String, "faceValue" to Double)` 会被推断成
 * 交叉类型 `Map<String, Comparable<*> & Serializable>`，没有序列化器，表现为
 * 「核销已生效但接口返回 400 请求体解析失败」。
 */
@Serializable
data class ScanRedeemResponse(
    val couponName: String,
    val faceValue: Double
)

sealed class ScanRedeemResult {
    @Serializable
    data class Success(val couponName: String, val faceValue: Double) : ScanRedeemResult()
    @Serializable
    data class Error(val message: String) : ScanRedeemResult()
}

@Serializable
data class UserCouponAdminDto(
    val id: Long,
    val userId: Long,
    val userName: String? = null,
    val userPhone: String? = null,
    val templateId: Long,
    val couponName: String,
    val couponCode: String,
    /** discount/cash/service，消费录入仅支持 cash 抵扣 */
    val couponType: String? = null,
    val faceValue: Double? = null,
    val minConsumption: Double? = null,
    val validTo: String? = null,
    val issueScene: String? = null,
    val issuePeriod: String? = null,
    val status: String,
    val usedAt: String?,
    val createdAt: String
)

@Serializable
data class UserCouponsResponse(
    val list: List<UserCouponAdminDto>,
    val total: Long,
    val page: Int,
    val pageSize: Int
)

sealed class DeleteCouponResult {
    @Serializable
    object Success : DeleteCouponResult()
    @Serializable
    data class Error(val message: String) : DeleteCouponResult()
}
