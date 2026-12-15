package com.dentalclinic.common

import com.dentalclinic.admin.entity.CouponIssueRules
import com.dentalclinic.admin.entity.UserCoupons
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.selectAll
import java.time.LocalDateTime

/**
 * 按场景执行自动发券规则。
 *
 * 新人券、推荐奖励券等业务只传场景和业务事件键，不再硬编码券名称。
 * 规则停用、未配置、活动时间不匹配、达到每人上限或库存不足时返回 Skipped，
 * 由调用方决定是否阻断主业务；当前推荐奖励链路采用“发券失败不阻断消费结算”。
 */
object CouponIssueRuleService {

    object Scene {
        const val REFEREE_FIRST_CONSUMPTION = "referral_referee_first_consumption"
        const val REFERRER_FIRST_CONSUMPTION = "referral_referrer_first_consumption"
    }

    object Beneficiary {
        const val EVENT_USER = "event_user"
        const val REFERRER = "referrer"
    }

    sealed class Result {
        data class Success(
            val ruleId: Long,
            val ruleVersion: Int,
            val coupons: List<CouponIssuanceService.IssuedCoupon>,
            val alreadyIssued: Boolean
        ) : Result()

        data class Skipped(val reason: String) : Result()
    }

    /**
     * @param eventUser 触发事件所属用户（通常为被推荐人）
     * @param beneficiary 本次实际收券用户
     * @param eventKey 稳定的业务事件键，例如 first-consumption:<消费记录ID>
     */
    suspend fun issue(
        scene: String,
        eventUser: Long,
        beneficiary: Long,
        eventKey: String,
        now: LocalDateTime = LocalDateTime.now()
    ): Result {
        val rule = CouponIssueRules.selectAll()
            .where { (CouponIssueRules.scene eq scene) and (CouponIssueRules.enabled eq 1) }
            .orderBy(CouponIssueRules.id, SortOrder.ASC)
            .forUpdate()
            .toList()
            .firstOrNull()
            ?: return Result.Skipped("场景 $scene 未配置启用的发券规则")

        val validFrom = rule[CouponIssueRules.validFrom]
        val validTo = rule[CouponIssueRules.validTo]
        if (validFrom != null && now.isBefore(validFrom)) {
            return Result.Skipped("发券规则尚未生效")
        }
        if (validTo != null && now.isAfter(validTo)) {
            return Result.Skipped("发券规则已过期")
        }

        val templateId = rule[CouponIssueRules.templateId]
        if (templateId <= 0) return Result.Skipped("发券规则未配置有效模板")

        val quantity = rule[CouponIssueRules.quantity].coerceAtLeast(1)
        val perUserLimit = rule[CouponIssueRules.perUserLimit]
        val alreadyIssued = if (perUserLimit > 0) {
            UserCoupons.selectAll()
                .where {
                    (UserCoupons.userId eq beneficiary) and
                        (UserCoupons.issueRuleId eq rule[CouponIssueRules.id]) and
                        (UserCoupons.issueRuleVersionSnapshot eq rule[CouponIssueRules.version])
                }
                .count()
        } else {
            0L
        }
        if (perUserLimit > 0 && alreadyIssued >= perUserLimit) {
            return Result.Skipped("用户已达当前规则版本的发券上限")
        }

        val issueQuantity = if (perUserLimit > 0) {
            minOf(quantity, (perUserLimit - alreadyIssued).toInt())
        } else {
            quantity
        }
        if (issueQuantity <= 0) return Result.Skipped("用户已达当前规则版本的发券上限")

        val eventPrefix = "rule:${rule[CouponIssueRules.id]}:v${rule[CouponIssueRules.version]}:user:$eventUser:event:$eventKey"
        return when (val result = CouponIssuanceService.issueToUser(
            templateId = templateId,
            userId = beneficiary,
            quantity = issueQuantity,
            issueScene = scene,
            issueRule = rule,
            eventKey = eventPrefix,
            requireStarted = true,
            now = now
        )) {
            is CouponIssuanceService.Result.Error -> Result.Skipped(result.message)
            is CouponIssuanceService.Result.Success -> Result.Success(
                ruleId = rule[CouponIssueRules.id],
                ruleVersion = rule[CouponIssueRules.version],
                coupons = result.coupons,
                alreadyIssued = result.alreadyIssued
            )
        }
    }
}
