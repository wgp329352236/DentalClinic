package com.dentalclinic.user.service

import com.dentalclinic.admin.entity.Appointments
import com.dentalclinic.admin.entity.CouponTemplates
import com.dentalclinic.admin.entity.UserCoupons
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.CouponIssuanceService
import com.dentalclinic.common.CouponUsageSupport
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.r2dbc.selectAll
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Coupon service for user voucher management.
 */
class CouponService : BaseService() {

    /**
     * Get user's coupon list.
     *
     * 展示字段优先读取发券时快照；模板后续改名、改面额、改有效期不会追溯影响历史券。
     */
    suspend fun getUserCoupons(userId: Long, status: String?): List<UserCouponDto> = dbQuery {
        val coupons = UserCoupons.selectAll()
            .where { UserCoupons.userId eq userId }
            .orderBy(UserCoupons.createdAt, SortOrder.DESC)
            .toList()

        // 仅为迁移前/异常缺失快照的历史券提供兜底，新券完全不依赖模板实时字段。
        val templateIds = coupons.filter { it[UserCoupons.validToSnapshot] == null }.map { it[UserCoupons.templateId] }.distinct()
        val templates = if (templateIds.isEmpty()) emptyMap() else {
            CouponTemplates.selectAll()
                .where { CouponTemplates.id inList templateIds }
                .toList()
                .associateBy { it[CouponTemplates.id] }
        }
        val now = LocalDateTime.now()
        val formatter = CouponIssuanceService.COUPON_DATE_TIME_FORMATTER

        coupons.mapNotNull { couponRow ->
            val template = templates[couponRow[UserCoupons.templateId]]
            val couponName = couponRow[UserCoupons.nameSnapshot] ?: template?.get(CouponTemplates.name) ?: return@mapNotNull null
            val couponType = couponRow[UserCoupons.couponTypeSnapshot] ?: template?.get(CouponTemplates.couponType) ?: return@mapNotNull null
            val faceValue = couponRow[UserCoupons.faceValueSnapshot] ?: template?.get(CouponTemplates.faceValue) ?: return@mapNotNull null
            val minConsumption = couponRow[UserCoupons.minConsumptionSnapshot] ?: template?.get(CouponTemplates.minConsumption) ?: return@mapNotNull null
            val validFrom = couponRow[UserCoupons.validFromSnapshot] ?: template?.get(CouponTemplates.validFrom) ?: return@mapNotNull null
            val validTo = couponRow[UserCoupons.validToSnapshot] ?: template?.get(CouponTemplates.validTo) ?: return@mapNotNull null
            val effectiveStatus = effectiveStatus(couponRow[UserCoupons.status], validTo, now)
            if (!status.isNullOrEmpty() && effectiveStatus != status) {
                return@mapNotNull null
            }

            UserCouponDto(
                id = couponRow[UserCoupons.id],
                couponCode = couponRow[UserCoupons.couponCode],
                templateName = couponName,
                couponType = couponType,
                faceValue = faceValue.toDouble(),
                minConsumption = minConsumption.toDouble(),
                validFrom = validFrom.format(formatter),
                validTo = validTo.format(formatter),
                status = effectiveStatus,
                usedAt = couponRow[UserCoupons.usedAt]?.format(formatter)
            )
        }
    }

    /**
     * Redeem (use) a coupon.
     */
    suspend fun redeemCoupon(userId: Long, couponCode: String, appointmentId: Long?): CouponRedeemResult {
        return dbQuery {
            if (appointmentId != null) {
                Appointments.selectAll()
                    .where {
                        (Appointments.id eq appointmentId) and
                            (Appointments.userId eq userId) and
                            (Appointments.status neq "cancelled")
                    }
                    .forUpdate()
                    .toList()
                    .singleOrNull()
                    ?: return@dbQuery CouponRedeemResult.Error("预约不存在或已取消")
            }

            when (val result = CouponUsageSupport.use(userId, couponCode, appointmentId)) {
                is CouponUsageSupport.UseResult.Error -> CouponRedeemResult.Error(result.message)
                is CouponUsageSupport.UseResult.Success -> CouponRedeemResult.Success(
                    couponName = result.couponName,
                    faceValue = result.faceValue
                )
            }
        }
    }

    /**
     * Claim a coupon by template ID.
     *
     * @param eventKey 仅供推广领券等自动发放链路使用；相同事件重复调用返回已发券，不重复占用库存。
     */
    suspend fun claimCoupon(userId: Long, templateId: Long, eventKey: String? = null): CouponClaimResult = dbQuery {
        when (val issued = CouponIssuanceService.issueToUser(
            templateId = templateId,
            userId = userId,
            issueScene = "manual_claim",
            eventKey = eventKey,
            requireStarted = true
        )) {
            is CouponIssuanceService.Result.Error -> CouponClaimResult.Error(issued.message)
            is CouponIssuanceService.Result.Success -> {
                val coupon = issued.coupons.firstOrNull()
                    ?: return@dbQuery CouponClaimResult.Error("发券失败，请稍后重试")
                CouponClaimResult.Success(
                    couponCode = coupon.couponCode,
                    couponName = coupon.templateName,
                    faceValue = coupon.faceValue,
                    validTo = coupon.validTo
                )
            }
        }
    }

    /**
     * 推广领券（扫码进入小程序自动领取，需求：领 2 张）。
     *
     * 与普通领取的差异：
     * ① 幂等：该用户只要领过该模板任意一张（含此前普通领取）直接拒绝；
     * ② 一次发 2 张，使用稳定 issueKey 防止并发扫码重复发券。
     */
    suspend fun claimPromo(userId: Long, templateId: Long): PromoClaimResult = dbQuery {
        val alreadyClaimed = UserCoupons.selectAll()
            .where { (UserCoupons.userId eq userId) and (UserCoupons.templateId eq templateId) }
            .count() > 0
        if (alreadyClaimed) {
            return@dbQuery PromoClaimResult.Error("您已领取过该推广优惠券")
        }

        val first = when (val r1 = claimCoupon(
            userId,
            templateId,
            eventKey = "promo:template:$templateId:user:$userId:gift1"
        )) {
            is CouponClaimResult.Error -> return@dbQuery PromoClaimResult.Error(r1.message)
            is CouponClaimResult.Success -> r1
        }
        val second = when (val r2 = claimCoupon(
            userId,
            templateId,
            eventKey = "promo:template:$templateId:user:$userId:gift2"
        )) {
            is CouponClaimResult.Error -> return@dbQuery PromoClaimResult.Error(r2.message)
            is CouponClaimResult.Success -> r2
        }

        PromoClaimResult.Success(
            coupons = listOf(
                PromoClaimedCoupon(
                    couponCode = first.couponCode,
                    couponName = first.couponName,
                    faceValue = first.faceValue,
                    validTo = first.validTo
                ),
                PromoClaimedCoupon(
                    couponCode = second.couponCode,
                    couponName = second.couponName,
                    faceValue = second.faceValue,
                    validTo = second.validTo
                )
            )
        )
    }

    /**
     * Get coupon detail by ID for QR code generation.
     */
    suspend fun getCouponDetail(userId: Long, couponId: Long): CouponDetailDto? = dbQuery {
        val coupon = UserCoupons.selectAll()
            .where {
                (UserCoupons.id eq couponId) and
                    (UserCoupons.userId eq userId)
            }
            .toList()
            .singleOrNull() ?: return@dbQuery null

        val template = if (coupon[UserCoupons.validToSnapshot] == null) {
            CouponTemplates.selectAll()
                .where { CouponTemplates.id eq coupon[UserCoupons.templateId] }
                .toList()
                .singleOrNull()
        } else {
            null
        }
        val formatter = CouponIssuanceService.COUPON_DATE_TIME_FORMATTER
        val couponName = coupon[UserCoupons.nameSnapshot] ?: template?.get(CouponTemplates.name) ?: return@dbQuery null
        val couponType = coupon[UserCoupons.couponTypeSnapshot] ?: template?.get(CouponTemplates.couponType) ?: return@dbQuery null
        val faceValue = coupon[UserCoupons.faceValueSnapshot] ?: template?.get(CouponTemplates.faceValue) ?: return@dbQuery null
        val minConsumption = coupon[UserCoupons.minConsumptionSnapshot] ?: template?.get(CouponTemplates.minConsumption) ?: return@dbQuery null
        val validFrom = coupon[UserCoupons.validFromSnapshot] ?: template?.get(CouponTemplates.validFrom) ?: return@dbQuery null
        val validTo = coupon[UserCoupons.validToSnapshot] ?: template?.get(CouponTemplates.validTo) ?: return@dbQuery null
        val effectiveStatus = effectiveStatus(coupon[UserCoupons.status], validTo, LocalDateTime.now())

        CouponDetailDto(
            id = coupon[UserCoupons.id],
            couponCode = coupon[UserCoupons.couponCode],
            templateName = couponName,
            couponType = couponType,
            faceValue = faceValue.toDouble(),
            minConsumption = minConsumption.toDouble(),
            validFrom = validFrom.format(formatter),
            validTo = validTo.format(formatter),
            status = effectiveStatus,
            qrData = "${coupon[UserCoupons.couponCode]}|${userId}|${coupon[UserCoupons.id]}"
        )
    }

    private fun effectiveStatus(status: String, validTo: LocalDateTime, now: LocalDateTime): String =
        if (status == "unused" && now.isAfter(validTo)) "expired" else status
}

// DTOs

@Serializable
data class UserCouponDto(
    val id: Long,
    val couponCode: String,
    val templateName: String,
    val couponType: String,
    val faceValue: Double,
    val minConsumption: Double,
    val validFrom: String,
    val validTo: String,
    val status: String,
    val usedAt: String?
)

sealed class CouponRedeemResult {
    @Serializable
    data class Success(val couponName: String, val faceValue: Double) : CouponRedeemResult()
    @Serializable
    data class Error(val message: String) : CouponRedeemResult()
}

sealed class CouponClaimResult {
    @Serializable
    data class Success(
        val couponCode: String,
        val couponName: String,
        val faceValue: Double,
        val validTo: String
    ) : CouponClaimResult()
    @Serializable
    data class Error(val message: String) : CouponClaimResult()
}

/** 推广领券结果（一次领 2 张）。 */
sealed class PromoClaimResult {
    @Serializable
    data class Success(val coupons: List<PromoClaimedCoupon>) : PromoClaimResult()
    @Serializable
    data class Error(val message: String) : PromoClaimResult()
}

@Serializable
data class PromoClaimedCoupon(
    val couponCode: String,
    val couponName: String,
    val faceValue: Double,
    val validTo: String
)

@Serializable
data class CouponDetailDto(
    val id: Long,
    val couponCode: String,
    val templateName: String,
    val couponType: String,
    val faceValue: Double,
    val minConsumption: Double,
    val validFrom: String,
    val validTo: String,
    val status: String,
    val qrData: String
)
