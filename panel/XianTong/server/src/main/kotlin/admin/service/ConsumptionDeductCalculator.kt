package com.dentalclinic.admin.service

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 消费抵扣纯计算器。
 *
 * 与数据库、配置读取解耦，便于单元测试覆盖金额边界。所有比例均以百分数传入，
 * 例如 10 表示 10%。涉及金额的扣减上限统一向下取整到分，避免超过配置比例。
 */
internal object ConsumptionDeductCalculator {

    /** 赠送余额最多可抵扣的金额：应付基数 × 赠送余额最高抵扣比例。 */
    fun calculateGiftDeductCap(payable: BigDecimal, maxRatioPercent: Int): BigDecimal {
        if (payable <= BigDecimal.ZERO || maxRatioPercent <= 0) return BigDecimal.ZERO
        return payable
            .multiply(BigDecimal(maxRatioPercent.coerceIn(0, 100)))
            .divide(BigDecimal(100), 2, RoundingMode.DOWN)
            .moneyDown()
    }

    /**
     * 消费积分计算基数：真实资金支付部分 = 充值本金 + 微信支付。
     *
     * 赠送余额属于营销让利，不产生消费积分；积分抵扣已经减少实际支付金额，
     * 因此也不计入该基数。
     */
    fun calculateConsumptionPointsBase(
        principalUsed: BigDecimal,
        wechatPaid: BigDecimal
    ): BigDecimal = principalUsed
        .coerceAtLeast(BigDecimal.ZERO)
        .add(wechatPaid.coerceAtLeast(BigDecimal.ZERO))
        .moneyDown()

    /**
     * 拆分钱包支付。
     *
     * 赠送余额先抵扣且不超过 [giftDeductCap]，剩余金额再由本金余额补足；
     * 两部分都不足时，差额记为微信支付。
     */
    fun splitWalletPayment(
        payable: BigDecimal,
        principalBalance: BigDecimal,
        bonusBalance: BigDecimal,
        giftDeductCap: BigDecimal
    ): WalletPaymentSplit {
        if (payable <= BigDecimal.ZERO) {
            return WalletPaymentSplit(
                principalUsed = BigDecimal.ZERO,
                bonusUsed = BigDecimal.ZERO,
                wechatPaid = BigDecimal.ZERO
            )
        }

        val bonusUsed = minOf(
            bonusBalance.coerceAtLeast(BigDecimal.ZERO),
            giftDeductCap.coerceAtLeast(BigDecimal.ZERO),
            payable
        ).moneyDown()
        val remainingAfterBonus = payable.subtract(bonusUsed).coerceAtLeast(BigDecimal.ZERO)
        val principalUsed = minOf(
            principalBalance.coerceAtLeast(BigDecimal.ZERO),
            remainingAfterBonus
        ).moneyDown()
        val wechatPaid = remainingAfterBonus.subtract(principalUsed).moneyDown()

        return WalletPaymentSplit(
            principalUsed = principalUsed,
            bonusUsed = bonusUsed,
            wechatPaid = wechatPaid
        )
    }
}

internal data class WalletPaymentSplit(
    val principalUsed: BigDecimal,
    val bonusUsed: BigDecimal,
    val wechatPaid: BigDecimal
) {
    val balanceUsed: BigDecimal get() = principalUsed.add(bonusUsed)
}

private fun BigDecimal.moneyDown(): BigDecimal = setScale(2, RoundingMode.DOWN)
