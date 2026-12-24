package com.dentalclinic.common.scheduler

import com.dentalclinic.admin.entity.CouponIssueRules
import com.dentalclinic.admin.entity.CustomerClinicRelations
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.CouponIssueRuleService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.format.DateTimeFormatter

/** 自动券触发策略的纯函数部分，便于单元测试。 */
object CouponAutomationPolicy {
    fun isBirthdayTarget(birthDate: LocalDate, targetDate: LocalDate): Boolean =
        MonthDay.from(birthDate) == MonthDay.from(targetDate)

    fun isInactive(lastVisitAt: LocalDateTime, now: LocalDateTime, inactivityDays: Int): Boolean =
        !lastVisitAt.isAfter(now.minusDays(inactivityDays.coerceAtLeast(1).toLong()))
}

/**
 * 生日券与沉睡召回券的定时触发器。
 *
 * 业务规则、模板、库存、限领和版本快照全部交由 [CouponIssueRuleService] 处理，
 * 本调度器只负责识别目标用户并提供稳定的周期键。
 */
object BirthdayCouponService : BaseService() {
    private val logger = LoggerFactory.getLogger("BirthdayCoupon")
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun start() {
        val scheduler = newDaemonScheduledExecutor("birthday-coupon-thread")
        scheduler.scheduleDaily("BirthdayCoupon", hour = 9, minutePast = 0) { dispatch() }
        logger.info("[BirthdayCoupon]: 生日券任务已调度（每日 09:00）")
    }

    private suspend fun dispatch() {
        val rule = dbQuery {
            CouponIssueRules.selectAll()
                .where {
                    (CouponIssueRules.scene eq CouponIssueRuleService.Scene.BIRTHDAY_ANNUAL) and
                            (CouponIssueRules.enabled eq 1) and
                            (CouponIssueRules.triggerType eq CouponIssueRuleService.Trigger.SCHEDULE)
                }
                .toList()
                .firstOrNull()
        } ?: return

        val targetDate = LocalDate.now().plusDays(rule[CouponIssueRules.advanceDays].coerceAtLeast(0).toLong())
        val candidates = dbQuery {
            Users.selectAll()
                .where { (Users.status eq 1) and Users.birthDate.isNotNull() }
                .toList()
                .filter { CouponAutomationPolicy.isBirthdayTarget(it[Users.birthDate]!!, targetDate) }
                .map { it[Users.id] }
        }
        if (candidates.isEmpty()) return

        var issued = 0
        for (userId in candidates) {
            try {
                val result = dbQuery {
                    CouponIssueRuleService.issue(
                        scene = CouponIssueRuleService.Scene.BIRTHDAY_ANNUAL,
                        eventUser = userId,
                        beneficiary = userId,
                        eventKey = "birthday:${targetDate.year}",
                        periodKey = targetDate.year.toString(),
                        triggerType = CouponIssueRuleService.Trigger.SCHEDULE
                    )
                }
                if (result is CouponIssueRuleService.Result.Success && !result.alreadyIssued) {
                    issued++
                    val coupon = result.coupons.firstOrNull()
                    ScheduledNotifier.notify(
                        userId = userId,
                        templateKey = "birthday_coupon",
                        title = "生日券已到账",
                        content = buildString {
                            append("您的生日专属优惠券已发放")
                            if (coupon != null) {
                                append("：${coupon.templateName}（面值 ¥${coupon.faceValue}，有效期至 ${coupon.validTo}）")
                            }
                            append("，可在「我的优惠券」中查看。")
                        },
                        page = "/pages/coupon/coupon",
                        msgType = "activity"
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    currentCoroutineContext().ensureActive()
                }
                logger.warn("[BirthdayCoupon]: 用户 {} 生日券发放失败: {}", userId, e.message)
            }
        }
        logger.info(
            "[BirthdayCoupon]: 目标生日 {}，匹配 {} 人，实际发放 {} 人",
            targetDate.format(formatter), candidates.size, issued
        )
    }
}

object CustomerWinbackCouponService : BaseService() {
    private val logger = LoggerFactory.getLogger("CustomerWinbackCoupon")

    fun start() {
        val scheduler = newDaemonScheduledExecutor("customer-winback-coupon-thread")
        scheduler.scheduleDaily("CustomerWinbackCoupon", hour = 10, minutePast = 0) { dispatch() }
        logger.info("[CustomerWinbackCoupon]: 沉睡召回券任务已调度（每日 10:00）")
    }

    private suspend fun dispatch() {
        val rule = dbQuery {
            CouponIssueRules.selectAll()
                .where {
                    (CouponIssueRules.scene eq CouponIssueRuleService.Scene.INACTIVE_WINBACK) and
                            (CouponIssueRules.enabled eq 1) and
                            (CouponIssueRules.triggerType eq CouponIssueRuleService.Trigger.SCHEDULE)
                }
                .toList()
                .firstOrNull()
        } ?: return

        val inactivityDays = rule[CouponIssueRules.inactivityDays] ?: return
        val now = LocalDateTime.now()
        val lastVisits = dbQuery {
            CustomerClinicRelations.selectAll()
                .toList()
                .groupBy { it[CustomerClinicRelations.userId] }
                .mapValues { (_, rows) -> rows.maxOf { it[CustomerClinicRelations.lastVisitAt] } }
        }
        val candidateVisits = lastVisits.filterValues { lastVisit ->
            CouponAutomationPolicy.isInactive(lastVisit, now, inactivityDays)
        }
        if (candidateVisits.isEmpty()) return

        val activeUserIds = dbQuery {
            Users.selectAll()
                .where { (Users.id inList candidateVisits.keys) and (Users.status eq 1) }
                .toList()
                .map { it[Users.id] }
        }
        var issued = 0
        for (userId in activeUserIds) {
            val lastVisit = candidateVisits[userId] ?: continue
            val periodKey = lastVisit.toLocalDate().toString()
            try {
                val result = dbQuery {
                    CouponIssueRuleService.issue(
                        scene = CouponIssueRuleService.Scene.INACTIVE_WINBACK,
                        eventUser = userId,
                        beneficiary = userId,
                        eventKey = "winback:$periodKey",
                        periodKey = periodKey,
                        triggerType = CouponIssueRuleService.Trigger.SCHEDULE
                    )
                }
                if (result is CouponIssueRuleService.Result.Success && !result.alreadyIssued) {
                    issued++
                    val coupon = result.coupons.firstOrNull()
                    ScheduledNotifier.notify(
                        userId = userId,
                        templateKey = "winback_coupon",
                        title = "好久不见，专属优惠券已到账",
                        content = buildString {
                            append("您已有一段时间未到店，专属召回券已发放")
                            if (coupon != null) {
                                append("：${coupon.templateName}（面值 ¥${coupon.faceValue}，有效期至 ${coupon.validTo}）")
                            }
                            append("，期待再次为您服务。")
                        },
                        page = "/pages/coupon/coupon",
                        msgType = "activity"
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    currentCoroutineContext().ensureActive()
                }
                logger.warn("[CustomerWinbackCoupon]: 用户 {} 召回券发放失败: {}", userId, e.message)
            }
        }
        logger.info(
            "[CustomerWinbackCoupon]: 未到店满 {} 天匹配 {} 人，实际发放 {} 人",
            inactivityDays, activeUserIds.size, issued
        )
    }
}
