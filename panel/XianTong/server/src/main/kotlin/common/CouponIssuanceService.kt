package com.dentalclinic.common

import com.dentalclinic.admin.entity.CouponIssueRules
import com.dentalclinic.admin.entity.CouponTemplates
import com.dentalclinic.admin.entity.UserCoupons
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * 优惠券统一发放服务。
 *
 * 所有发券入口都必须走本服务，以保证：
 * - 发券时保存完整规则快照，后续修改模板不影响历史券；
 * - 库存检查与扣减在模板行锁内完成；
 * - 自动发券可用 issueKey 做事件级幂等。
 *
 * 本服务不自行开启事务，调用方必须已经处于 dbQuery/事务中。
 */
object CouponIssuanceService {

    data class IssuedCoupon(
        val userCouponId: Long,
        val couponCode: String,
        val templateName: String,
        val faceValue: Double,
        val validTo: String,
        val alreadyIssued: Boolean = false
    )

    sealed class Result {
        data class Success(
            val coupons: List<IssuedCoupon>,
            val remaining: Int,
            val alreadyIssued: Boolean = false
        ) : Result()

        data class Error(val message: String) : Result()
    }

    /**
     * 向单个用户发放优惠券。
     *
     * @param requireStarted 是否要求发券时已经到达模板 validFrom。公开领取为 true；
     *                       后台定向发放允许提前发给用户，用户可等到生效日再使用。
     * @param eventKey 自动发券事件键。传值后按 quantity 生成唯一 issueKey，重复事件不会重复发券。
     */
    suspend fun issueToUser(
        templateId: Long,
        userId: Long,
        quantity: Int = 1,
        issueScene: String? = null,
        issuePeriod: String? = null,
        issueRule: ResultRow? = null,
        eventKey: String? = null,
        validFromOverride: LocalDateTime? = null,
        validToOverride: LocalDateTime? = null,
        requireStarted: Boolean = true,
        now: LocalDateTime = LocalDateTime.now()
    ): Result {
        if (quantity <= 0) return Result.Error("发券数量必须大于 0")

        // 模板行锁同时覆盖库存读取、用户券插入和已发数量更新，防止并发超发。
        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq templateId }
            .forUpdate()
            .toList()
            .singleOrNull()
            ?: return Result.Error("优惠券模板不存在")

        if (template[CouponTemplates.status] != 1) {
            return Result.Error("优惠券模板已停用，不能发放")
        }
        if (requireStarted && now.isBefore(template[CouponTemplates.validFrom])) {
            return Result.Error("优惠券尚未生效")
        }
        if (now.isAfter(template[CouponTemplates.validTo])) {
            return Result.Error("优惠券模板已过期，不能发放")
        }

        val issueKeys = eventKey?.takeIf { it.isNotBlank() }?.let { key ->
            (1..quantity).map { index -> "$key#$index" }
        }.orEmpty()

        if (issueKeys.isNotEmpty()) {
            val existing = UserCoupons.selectAll()
                .where { (UserCoupons.userId eq userId) and (UserCoupons.issueKey inList issueKeys) }
                .toList()
            if (existing.size == issueKeys.size) {
                return Result.Success(
                    coupons = existing.map { it.toIssuedCoupon(alreadyIssued = true) },
                    remaining = (template[CouponTemplates.totalQuantity] - template[CouponTemplates.issuedQuantity]).coerceAtLeast(
                        0
                    ),
                    alreadyIssued = true
                )
            }
            if (existing.isNotEmpty()) {
                return Result.Error("发券幂等键存在部分冲突，请联系管理员核对发券记录")
            }
        }

        val issued = template[CouponTemplates.issuedQuantity]
        val total = template[CouponTemplates.totalQuantity]
        val remaining = (total - issued).coerceAtLeast(0)
        if (quantity > remaining) {
            return Result.Error("库存不足，剩余：$remaining，需要：$quantity")
        }

        val ruleId = issueRule?.get(CouponIssueRules.id)
        val ruleVersion = issueRule?.get(CouponIssueRules.version)
        val issuedCoupons = mutableListOf<IssuedCoupon>()
        for (index in 1..quantity) {
            val issueKey = issueKeys.getOrNull(index - 1)
            val couponCode = generateCouponCode(templateId)
            val userCouponId = UserCoupons.insert {
                it[UserCoupons.userId] = userId
                it[UserCoupons.templateId] = templateId
                it[UserCoupons.couponCode] = couponCode
                it[UserCoupons.status] = "unused"
                it[UserCoupons.nameSnapshot] = template[CouponTemplates.name]
                it[UserCoupons.couponTypeSnapshot] = template[CouponTemplates.couponType]
                it[UserCoupons.faceValueSnapshot] = template[CouponTemplates.faceValue]
                it[UserCoupons.minConsumptionSnapshot] = template[CouponTemplates.minConsumption]
                it[UserCoupons.applicableDepartmentsSnapshot] = template[CouponTemplates.applicableDepartments]
                it[UserCoupons.validFromSnapshot] = validFromOverride ?: template[CouponTemplates.validFrom]
                it[UserCoupons.validToSnapshot] = validToOverride ?: template[CouponTemplates.validTo]
                it[UserCoupons.templateVersionSnapshot] = template[CouponTemplates.version]
                it[UserCoupons.issueRuleId] = ruleId
                it[UserCoupons.issueRuleVersionSnapshot] = ruleVersion
                it[UserCoupons.issueScene] = issueScene
                it[UserCoupons.issuePeriod] = issuePeriod
                it[UserCoupons.issueKey] = issueKey
            } get UserCoupons.id

            issuedCoupons += IssuedCoupon(
                userCouponId = userCouponId,
                couponCode = couponCode,
                templateName = template[CouponTemplates.name],
                faceValue = template[CouponTemplates.faceValue].toDouble(),
                validTo = (validToOverride ?: template[CouponTemplates.validTo]).format(COUPON_DATE_TIME_FORMATTER)
            )
        }

        CouponTemplates.update({ CouponTemplates.id eq templateId }) {
            it[CouponTemplates.issuedQuantity] = issued + quantity
        }

        return Result.Success(
            coupons = issuedCoupons,
            remaining = (remaining - quantity).coerceAtLeast(0)
        )
    }

    /** 撤销未使用券时回退模板库存；调用方负责先确认券状态为 unused。 */
    suspend fun decrementIssuedQuantity(templateId: Long) {
        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq templateId }
            .forUpdate()
            .toList()
            .singleOrNull() ?: return
        CouponTemplates.update({ CouponTemplates.id eq templateId }) {
            it[CouponTemplates.issuedQuantity] = (template[CouponTemplates.issuedQuantity] - 1).coerceAtLeast(0)
        }
    }

    private fun ResultRow.toIssuedCoupon(alreadyIssued: Boolean): IssuedCoupon {
        val name = this[UserCoupons.nameSnapshot] ?: "优惠券"
        val faceValue = this[UserCoupons.faceValueSnapshot]?.toDouble() ?: 0.0
        val validTo = this[UserCoupons.validToSnapshot]?.format(COUPON_DATE_TIME_FORMATTER) ?: ""
        return IssuedCoupon(
            userCouponId = this[UserCoupons.id],
            couponCode = this[UserCoupons.couponCode],
            templateName = name,
            faceValue = faceValue,
            validTo = validTo,
            alreadyIssued = alreadyIssued
        )
    }

    private fun generateCouponCode(templateId: Long): String {
        val suffix = UUID.randomUUID().toString().replace("-", "").take(12).uppercase()
        return "CPN${templateId}${suffix}"
    }

    val COUPON_DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
}
