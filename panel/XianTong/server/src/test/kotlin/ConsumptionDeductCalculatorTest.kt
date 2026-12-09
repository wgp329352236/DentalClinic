package com.dentalclinic.admin.service

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsumptionDeductCalculatorTest {

    @Test
    fun `100积分抵1元且积分最多抵扣应付金额的一成`() {
        val result = ConsumptionDeductCalculator.calculatePointsDeduction(
            payable = BigDecimal("100.00"),
            requestedPoints = 1500,
            availablePoints = 2000,
            pointsPerYuan = 100,
            maxRatioPercent = 10
        )

        assertEquals(1000, result.pointsUsed)
        assertEquals(BigDecimal("10.00"), result.deductAmount)
    }

    @Test
    fun `积分请求少于上限时只扣请求积分`() {
        val result = ConsumptionDeductCalculator.calculatePointsDeduction(
            payable = BigDecimal("100.00"),
            requestedPoints = 300,
            availablePoints = 500,
            pointsPerYuan = 100,
            maxRatioPercent = 10
        )

        assertEquals(300, result.pointsUsed)
        assertEquals(BigDecimal("3.00"), result.deductAmount)
    }

    @Test
    fun `积分上限向下取整且金额保留两位小数`() {
        val result = ConsumptionDeductCalculator.calculatePointsDeduction(
            payable = BigDecimal("99.99"),
            requestedPoints = 1000,
            availablePoints = 1000,
            pointsPerYuan = 100,
            maxRatioPercent = 10
        )

        assertEquals(999, result.pointsUsed)
        assertEquals(BigDecimal("9.99"), result.deductAmount)
    }

    @Test
    fun `赠送余额按上限优先抵扣本金补足并拆分微信尾款`() {
        val split = ConsumptionDeductCalculator.splitWalletPayment(
            payable = BigDecimal("100.00"),
            principalBalance = BigDecimal("50.00"),
            bonusBalance = BigDecimal("20.00"),
            giftDeductCap = BigDecimal("10.00")
        )

        assertEquals(BigDecimal("50.00"), split.principalUsed)
        assertEquals(BigDecimal("10.00"), split.bonusUsed)
        assertEquals(BigDecimal("40.00"), split.wechatPaid)
        assertEquals(BigDecimal("60.00"), split.balanceUsed)
    }

    @Test
    fun `赠送余额上限按应付基数计算并向下取整到分`() {
        val cap = ConsumptionDeductCalculator.calculateGiftDeductCap(
            payable = BigDecimal("99.99"),
            maxRatioPercent = 10
        )

        assertEquals(BigDecimal("9.99"), cap)
    }

    @Test
    fun `赠送余额关闭时本金直接支付`() {
        val split = ConsumptionDeductCalculator.splitWalletPayment(
            payable = BigDecimal("100.00"),
            principalBalance = BigDecimal("100.00"),
            bonusBalance = BigDecimal("100.00"),
            giftDeductCap = BigDecimal.ZERO
        )

        assertEquals(BigDecimal("100.00"), split.principalUsed)
        assertEquals(BigDecimal.ZERO.setScale(2), split.bonusUsed)
        assertEquals(BigDecimal.ZERO.setScale(2), split.wechatPaid)
    }

    @Test
    fun `消费积分基数只包含本金和微信支付并排除赠送余额`() {
        val pointsBase = ConsumptionDeductCalculator.calculateConsumptionPointsBase(
            principalUsed = BigDecimal("50.00"),
            wechatPaid = BigDecimal("40.00")
        )

        assertEquals(BigDecimal("90.00"), pointsBase)
    }
}
