package com.dentalclinic.common.config

import com.dentalclinic.admin.entity.AdminSystemConfigs
import kotlinx.coroutines.flow.singleOrNull
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.slf4j.LoggerFactory

/**
 * 赠送余额消费抵扣规则。
 *
 * 赠送余额与充值本金在钱包、充值记录和资金流水中始终分开记账。消费时赠送余额
 * 最多抵扣本次应付基数的 [KEY_MAX_RATIO_PERCENT]%，超出部分只能由本金余额或
 * 微信支付补足。比例由管理端「系统设置 → 系统配置」维护，热加载生效。
 */
object GiftDeductConfig {

    private val logger = LoggerFactory.getLogger("GiftDeductConfig")

    /** 赠送余额单笔最高抵扣比例（%），默认 10%。 */
    const val KEY_MAX_RATIO_PERCENT = "wallet.gift_deduct_max_ratio_percent"

    private const val DEFAULT_MAX_RATIO_PERCENT = 10

    /** 单笔赠送余额最高抵扣比例；限制在 0..100，配置缺失或异常时回落 10%。 */
    suspend fun maxRatioPercent(): Int = try {
        suspendTransaction(DBConfig.database) {
            AdminSystemConfigs.selectAll()
                .where { AdminSystemConfigs.configKey eq KEY_MAX_RATIO_PERCENT }
                .singleOrNull()
                ?.get(AdminSystemConfigs.configValue)
                ?.toIntOrNull()
                ?: DEFAULT_MAX_RATIO_PERCENT
        }.coerceIn(0, 100)
    } catch (e: Exception) {
        logger.warn(
            "[GiftDeductConfig] 读取配置 {} 失败，回落默认值 {}: {}",
            KEY_MAX_RATIO_PERCENT,
            DEFAULT_MAX_RATIO_PERCENT,
            e.message
        )
        DEFAULT_MAX_RATIO_PERCENT
    }
}
