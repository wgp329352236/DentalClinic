package com.dentalclinic.common

import com.dentalclinic.admin.entity.CouponIssueRules
import com.dentalclinic.admin.entity.MemberLevels
import com.dentalclinic.admin.entity.UserCoupons
import com.dentalclinic.admin.entity.UserMemberLevels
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
        const val REGISTRATION_NEW_USER = "registration_new_user"
        const val MEMBER_LEVEL_UPGRADE = "member_level_upgrade"
        const val BIRTHDAY_ANNUAL = "birthday_annual"
        const val INACTIVE_WINBACK = "inactive_winback"
        const val REFEREE_FIRST_CONSUMPTION = "referral_referee_first_consumption"
        const val REFERRER_FIRST_CONSUMPTION = "referral_referrer_first_consumption"
    }

    object Beneficiary {
        const val EVENT_USER = "event_user"
        const val REFERRER = "referrer"
    }

    object Trigger {
        const val EVENT = "event"
        const val SCHEDULE = "schedule"
    }

    object Repeat {
        const val EVENT = "event"
        const val ANNUAL = "annual"
        const val ROLLING = "rolling"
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
     * @param periodKey 周期键：年度规则传年份；rolling 规则传本次业务周期（如会员等级、最近到店日期）
     * @param triggerType 调用来源：业务事件或定时扫描，必须与规则配置一致
     */
    suspend fun issue(
        scene: String,
        eventUser: Long,
        beneficiary: Long,
        eventKey: String,
        periodKey: String? = null,
        triggerType: String = Trigger.EVENT,
        now: LocalDateTime = LocalDateTime.now()
    ): Result {
        val rule = CouponIssueRules.selectAll()
            .where {
                (CouponIssueRules.scene eq scene) and
                        (CouponIssueRules.enabled eq 1) and
                        (CouponIssueRules.triggerType eq triggerType)
            }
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

        val minMemberLevelCode = rule[CouponIssueRules.minMemberLevelCode]
        if (minMemberLevelCode != null) {
            val userLevelCode = currentMemberLevelCode(beneficiary)
            if (userLevelCode < minMemberLevelCode) {
                return Result.Skipped("用户会员等级未达到规则要求（当前 Lv$userLevelCode，要求 Lv$minMemberLevelCode）")
            }
        }

        val issuePeriod = when (rule[CouponIssueRules.repeatType]) {
            Repeat.ANNUAL -> periodKey ?: now.year.toString()
            Repeat.ROLLING -> periodKey ?: eventKey
            else -> null
        }

        val quantity = rule[CouponIssueRules.quantity].coerceAtLeast(1)
        val perUserLimit = rule[CouponIssueRules.perUserLimit]
        val alreadyIssued = if (perUserLimit > 0) {
            val query = UserCoupons.selectAll().where {
                (UserCoupons.userId eq beneficiary) and
                        (UserCoupons.issueRuleId eq rule[CouponIssueRules.id]) and
                        (UserCoupons.issueRuleVersionSnapshot eq rule[CouponIssueRules.version]) and
                        if (issuePeriod != null) {
                            (UserCoupons.issuePeriod eq issuePeriod)
                        } else {
                            org.jetbrains.exposed.v1.core.Op.TRUE
                        }
            }
            query.count()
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

        val periodSuffix = issuePeriod?.let { ":period:$it" }.orEmpty()
        val eventPrefix =
            "rule:${rule[CouponIssueRules.id]}:v${rule[CouponIssueRules.version]}:user:$eventUser:event:$eventKey$periodSuffix"
        val couponValidDays = rule[CouponIssueRules.couponValidDays]?.takeIf { it > 0 }
        return when (val result = CouponIssuanceService.issueToUser(
            templateId = templateId,
            userId = beneficiary,
            quantity = issueQuantity,
            issueScene = scene,
            issuePeriod = issuePeriod,
            issueRule = rule,
            eventKey = eventPrefix,
            validFromOverride = couponValidDays?.let { now },
            validToOverride = couponValidDays?.let { now.plusDays(it.toLong()) },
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

    /** 读取收券人当前会员等级；无等级的注册用户按 Lv1 处理。 */
    private suspend fun currentMemberLevelCode(userId: Long): Int {
        val levelId = UserMemberLevels.selectAll()
            .where { UserMemberLevels.userId eq userId }
            .toList()
            .firstOrNull()
            ?.get(UserMemberLevels.levelId) ?: return 1
        return MemberLevels.selectAll()
            .where { MemberLevels.id eq levelId }
            .toList()
            .firstOrNull()
            ?.get(MemberLevels.levelCode) ?: 1
    }
}
