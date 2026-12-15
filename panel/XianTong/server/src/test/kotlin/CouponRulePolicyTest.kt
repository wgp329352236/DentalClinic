package com.dentalclinic.common

import com.dentalclinic.common.scheduler.CouponAutomationPolicy
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CouponRulePolicyTest {

    @Test
    fun `预约只允许服务券消费只允许现金券`() {
        assertNull(CouponRulePolicy.validateChannelType(CouponUseChannel.APPOINTMENT, "service"))
        assertEquals(
            "预约仅支持服务券，现金券请在消费结算时使用",
            CouponRulePolicy.validateChannelType(CouponUseChannel.APPOINTMENT, "cash")
        )
        assertNull(CouponRulePolicy.validateChannelType(CouponUseChannel.CONSUMPTION, "cash"))
        assertEquals(
            "服务券请在预约或扫码服务核销时使用，不参与金额抵扣",
            CouponRulePolicy.validateChannelType(CouponUseChannel.CONSUMPTION, "service")
        )
    }

    @Test
    fun `扫码支持现金券和服务券但不支持折扣券`() {
        assertNull(CouponRulePolicy.validateChannelType(CouponUseChannel.SCAN, "cash"))
        assertNull(CouponRulePolicy.validateChannelType(CouponUseChannel.SCAN, "service"))
        assertEquals(
            "扫码核销暂不支持折扣券",
            CouponRulePolicy.validateChannelType(CouponUseChannel.SCAN, "discount")
        )
    }

    @Test
    fun `有门槛券缺少金额或未达门槛时拒绝`() {
        assertEquals(
            "订单金额不能小于 0",
            CouponRulePolicy.validateThreshold("满减券", BigDecimal.ZERO, BigDecimal("-1.00"))
        )
        assertEquals(
            "优惠券需达到使用门槛，请填写本次订单金额",
            CouponRulePolicy.validateThreshold("满减券", BigDecimal("100.00"), null)
        )
        assertEquals(
            "消费金额未达「满减券」的使用门槛 100.00 元",
            CouponRulePolicy.validateThreshold("满减券", BigDecimal("100.00"), BigDecimal("99.99"))
        )
        assertNull(CouponRulePolicy.validateThreshold("满减券", BigDecimal("100.00"), BigDecimal("100.00")))
    }

    @Test
    fun `现金券抵扣取面额和订单金额较小值`() {
        assertEquals(
            BigDecimal("50.00"),
            CouponRulePolicy.calculateDeduct("cash", BigDecimal("50.00"), BigDecimal("80.00"))
        )
        assertEquals(
            BigDecimal("30.00"),
            CouponRulePolicy.calculateDeduct("cash", BigDecimal("50.00"), BigDecimal("30.00"))
        )
        assertEquals(
            BigDecimal.ZERO,
            CouponRulePolicy.calculateDeduct("service", BigDecimal("50.00"), null)
        )
    }

    @Test
    fun `生日券按月和日匹配支持提前目标日期`() {
        assertEquals(
            true,
            CouponAutomationPolicy.isBirthdayTarget(
                LocalDate.of(1990, 12, 15),
                LocalDate.of(2026, 12, 15)
            )
        )
        assertEquals(
            false,
            CouponAutomationPolicy.isBirthdayTarget(
                LocalDate.of(1990, 12, 15),
                LocalDate.of(2026, 12, 14)
            )
        )
    }

    @Test
    fun `沉睡召回按最近到店时间判断是否满足周期`() {
        val now = LocalDateTime.of(2026, 12, 15, 10, 0)
        assertEquals(
            true,
            CouponAutomationPolicy.isInactive(
                now.minusDays(90),
                now,
                90
            )
        )
        assertEquals(
            false,
            CouponAutomationPolicy.isInactive(
                now.minusDays(89),
                now,
                90
            )
        )
    }
}
