package com.dentalclinic.common

import com.dentalclinic.admin.entity.Appointments
import com.dentalclinic.admin.entity.CouponTemplates
import com.dentalclinic.admin.entity.UserCoupons
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.math.BigDecimal
import java.time.LocalDateTime

/** 优惠券使用入口。各入口共享同一套券规则，只对业务能力和上下文做差异校验。 */
enum class CouponUseChannel {
    APPOINTMENT,
    CONSUMPTION,
    SCAN
}

object CouponRuleValidator {

    sealed class Result {
        data class Success(
            val userCouponId: Long,
            val templateId: Long,
            val couponName: String,
            val couponType: String,
            val faceValue: BigDecimal,
            val minConsumption: BigDecimal,
            val applicableDepartments: String?,
            val deduct: BigDecimal
        ) : Result()

        data class Error(val message: String) : Result()
    }

    /**
     * 统一校验优惠券归属、状态、有效期、类型、门槛和适用科室。
     *
     * 本方法会对 user_coupon 行加锁，调用方必须在事务内执行；同一事务后续再调用 markUsed。
     */
    suspend fun validate(
        userId: Long,
        channel: CouponUseChannel,
        userCouponId: Long? = null,
        couponCode: String? = null,
        amount: BigDecimal? = null,
        appointment: ResultRow? = null,
        now: LocalDateTime = LocalDateTime.now()
    ): Result {
        if (userCouponId == null && couponCode.isNullOrBlank()) {
            return Result.Error("请选择有效优惠券")
        }

        val normalizedCode = couponCode?.trim()
        val couponQuery = UserCoupons.selectAll().where {
            (UserCoupons.userId eq userId) and
                    if (userCouponId != null) {
                        if (normalizedCode.isNullOrBlank()) {
                            (UserCoupons.id eq userCouponId)
                        } else {
                            (UserCoupons.id eq userCouponId) and (UserCoupons.couponCode eq normalizedCode)
                        }
                    } else {
                        (UserCoupons.couponCode eq normalizedCode!!)
                    }
        }.forUpdate().toList()
        val coupon = couponQuery.singleOrNull() ?: return Result.Error("优惠券不存在")

        if (coupon[UserCoupons.status] != "unused") {
            return Result.Error(if (coupon[UserCoupons.status] == "used") "优惠券已使用" else "优惠券已过期")
        }

        val template = if (
            coupon[UserCoupons.nameSnapshot] == null ||
            coupon[UserCoupons.couponTypeSnapshot] == null ||
            coupon[UserCoupons.faceValueSnapshot] == null ||
            coupon[UserCoupons.minConsumptionSnapshot] == null ||
            coupon[UserCoupons.validFromSnapshot] == null ||
            coupon[UserCoupons.validToSnapshot] == null
        ) {
            CouponTemplates.selectAll()
                .where { CouponTemplates.id eq coupon[UserCoupons.templateId] }
                .toList()
                .singleOrNull()
        } else {
            null
        }

        val couponName = coupon[UserCoupons.nameSnapshot] ?: template?.get(CouponTemplates.name)
        ?: return Result.Error("优惠券规则快照不完整")
        val couponType = coupon[UserCoupons.couponTypeSnapshot] ?: template?.get(CouponTemplates.couponType)
        ?: return Result.Error("优惠券类型缺失")
        val faceValue = coupon[UserCoupons.faceValueSnapshot] ?: template?.get(CouponTemplates.faceValue)
        ?: return Result.Error("优惠券面额缺失")
        val minConsumption = coupon[UserCoupons.minConsumptionSnapshot] ?: template?.get(CouponTemplates.minConsumption)
        ?: BigDecimal.ZERO
        val validFrom = coupon[UserCoupons.validFromSnapshot] ?: template?.get(CouponTemplates.validFrom)
        ?: return Result.Error("优惠券有效期缺失")
        val validTo = coupon[UserCoupons.validToSnapshot] ?: template?.get(CouponTemplates.validTo)
        ?: return Result.Error("优惠券有效期缺失")
        val applicableDepartments = coupon[UserCoupons.applicableDepartmentsSnapshot]
            ?: template?.get(CouponTemplates.applicableDepartments)

        if (now.isBefore(validFrom)) return Result.Error("优惠券尚未生效")
        if (now.isAfter(validTo)) return Result.Error("优惠券已过期")

        CouponRulePolicy.validateChannelType(channel, couponType)?.let { return Result.Error(it) }
        CouponRulePolicy.validateThreshold(couponName, minConsumption, amount)?.let { return Result.Error(it) }

        val departmentIds = parseDepartmentIds(applicableDepartments)
        if (departmentIds.isNotEmpty()) {
            val departmentId = appointment?.get(Appointments.departmentId)
                ?: return Result.Error("该优惠券限定科室使用，请先关联本次就诊的预约记录")
            if (departmentId !in departmentIds) {
                return Result.Error("本次就诊科室不在该优惠券的适用范围内")
            }
        }

        val deduct = CouponRulePolicy.calculateDeduct(couponType, faceValue, amount)
            ?: return Result.Error("现金券核销必须填写订单金额")

        return Result.Success(
            userCouponId = coupon[UserCoupons.id],
            templateId = coupon[UserCoupons.templateId],
            couponName = couponName,
            couponType = couponType,
            faceValue = faceValue,
            minConsumption = minConsumption,
            applicableDepartments = applicableDepartments,
            deduct = deduct
        )
    }

    /** 原子标记已使用并累加模板使用量；必须在 validate 成功后的同一事务内调用。 */
    suspend fun markUsed(
        coupon: Result.Success,
        appointmentId: Long? = null,
        now: LocalDateTime = LocalDateTime.now()
    ): Boolean {
        val marked = UserCoupons.update({
            (UserCoupons.id eq coupon.userCouponId) and (UserCoupons.status eq "unused")
        }) {
            it[UserCoupons.status] = "used"
            it[UserCoupons.usedAt] = now
            it[UserCoupons.appointmentId] = appointmentId
        }
        if (marked == 0) return false

        CouponTemplates.update({ CouponTemplates.id eq coupon.templateId }) {
            it[CouponTemplates.usedQuantity] = CouponTemplates.usedQuantity + 1
        }
        return true
    }

    private fun parseDepartmentIds(raw: String?): List<Long> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            Json.parseToJsonElement(raw).jsonArray.mapNotNull { it.jsonPrimitive.longOrNull }
        }.getOrDefault(emptyList())
    }
}

/** 不依赖数据库的优惠券规则策略，便于单元测试并保证三个入口使用同一口径。 */
object CouponRulePolicy {
    fun validateChannelType(channel: CouponUseChannel, couponType: String): String? = when (channel) {
        CouponUseChannel.APPOINTMENT -> if (couponType != "service") {
            "预约仅支持服务券，现金券请在消费结算时使用"
        } else null

        CouponUseChannel.CONSUMPTION -> if (couponType != "cash") {
            when (couponType) {
                "discount" -> "折扣券暂不支持在消费录入中抵扣，请改用现金券"
                "service" -> "服务券请在预约或扫码服务核销时使用，不参与金额抵扣"
                else -> "未知的优惠券类型：$couponType"
            }
        } else null

        CouponUseChannel.SCAN -> if (couponType !in setOf("cash", "service")) {
            "扫码核销暂不支持折扣券"
        } else null
    }

    fun validateThreshold(couponName: String, minConsumption: BigDecimal, amount: BigDecimal?): String? {
        if (amount != null && amount < BigDecimal.ZERO) return "订单金额不能小于 0"
        if (minConsumption <= BigDecimal.ZERO) return null
        if (amount == null) return "优惠券需达到使用门槛，请填写本次订单金额"
        if (amount < minConsumption) {
            return "消费金额未达「$couponName」的使用门槛 $minConsumption 元"
        }
        return null
    }

    fun calculateDeduct(couponType: String, faceValue: BigDecimal, amount: BigDecimal?): BigDecimal? {
        if (couponType != "cash") return BigDecimal.ZERO
        if (amount == null) return null
        return faceValue.min(amount)
    }
}
