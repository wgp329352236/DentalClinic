package com.dentalclinic.admin.service

import com.dentalclinic.admin.entity.Appointments
import com.dentalclinic.admin.entity.Clinics
import com.dentalclinic.admin.entity.ConsumptionRecords
import com.dentalclinic.admin.entity.CouponTemplates
import com.dentalclinic.admin.entity.MemberLevels
import com.dentalclinic.admin.entity.PointsRecords
import com.dentalclinic.admin.entity.PointsRules
import com.dentalclinic.admin.entity.ReferralRelations
import com.dentalclinic.admin.entity.ReferralRewards
import com.dentalclinic.admin.entity.UserCoupons
import com.dentalclinic.admin.entity.UserMemberLevels
import com.dentalclinic.admin.entity.UserPointsSummary
import com.dentalclinic.admin.entity.UserWallets
import com.dentalclinic.admin.entity.WalletTransactions
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.admin.util.ConflictException
import com.dentalclinic.admin.util.NotFoundException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.security.PhoneCipherService
import com.dentalclinic.common.ReferralRewardOutcome
import com.dentalclinic.common.ReferralRewardService
import com.dentalclinic.common.scheduler.ScheduledNotifier
import com.dentalclinic.common.config.GiftDeductConfig
import com.dentalclinic.common.config.PointsDeductConfig
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.r2dbc.andWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 消费录入与结算服务（管理端）。
 *
 * 打通需求中的消费主链路：会员折扣 → 优惠券抵扣 → 余额扣减 → 消费积分 →
 * 累计消费与等级升级 → 推荐奖励 → 站内消息。整条链路在单一事务内完成，
 * 任一步失败整体回滚，不会出现「扣了余额却没写消费记录」的中间态。
 *
 * 金额口径见 [ConsumptionRecords] 的表注释。
 */
class ConsumptionAdminService(
    private val pointsService: AdminPointsService,
    private val referralRewardService: ReferralRewardService
) : BaseService() {

    private val logger = LoggerFactory.getLogger("ConsumptionAdminService")

    /**
     * 录入一笔消费并完成结算。
     *
     * @param operator 操作员账号，写入消费记录用于审计
     */
    suspend fun createConsumption(
        request: CreateConsumptionRequest,
        operator: String,
        scope: com.dentalclinic.admin.auth.ClinicScope = com.dentalclinic.admin.auth.ClinicScope.ALL
    ): ConsumptionSettlementDto = dbQuery {
        val now = LocalDateTime.now()

        if (request.originalAmount <= 0) {
            throw ValidationException("消费金额必须大于0")
        }

        if (!scope.allowsClinic(request.clinicId)) {
            throw com.dentalclinic.admin.util.ForbiddenException("无权在该门店录入消费")
        }

        val user = requireUserInScope(request.userId, scope)
        if (user[Users.status] == 0) {
            throw ValidationException("客户已被禁用，无法录入消费")
        }

        val clinic = Clinics.selectAll()
            .where { Clinics.id eq request.clinicId }
            .toList()
            .firstOrNull()
            ?: throw NotFoundException("门店不存在")
        if (clinic[Clinics.status] == 0) {
            throw ValidationException("门店「${clinic[Clinics.name]}」已停业，无法录入消费")
        }

        val appointment = request.appointmentId?.let { appointmentId ->
            requireAppointmentInScope(appointmentId, scope)
        }
        if (appointment != null && appointment[Appointments.userId] != request.userId) {
            throw ValidationException("关联的预约记录不属于该客户")
        }
        if (appointment != null && appointment[Appointments.clinicId] != request.clinicId) {
            throw ValidationException("关联的预约记录不属于当前消费门店")
        }

        // 1. 会员等级折扣（需求 3.3.2）
        val levelSnapshot = loadMemberLevel(request.userId)
        val originalAmount = request.originalAmount.toBigDecimal().money()
        val discountAmount = originalAmount.subtract(originalAmount.multiply(levelSnapshot.discountRate).money()).money()
        val discountedAmount = originalAmount.subtract(discountAmount)

        // 2. 优惠券抵扣（先校验并占用，避免同一张券在待支付期间被重复使用）
        val coupon = request.userCouponId?.let {
            resolveCoupon(it, request.userId, discountedAmount, appointment)
        }
        val couponDeduct = coupon?.deduct ?: BigDecimal.ZERO
        val payableBeforePoints = discountedAmount.subtract(couponDeduct).money()

        // 2.5 积分抵扣诊疗费（需求 3.4.2：100 积分抵 1 元，单笔最高抵扣应付金额的一定比例）
        val pointsDeduction = resolvePointsDeduction(request.userId, request.usePoints, payableBeforePoints)
        val pointsUsed = pointsDeduction.pointsUsed
        val pointsDeduct = pointsDeduction.deductAmount
        val payAmount = payableBeforePoints.subtract(pointsDeduct).money()

        // 2.6 赠送余额抵扣上限：以会员折扣、优惠券抵扣后的应付基数为准，
        //     积分抵扣后再从钱包里优先使用赠送余额，超出上限的部分由本金或微信补足。
        val giftMaxRatioPercent = GiftDeductConfig.maxRatioPercent()
        val giftDeductCap = ConsumptionDeductCalculator.calculateGiftDeductCap(
            payable = payableBeforePoints,
            maxRatioPercent = giftMaxRatioPercent
        )

        // 3. 余额扣减（需求 3.3.1：优先使用余额，不足部分由微信支付补齐）
        val payment = deductBalance(
            userId = request.userId,
            payAmount = payAmount,
            useBalance = request.useBalance,
            giftDeductCap = giftDeductCap
        )
        val paymentStatus = if (payment.wechatPaid > BigDecimal.ZERO) "pending" else "success"

        // 4. 写消费记录。待微信尾款支付的订单先不发放消费积分/升级/推荐奖励，
        //    也不把预约回写为已完成，这些权益统一由支付成功后的 finalize 流程发放。
        val recordId = ConsumptionRecords.insert {
            it[ConsumptionRecords.userId] = request.userId
            it[ConsumptionRecords.clinicId] = request.clinicId
            it[ConsumptionRecords.appointmentId] = request.appointmentId
            it[ConsumptionRecords.amount] = discountedAmount
            it[ConsumptionRecords.originalAmount] = originalAmount
            it[ConsumptionRecords.discountAmount] = discountAmount
            it[ConsumptionRecords.couponDeduct] = couponDeduct
            it[ConsumptionRecords.userCouponId] = coupon?.userCouponId
            it[ConsumptionRecords.balanceUsed] = payment.balanceUsed
            it[ConsumptionRecords.principalUsed] = payment.fromBalance
            it[ConsumptionRecords.bonusUsed] = payment.fromBonus
            it[ConsumptionRecords.wechatPaid] = payment.wechatPaid
            it[ConsumptionRecords.paymentStatus] = paymentStatus
            it[ConsumptionRecords.payAmount] = payAmount
            it[ConsumptionRecords.pointsEarned] = 0
            it[ConsumptionRecords.pointsUsed] = pointsUsed
            it[ConsumptionRecords.pointsDeduct] = pointsDeduct
            it[ConsumptionRecords.status] = "success"
            it[ConsumptionRecords.operatorName] = operator
            it[ConsumptionRecords.description] = request.description
            if (paymentStatus == "success") it[ConsumptionRecords.paidAt] = now
        } get ConsumptionRecords.id

        if (coupon != null) {
            markCouponUsed(coupon, request.appointmentId, now)
        }

        // 资金流水：仅在实际动用了余额时记账（全额微信支付不改变钱包，无流水可言）。
        // 必须等到 recordId 产生后再写，流水才能回指本次消费记录。
        if (payment.balanceUsed > BigDecimal.ZERO) {
            recordWalletTransaction(
                userId = request.userId,
                changeType = "consume",
                amount = payment.fromBalance.negate(),
                balanceBefore = payment.balanceBefore,
                balanceAfter = payment.balanceAfter,
                bonusAmount = payment.fromBonus.negate(),
                bonusBefore = payment.bonusBalanceBefore,
                bonusAfter = payment.bonusBalanceAfter,
                // reason 列限长 200，而消费说明是不限长的 text，写入前必须截断
                reason = request.description?.take(200) ?: "消费扣款",
                operatorName = operator,
                relatedId = recordId
            )
        }

        // 积分抵扣：实际扣减本次消耗的积分（负数走同一套积分逻辑，原子计入积分流水与汇总余额）
        if (pointsUsed > 0) {
            pointsService.addPoints(
                userId = request.userId,
                amount = -pointsUsed,
                sourceType = "points_deduct",
                description = "积分抵扣诊疗费（抵 ${pointsDeduct.money()} 元）",
                sourceId = recordId
            )
        }

        // 5. 无微信尾款的消费在当前事务内直接完成权益结算；有待支付尾款时只返回待支付结果。
        val settlement = if (paymentStatus == "success") {
            finalizeConsumption(recordId, paidAt = now)
        } else {
            val pointsBalanceNow = readPointsBalance(request.userId)
            val currentAccumulated = levelSnapshot.userLevel
                ?.get(UserMemberLevels.accumulatedConsumption)
                ?: BigDecimal.ZERO
            ConsumptionFinalizationOutcome(
                pointsEarned = 0,
                pointsBalanceAfter = pointsBalanceNow,
                accumulatedConsumption = currentAccumulated.toDouble(),
                levelName = levelSnapshot.level?.get(MemberLevels.levelName),
                levelUpgraded = false,
                referralReward = null
            )
        }

        if (paymentStatus == "pending") {
            ScheduledNotifier.notify(
                userId = request.userId,
                templateKey = "consumption_pending",
                title = "消费待支付",
                content = "本次消费已录入，尚需微信支付尾款 ${payment.wechatPaid.money()} 元。支付完成后将自动发放积分并完成本次就诊。",
                subscribeData = mapOf(
                    "thing1" to "诊疗消费",
                    "amount2" to "${payment.wechatPaid.money()}元",
                    "date3" to now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                ),
                page = "/pages/wallet/wallet",
                msgType = "consumption",
                relatedId = recordId
            )
        }

        ConsumptionSettlementDto(
            recordId = recordId,
            originalAmount = originalAmount.toDouble(),
            discountAmount = discountAmount.toDouble(),
            amount = discountedAmount.toDouble(),
            couponName = coupon?.name,
            couponDeduct = couponDeduct.toDouble(),
            pointsUsed = pointsUsed,
            pointsDeduct = pointsDeduct.toDouble(),
            pointsPerYuan = pointsDeduction.pointsPerYuan,
            pointsMaxRatioPercent = pointsDeduction.maxRatioPercent,
            payAmount = payAmount.toDouble(),
            balanceUsed = payment.balanceUsed.toDouble(),
            principalUsed = payment.fromBalance.toDouble(),
            bonusUsed = payment.fromBonus.toDouble(),
            giftDeductCap = giftDeductCap.toDouble(),
            giftMaxRatioPercent = giftMaxRatioPercent,
            wechatPaid = payment.wechatPaid.toDouble(),
            balanceAfter = payment.balanceAfter.toDouble(),
            bonusBalanceAfter = payment.bonusBalanceAfter.toDouble(),
            pointsEarned = settlement.pointsEarned,
            pointsBalanceAfter = settlement.pointsBalanceAfter,
            accumulatedConsumption = settlement.accumulatedConsumption,
            levelName = settlement.levelName,
            levelUpgraded = settlement.levelUpgraded,
            referralReward = settlement.referralReward,
            paymentStatus = paymentStatus,
            paidAt = if (paymentStatus == "success") now.format(DATE_TIME_FORMATTER) else null,
            createdAt = now.format(DATE_TIME_FORMATTER)
        )
    }

    /**
     * 支付成功后完成消费权益结算。
     *
     * 这是幂等入口：仅 pending -> success 的条件更新成功者执行积分、等级、推荐奖励、
     * 预约完成与通知；重复回调/主动查单并发时返回 true 但不会重复发放。
     */
    suspend fun finalizePaidConsumption(
        consumptionId: Long,
        wechatTransactionId: String?
    ): Boolean = dbQuery {
        val record = ConsumptionRecords.selectAll()
            .where { ConsumptionRecords.id eq consumptionId }
            .toList()
            .singleOrNull()
            ?: return@dbQuery false

        if (record[ConsumptionRecords.paymentStatus] == "success") return@dbQuery true
        if (record[ConsumptionRecords.paymentStatus] != "pending") return@dbQuery false

        val now = LocalDateTime.now()
        val flipped = ConsumptionRecords.update({
            (ConsumptionRecords.id eq consumptionId) and
                (ConsumptionRecords.paymentStatus eq "pending")
        }) {
            it[ConsumptionRecords.paymentStatus] = "success"
            it[ConsumptionRecords.paidAt] = now
            if (!wechatTransactionId.isNullOrBlank()) {
                it[ConsumptionRecords.wechatTransactionId] = wechatTransactionId.take(64)
            }
        }
        if (flipped == 0) {
            // 并发的回调/查单已抢先完成结算；不再执行任何权益发放。
            return@dbQuery true
        }

        finalizeConsumption(consumptionId, paidAt = now)
        logger.info("[Consumption] 消费 {} 尾款支付完成，权益结算已提交", consumptionId)
        true
    }

    /**
     * 实际发放消费权益。调用方必须保证同一消费单只会进入一次（状态翻转或首次建单）。
     */
    private suspend fun finalizeConsumption(
        consumptionId: Long,
        paidAt: LocalDateTime
    ): ConsumptionFinalizationOutcome {
        val record = ConsumptionRecords.selectAll()
            .where { ConsumptionRecords.id eq consumptionId }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("消费记录不存在")

        val userId = record[ConsumptionRecords.userId]
        val payAmount = record[ConsumptionRecords.payAmount]
        val discountedAmount = record[ConsumptionRecords.amount]
        val pointsUsed = record[ConsumptionRecords.pointsUsed]
        val pointsDeduct = record[ConsumptionRecords.pointsDeduct]
        val couponDeduct = record[ConsumptionRecords.couponDeduct]
        val balanceUsed = record[ConsumptionRecords.balanceUsed]
        val principalUsed = record[ConsumptionRecords.principalUsed]
        val bonusUsed = record[ConsumptionRecords.bonusUsed]
        val wechatPaid = record[ConsumptionRecords.wechatPaid]

        // 消费积分只按真实资金支付部分计算：充值本金 + 微信支付；
        // 赠送余额是营销让利，不参与消费积分。
        val pointsBase = ConsumptionDeductCalculator.calculateConsumptionPointsBase(
            principalUsed = principalUsed,
            wechatPaid = wechatPaid
        )
        val pointsAward = calculateConsumptionPoints(userId, pointsBase)
        val pointsBalanceAfter = if (pointsAward.points > 0) {
            pointsService.addPoints(
                userId = userId,
                amount = pointsAward.points,
                sourceType = "consumption",
                description = "消费获得积分",
                validityMonths = pointsAward.validityMonths,
                sourceId = consumptionId
            )
        } else {
            readPointsBalance(userId)
        }

        // 累计消费并按门槛自动升级（只升不降）
        val levelChange = accumulateAndUpgradeLevel(
            userId = userId,
            amount = discountedAmount,
            snapshot = loadMemberLevel(userId),
            consumptionRecordId = consumptionId
        )

        // 推荐奖励（需求 3.5.2：首消奖励 / 持续奖励，含月度上限）
        val referralOutcome = referralRewardService.settleConsumptionReward(
            refereeId = userId,
            realPayAmount = pointsBase,
            consumptionRecordId = consumptionId
        )

        // 就诊闭环：只有消费权益真正结算后才把预约回写为已完成
        val appointmentId = record[ConsumptionRecords.appointmentId]
        if (appointmentId != null) {
            val appointment = Appointments.selectAll()
                .where { Appointments.id eq appointmentId }
                .toList()
                .singleOrNull()
            if (appointment != null && appointment[Appointments.status] !in TERMINAL_APPOINTMENT_STATUS) {
                Appointments.update({ Appointments.id eq appointmentId }) {
                    it[Appointments.status] = "completed"
                    it[Appointments.completedAt] = paidAt
                    it[Appointments.updatedAt] = paidAt
                }
            }
        }

        ConsumptionRecords.update({ ConsumptionRecords.id eq consumptionId }) {
            it[ConsumptionRecords.pointsEarned] = pointsAward.points
        }

        // 方案 C 双写：以已结算消费记录客户与该门店的业务关系（金额口径与看板一致，取优惠后金额）
        CustomerClinicRelationService.touch(
            userId = userId,
            clinicId = record[ConsumptionRecords.clinicId],
            source = "consumption",
            at = paidAt,
            consumptionCount = 1,
            consumptionAmount = discountedAmount
        )

        val wallet = UserWallets.selectAll()
            .where { UserWallets.userId eq userId }
            .toList()
            .singleOrNull()
        val balanceAfter = wallet?.get(UserWallets.balance) ?: BigDecimal.ZERO
        val bonusAfter = wallet?.get(UserWallets.bonusBalance) ?: BigDecimal.ZERO

        val couponName = record[ConsumptionRecords.userCouponId]?.let { userCouponId ->
            UserCoupons.selectAll()
                .where { UserCoupons.id eq userCouponId }
                .toList()
                .singleOrNull()
                ?.let { userCoupon ->
                    CouponTemplates.selectAll()
                        .where { CouponTemplates.id eq userCoupon[UserCoupons.templateId] }
                        .toList()
                        .singleOrNull()
                        ?.get(CouponTemplates.name)
                }
        }

        val noticeContent = buildConsumptionNotice(
            originalAmount = record[ConsumptionRecords.originalAmount],
            discountAmount = record[ConsumptionRecords.discountAmount],
            couponName = couponName,
            couponDeduct = couponDeduct,
            pointsUsed = pointsUsed,
            pointsDeduct = pointsDeduct,
            balanceUsed = balanceUsed,
            principalUsed = principalUsed,
            bonusUsed = bonusUsed,
            wechatPaid = wechatPaid,
            balanceAfter = balanceAfter.add(bonusAfter),
            pointsEarned = pointsAward.points
        )
        ScheduledNotifier.notify(
            userId = userId,
            templateKey = "consumption_success",
            title = "消费成功",
            content = noticeContent,
            subscribeData = mapOf(
                "thing1" to "诊疗消费",
                "amount2" to "${payAmount}元",
                "date3" to paidAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            ),
            page = "/pages/consumption/detail?id=$consumptionId",
            msgType = "consumption",
            relatedId = consumptionId
        )

        return ConsumptionFinalizationOutcome(
            pointsEarned = pointsAward.points,
            pointsBalanceAfter = pointsBalanceAfter,
            accumulatedConsumption = levelChange.accumulatedConsumption,
            levelName = levelChange.levelName,
            levelUpgraded = levelChange.upgraded,
            referralReward = toReferralSummary(referralOutcome)
        )
    }

    /**
     * 撤销一笔已结算的消费，按结算链路逐项反向回滚。
     *
     * 回滚项与原结算一一对应：退还本金/赠送余额（写 consume_revoke 流水）→ 返还积分抵扣
     * 消耗的积分 → 扣回本单发放的消费积分与推荐奖励（积分/赠送余额）→ 优惠券恢复为未使用 →
     * 预约从「已完成」退回「已确认」→ 递减累计消费 → 消费记录置为 revoked。
     *
     * 全程单事务：任一校验（积分/赠送余额不足以扣回）不通过就整单拒绝，
     * 避免出现「退了钱但没扣回积分」的半成品状态。
     *
     * 历史消费（升级前结算）的推荐奖励没有 consumption_record_id，无法精确回退，
     * 此时只回退钱包/积分/券/预约，推荐奖励部分会记录告警日志。
     */
    suspend fun revokeConsumption(
        id: Long,
        operator: String,
        scope: com.dentalclinic.admin.auth.ClinicScope = com.dentalclinic.admin.auth.ClinicScope.ALL
    ): RevokeConsumptionResult = dbQuery {
        val record = ConsumptionRecords.selectAll()
            .where { ConsumptionRecords.id eq id }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("消费记录不存在")

        if (!scope.allowsClinic(record[ConsumptionRecords.clinicId])) {
            throw com.dentalclinic.admin.util.ForbiddenException("无权撤销该门店的消费")
        }
        if (record[ConsumptionRecords.status] == "revoked") {
            throw ValidationException("该消费已撤销，请勿重复操作")
        }
        if (record[ConsumptionRecords.paymentStatus] != "success") {
            throw ValidationException("该消费仍有微信尾款未支付，不能撤销")
        }

        val userId = record[ConsumptionRecords.userId]
        val now = LocalDateTime.now()
        val principalUsed = record[ConsumptionRecords.principalUsed]
        val bonusUsed = record[ConsumptionRecords.bonusUsed]
        val pointsUsed = record[ConsumptionRecords.pointsUsed]
        val pointsEarned = record[ConsumptionRecords.pointsEarned]

        // 1. 退还钱包余额（本金 + 赠送余额），乐观锁口径与消费扣款一致
        val balanceRefunded: BigDecimal
        val bonusRefunded: BigDecimal
        if (principalUsed > BigDecimal.ZERO || bonusUsed > BigDecimal.ZERO) {
            val wallet = UserWallets.selectAll()
                .where { UserWallets.userId eq userId }
                .toList()
                .firstOrNull()
                ?: throw ValidationException("客户钱包不存在，无法退还余额")

            val balanceBefore = wallet[UserWallets.balance]
            val bonusBefore = wallet[UserWallets.bonusBalance]
            val balanceAfter = balanceBefore.add(principalUsed)
            val bonusAfter = bonusBefore.add(bonusUsed)
            val updated = UserWallets.update({
                (UserWallets.userId eq userId) and (UserWallets.version eq wallet[UserWallets.version])
            }) {
                it[UserWallets.balance] = balanceAfter
                it[UserWallets.bonusBalance] = bonusAfter
                it[UserWallets.version] = wallet[UserWallets.version] + 1
                it[UserWallets.updatedAt] = now
            }
            if (updated == 0) throw ConflictException("客户余额已被其他操作变更，请重新提交")

            recordWalletTransaction(
                userId = userId,
                changeType = "consume_revoke",
                amount = principalUsed,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                bonusAmount = bonusUsed,
                bonusBefore = bonusBefore,
                bonusAfter = bonusAfter,
                reason = "消费撤销退款（消费单 $id，操作人：$operator）",
                operatorName = operator,
                relatedId = id
            )
            balanceRefunded = principalUsed
            bonusRefunded = bonusUsed
        } else {
            balanceRefunded = BigDecimal.ZERO
            bonusRefunded = BigDecimal.ZERO
        }

        // 2. 汇总本单触发的推荐奖励（退款已完成，同一事务内即使校验失败也会整体回滚）。
        //    积分与赠送余额的受益人不一定是推荐人（被推荐人也会拿注册奖励），
        //    因此以积分流水/资金流水的 user_id 为准，而不是奖励记录上的 referrer_id。
        val referralRewards = ReferralRewards.selectAll()
            .where { ReferralRewards.consumptionRecordId eq id }
            .toList()
            .filter { it[ReferralRewards.status] == "granted" }

        val referralPointsByUser = PointsRecords.selectAll()
            .where {
                (PointsRecords.sourceId eq id) and
                    (PointsRecords.sourceType inList ReferralRewardService.REFERRAL_SOURCE_TYPES)
            }
            .toList()
            .groupBy { it[PointsRecords.userId] }
            .mapValues { (_, rows) -> rows.sumOf { it[PointsRecords.changeAmount] } }
            .filterValues { it > 0 }

        val referralBonusByUser = WalletTransactions.selectAll()
            .where {
                (WalletTransactions.relatedId eq id) and
                    (WalletTransactions.changeType eq "referral_reward")
            }
            .toList()
            .groupBy { it[WalletTransactions.userId] }
            .mapValues { (_, rows) ->
                rows.fold(BigDecimal.ZERO) { acc, row -> acc.add(row[WalletTransactions.bonusAmount]) }
            }
            .filterValues { it > BigDecimal.ZERO }

        // 3. 扣回额度前置校验：余额不足时整单拒绝，避免扣成负数
        val pointsClawback = referralPointsByUser.toMutableMap()
        if (pointsEarned > 0) pointsClawback.merge(userId, pointsEarned, Int::plus)
        pointsClawback.forEach { (targetUserId, amount) ->
            val balance = readPointsBalance(targetUserId)
            if (balance < amount) {
                throw ValidationException(
                    "用户 $targetUserId 当前积分 $balance 分，不足以扣回本单发放的 $amount 分，不能撤销"
                )
            }
        }
        referralBonusByUser.forEach { (referrerId, amount) ->
            val bonus = UserWallets.selectAll()
                .where { UserWallets.userId eq referrerId }
                .toList()
                .firstOrNull()
                ?.get(UserWallets.bonusBalance) ?: BigDecimal.ZERO
            if (bonus < amount) {
                throw ValidationException(
                    "推荐人（用户 $referrerId）赠送余额 ${bonus.money()} 元，不足以扣回本单发放的 ${amount.money()} 元奖励，不能撤销"
                )
            }
        }

        // 4. 积分：返还本单抵扣消耗的积分，扣回本单发放的消费积分与推荐积分
        if (pointsUsed > 0) {
            pointsService.addPoints(
                userId = userId,
                amount = pointsUsed,
                sourceType = "points_revoke",
                description = "消费撤销返还积分抵扣（消费单 $id）",
                sourceId = id
            )
        }
        if (pointsEarned > 0) {
            pointsService.addPoints(
                userId = userId,
                amount = -pointsEarned,
                sourceType = "consumption_revoke",
                description = "消费撤销扣回消费积分（消费单 $id）",
                sourceId = id
            )
        }
        referralPointsByUser.forEach { (referrerId, amount) ->
            pointsService.addPoints(
                userId = referrerId,
                amount = -amount,
                sourceType = "referral_revoke",
                description = "消费撤销扣回推荐奖励积分（消费单 $id）",
                sourceId = id
            )
        }

        // 5. 推荐赠送余额扣回（每个推荐人独立走一次乐观锁 + 资金流水）
        referralBonusByUser.forEach { (referrerId, amount) ->
            val wallet = UserWallets.selectAll()
                .where { UserWallets.userId eq referrerId }
                .toList()
                .firstOrNull()
                ?: throw ValidationException("推荐人（用户 $referrerId）钱包不存在，无法扣回赠送余额奖励")
            val balance = wallet[UserWallets.balance]
            val bonusBefore = wallet[UserWallets.bonusBalance]
            val bonusAfter = bonusBefore.subtract(amount)
            val updated = UserWallets.update({
                (UserWallets.userId eq referrerId) and (UserWallets.version eq wallet[UserWallets.version])
            }) {
                it[UserWallets.bonusBalance] = bonusAfter
                it[UserWallets.version] = wallet[UserWallets.version] + 1
                it[UserWallets.updatedAt] = now
            }
            if (updated == 0) throw ConflictException("推荐人余额已被其他操作变更，请重新提交")

            recordWalletTransaction(
                userId = referrerId,
                changeType = "referral_revoke",
                amount = BigDecimal.ZERO,
                balanceBefore = balance,
                balanceAfter = balance,
                bonusAmount = amount.negate(),
                bonusBefore = bonusBefore,
                bonusAfter = bonusAfter,
                reason = "消费撤销扣回推荐赠送余额（消费单 $id，操作人：$operator）",
                operatorName = operator,
                relatedId = id
            )
        }

        // 6. 推荐奖励记录置为已撤销；首消奖励被回退时，推荐关系恢复为「未首消」
        if (referralRewards.isNotEmpty()) {
            ReferralRewards.update({ ReferralRewards.consumptionRecordId eq id }) {
                it[ReferralRewards.status] = "revoked"
            }
            if (referralRewards.any { it[ReferralRewards.stage] == "first_consumption" }) {
                val relationId = referralRewards.first()[ReferralRewards.relationId]
                ReferralRelations.update({ ReferralRelations.id eq relationId }) {
                    it[ReferralRelations.firstConsumedAt] = null
                    it[ReferralRelations.rewardStatus] = "pending"
                }
            }
        } else if (record[ConsumptionRecords.pointsEarned] > 0) {
            logger.debug("[Consumption] 消费单 $id 无关联推荐奖励记录，跳过推荐奖励回退。")
        }

        // 7. 优惠券恢复为未使用，并回退模板使用量
        val userCouponId = record[ConsumptionRecords.userCouponId]
        var couponRestored = false
        if (userCouponId != null) {
            val coupon = UserCoupons.selectAll()
                .where { UserCoupons.id eq userCouponId }
                .toList()
                .singleOrNull()
            if (coupon != null) {
                UserCoupons.update({ UserCoupons.id eq userCouponId }) {
                    it[UserCoupons.status] = "unused"
                    it[UserCoupons.usedAt] = null
                    it[UserCoupons.appointmentId] = null
                }
                val templateId = coupon[UserCoupons.templateId]
                val template = CouponTemplates.selectAll()
                    .where { CouponTemplates.id eq templateId }
                    .toList()
                    .singleOrNull()
                if (template != null) {
                    val used = template[CouponTemplates.usedQuantity]
                    CouponTemplates.update({ CouponTemplates.id eq templateId }) {
                        it[CouponTemplates.usedQuantity] = (used - 1).coerceAtLeast(0)
                    }
                }
                couponRestored = true
            }
        }

        // 8. 预约从「已完成」退回「已确认」，客户可重新改约或取消
        val appointmentId = record[ConsumptionRecords.appointmentId]
        val appointmentRestored = appointmentId != null && Appointments.update({
            (Appointments.id eq appointmentId) and (Appointments.status eq "completed")
        }) {
            it[Appointments.status] = "confirmed"
        } > 0

        // 9. 递减累计消费（只减累计值，等级保持不降，降级由年度重评任务负责）
        val userLevel = UserMemberLevels.selectAll()
            .where { UserMemberLevels.userId eq userId }
            .toList()
            .firstOrNull()
        if (userLevel != null) {
            val accumulated = userLevel[UserMemberLevels.accumulatedConsumption]
                .subtract(record[ConsumptionRecords.amount])
                .max(BigDecimal.ZERO)
            UserMemberLevels.update({ UserMemberLevels.userId eq userId }) {
                it[UserMemberLevels.accumulatedConsumption] = accumulated
                it[UserMemberLevels.updatedAt] = now
            }
        }

        // 10. 消费记录置为已撤销
        ConsumptionRecords.update({ ConsumptionRecords.id eq id }) {
            it[ConsumptionRecords.status] = "revoked"
        }

        val refundTotal = balanceRefunded.add(bonusRefunded).money()
        sendNotification(
            userId = userId,
            title = "消费已撤销",
            content = buildString {
                append("消费单 #$id 已撤销")
                if (refundTotal > BigDecimal.ZERO) append("，${refundTotal} 元已退回账户余额")
                if (pointsUsed > 0) append("，返还积分抵扣消耗的 $pointsUsed 积分")
                if (pointsEarned > 0) append("，扣回本单发放的 $pointsEarned 积分")
                if (couponRestored) append("，使用的优惠券已恢复为未使用")
                append("。")
            },
            msgType = "consumption",
            relatedId = id
        )

        RevokeConsumptionResult(
            recordId = id,
            refundedPrincipal = balanceRefunded.toDouble(),
            refundedBonus = bonusRefunded.toDouble(),
            pointsReturned = pointsUsed,
            pointsDeducted = pointsEarned,
            referralPointsRevoked = referralPointsByUser.values.sum(),
            referralBonusRevoked = referralBonusByUser.values.fold(BigDecimal.ZERO, BigDecimal::add).toDouble(),
            couponRestored = couponRestored,
            appointmentRestored = appointmentRestored
        )
    }

    /**
     * 分页查询消费流水（需求 4.6 客户消费记录、数据看板明细下钻）。
     */
    suspend fun listConsumptions(
        userId: Long?,
        clinicId: Long?,
        startDate: String?,
        endDate: String?,
        page: Int,
        pageSize: Int,
        scope: com.dentalclinic.admin.auth.ClinicScope = com.dentalclinic.admin.auth.ClinicScope.ALL
    ): ConsumptionListResponse = dbQuery {
        // 门店数据隔离：无授权门店直接空结果
        if (scope.isEmpty) {
            return@dbQuery ConsumptionListResponse(list = emptyList(), total = 0, page = page, pageSize = pageSize)
        }
        var query = ConsumptionRecords.selectAll()

        if (userId != null) {
            query = query.andWhere { ConsumptionRecords.userId eq userId }
        }
        if (clinicId != null) {
            query = query.andWhere { ConsumptionRecords.clinicId eq clinicId }
        }
        if (!scope.all) {
            query = query.andWhere { ConsumptionRecords.clinicId inList scope.clinicIds }
        }
        if (!startDate.isNullOrBlank()) {
            val start = LocalDate.parse(startDate).atStartOfDay()
            query = query.andWhere { ConsumptionRecords.createdAt greaterEq start }
        }
        if (!endDate.isNullOrBlank()) {
            val end = LocalDate.parse(endDate).atTime(23, 59, 59)
            query = query.andWhere { ConsumptionRecords.createdAt lessEq end }
        }

        val total = query.count()
        val rows = query
            .orderBy(ConsumptionRecords.createdAt, SortOrder.DESC)
            .limit(pageSize).offset((page - 1).toLong())
            .toList()

        // 批量预加载客户与门店，避免逐行查库
        val userIds = rows.map { it[ConsumptionRecords.userId] }.distinct()
        val clinicIds = rows.map { it[ConsumptionRecords.clinicId] }.distinct()
        val usersMap = if (userIds.isNotEmpty()) {
            Users.selectAll().where { Users.id inList userIds }.toList().associateBy { it[Users.id] }
        } else emptyMap()
        val clinicsMap = if (clinicIds.isNotEmpty()) {
            Clinics.selectAll().where { Clinics.id inList clinicIds }.toList().associateBy { it[Clinics.id] }
        } else emptyMap()

        val list = rows.map { row ->
            val customer = usersMap[row[ConsumptionRecords.userId]]
            ConsumptionAdminDto(
                id = row[ConsumptionRecords.id],
                userId = row[ConsumptionRecords.userId],
                customerName = customer?.get(Users.realName) ?: customer?.get(Users.nickname),
                phone = PhoneCipherService.readPhone(customer?.get(Users.phoneCipher), customer?.get(Users.phone)),
                clinicId = row[ConsumptionRecords.clinicId],
                clinicName = clinicsMap[row[ConsumptionRecords.clinicId]]?.get(Clinics.name),
                appointmentId = row[ConsumptionRecords.appointmentId],
                originalAmount = row[ConsumptionRecords.originalAmount].toDouble(),
                discountAmount = row[ConsumptionRecords.discountAmount].toDouble(),
                amount = row[ConsumptionRecords.amount].toDouble(),
                couponDeduct = row[ConsumptionRecords.couponDeduct].toDouble(),
                pointsUsed = row[ConsumptionRecords.pointsUsed],
                pointsDeduct = row[ConsumptionRecords.pointsDeduct].toDouble(),
                payAmount = row[ConsumptionRecords.payAmount].toDouble(),
                balanceUsed = row[ConsumptionRecords.balanceUsed].toDouble(),
                principalUsed = row[ConsumptionRecords.principalUsed].toDouble(),
                bonusUsed = row[ConsumptionRecords.bonusUsed].toDouble(),
                wechatPaid = row[ConsumptionRecords.wechatPaid].toDouble(),
                pointsEarned = row[ConsumptionRecords.pointsEarned],
                status = row[ConsumptionRecords.status],
                paymentStatus = row[ConsumptionRecords.paymentStatus],
                paidAt = row[ConsumptionRecords.paidAt]?.format(DATE_TIME_FORMATTER),
                operatorName = row[ConsumptionRecords.operatorName],
                description = row[ConsumptionRecords.description],
                createdAt = row[ConsumptionRecords.createdAt].format(DATE_TIME_FORMATTER)
            )
        }

        ConsumptionListResponse(list = list, total = total, page = page, pageSize = pageSize)
    }

    // ------------------------------------------------------------------
    // 结算子步骤
    // ------------------------------------------------------------------

    /**
     * 读取客户当前会员等级与折扣率。未建档或等级已停用时按 Lv1（无折扣）处理。
     */
    private suspend fun loadMemberLevel(userId: Long): MemberLevelSnapshot {
        val userLevel = UserMemberLevels.selectAll()
            .where { UserMemberLevels.userId eq userId }
            .toList()
            .firstOrNull()

        val level = userLevel?.get(UserMemberLevels.levelId)?.let { levelId ->
            MemberLevels.selectAll()
                .where { (MemberLevels.id eq levelId) and (MemberLevels.status eq 1) }
                .toList()
                .firstOrNull()
        }

        return MemberLevelSnapshot(
            userLevel = userLevel,
            level = level,
            levelCode = level?.get(MemberLevels.levelCode) ?: DEFAULT_LEVEL_CODE,
            discountRate = level?.get(MemberLevels.discountRate) ?: BigDecimal.ONE
        )
    }

    /**
     * 扣减钱包余额（乐观锁）。
     *
     * 扣款顺序：赠送余额优先，但最多扣到 [giftDeductCap]；剩余金额再扣充值本金，
     * 本金仍不足的部分记为微信支付。赠送余额与本金在资金流水中分别记录。
     *
     * 余额不足时不报错：差额记为微信支付（需求 3.3.1）。真实微信支付通道尚未接入，
     * 目前先按「应收」记账，接入后在此处替换为下单+回调确认。
     */
    private suspend fun deductBalance(
        userId: Long,
        payAmount: BigDecimal,
        useBalance: Boolean,
        giftDeductCap: BigDecimal
    ): PaymentSplit {
        val wallet = UserWallets.selectAll()
            .where { UserWallets.userId eq userId }
            .toList()
            .firstOrNull()

        if (!useBalance || payAmount <= BigDecimal.ZERO) {
            val balance = wallet?.get(UserWallets.balance) ?: BigDecimal.ZERO
            val bonus = wallet?.get(UserWallets.bonusBalance) ?: BigDecimal.ZERO
            return PaymentSplit(
                fromBalance = BigDecimal.ZERO,
                fromBonus = BigDecimal.ZERO,
                wechatPaid = payAmount,
                balanceBefore = balance,
                balanceAfter = balance,
                bonusBalanceBefore = bonus,
                bonusBalanceAfter = bonus
            )
        }

        if (wallet == null) {
            throw NotFoundException("客户钱包不存在，无法使用余额支付")
        }

        val currentBalance = wallet[UserWallets.balance]
        val currentBonus = wallet[UserWallets.bonusBalance]
        val split = ConsumptionDeductCalculator.splitWalletPayment(
            payable = payAmount,
            principalBalance = currentBalance,
            bonusBalance = currentBonus,
            giftDeductCap = giftDeductCap
        )
        val fromBalance = split.principalUsed
        val fromBonus = split.bonusUsed
        val balanceUsed = split.balanceUsed
        val balanceAfter = currentBalance.subtract(fromBalance)
        val bonusAfter = currentBonus.subtract(fromBonus)

        val currentVersion = wallet[UserWallets.version]
        val updated = UserWallets.update({
            (UserWallets.userId eq userId) and (UserWallets.version eq currentVersion)
        }) {
            it[UserWallets.balance] = balanceAfter
            it[UserWallets.bonusBalance] = bonusAfter
            it[UserWallets.version] = currentVersion + 1
            it[UserWallets.updatedAt] = LocalDateTime.now()
        }
        if (updated == 0) {
            throw ConflictException("客户余额已被其他操作变更，请重新提交")
        }

        return PaymentSplit(
            fromBalance = fromBalance,
            fromBonus = fromBonus,
            wechatPaid = split.wechatPaid,
            balanceBefore = currentBalance,
            balanceAfter = balanceAfter,
            bonusBalanceBefore = currentBonus,
            bonusBalanceAfter = bonusAfter
        )
    }

    /**
     * 校验本次要核销的优惠券并计算抵扣金额。
     *
     * 相比 [AdminCouponService.scanAndRedeemCoupon] 的扫码核销，这里补齐了两项此前缺失的校验：
     * 使用门槛（minConsumption）与适用科室（applicableDepartments）。
     */
    private suspend fun resolveCoupon(
        userCouponId: Long,
        userId: Long,
        discountedAmount: BigDecimal,
        appointment: ResultRow?
    ): CouponRedemption {
        val userCoupon = UserCoupons.selectAll()
            .where { (UserCoupons.id eq userCouponId) and (UserCoupons.userId eq userId) }
            .toList()
            .firstOrNull()
            ?: throw NotFoundException("优惠券不存在或不属于该客户")

        if (userCoupon[UserCoupons.status] != "unused") {
            throw ValidationException("优惠券已使用或已过期，无法再次核销")
        }

        val templateId = userCoupon[UserCoupons.templateId]
        val template = CouponTemplates.selectAll()
            .where { CouponTemplates.id eq templateId }
            .toList()
            .firstOrNull()
            ?: throw NotFoundException("优惠券模板不存在")

        if (template[CouponTemplates.status] != 1) {
            throw ValidationException("「${template[CouponTemplates.name]}」已停用")
        }

        val now = LocalDateTime.now()
        if (now.isBefore(template[CouponTemplates.validFrom]) || now.isAfter(template[CouponTemplates.validTo])) {
            throw ValidationException("「${template[CouponTemplates.name]}」不在有效期内")
        }

        val minConsumption = template[CouponTemplates.minConsumption]
        if (discountedAmount < minConsumption) {
            throw ValidationException("消费金额未达「${template[CouponTemplates.name]}」的使用门槛 ${minConsumption.money()} 元")
        }

        checkApplicableDepartments(template[CouponTemplates.applicableDepartments], appointment)

        // 本次仅支持现金券按面额直减：折扣券与会员折扣的叠加口径尚未定义，服务券走预约核销
        val deduct = when (template[CouponTemplates.couponType]) {
            "cash" -> template[CouponTemplates.faceValue].min(discountedAmount)
            "discount" -> throw ValidationException("折扣券暂不支持在消费录入中抵扣，请改用现金券")
            "service" -> throw ValidationException("服务券请在预约核销时使用，不参与金额抵扣")
            else -> throw ValidationException("未知的优惠券类型：${template[CouponTemplates.couponType]}")
        }

        return CouponRedemption(
            userCouponId = userCouponId,
            templateId = templateId,
            name = template[CouponTemplates.name],
            deduct = deduct.money(),
            templateUsedQuantity = template[CouponTemplates.usedQuantity]
        )
    }

    /**
     * 适用科室校验。applicableDepartments 存 JSON 数组（如 `[1,2]`），为空表示不限科室。
     * 限定了科室却拿不到本次就诊科室时直接拒绝，避免超范围核销。
     */
    private fun checkApplicableDepartments(raw: String?, appointment: ResultRow?) {
        val departmentIds = parseDepartmentIds(raw)
        if (departmentIds.isEmpty()) return

        val departmentId = appointment?.get(Appointments.departmentId)
            ?: throw ValidationException("该优惠券限定科室使用，请先关联本次就诊的预约记录")
        if (departmentId !in departmentIds) {
            throw ValidationException("本次就诊科室不在该优惠券的适用范围内")
        }
    }

    /** 解析适用科室配置；格式异常时按不限科室处理并告警，避免因脏配置阻塞收银。 */
    private fun parseDepartmentIds(raw: String?): List<Long> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            Json.parseToJsonElement(raw).jsonArray.mapNotNull { it.jsonPrimitive.longOrNull }
        }.getOrElse {
            logger.warn("[Consumption] 优惠券适用科室配置解析失败，按不限科室处理：$raw")
            emptyList()
        }
    }

    /** 核销优惠券：标记已用并累加模板使用量。 */
    private suspend fun markCouponUsed(coupon: CouponRedemption, appointmentId: Long?, now: LocalDateTime) {
        UserCoupons.update({ UserCoupons.id eq coupon.userCouponId }) {
            it[UserCoupons.status] = "used"
            it[UserCoupons.usedAt] = now
            it[UserCoupons.appointmentId] = appointmentId
        }
        CouponTemplates.update({ CouponTemplates.id eq coupon.templateId }) {
            it[CouponTemplates.usedQuantity] = coupon.templateUsedQuantity + 1
        }
    }

    /**
     * 计算消费积分（需求 3.4.1：每真实支付 1 元积 1 分）。
     *
     * 基数只取充值本金与微信支付，赠送余额支付不计积分。规则若配置了
     * 每日/每月上限，则按剩余额度截断。
     */
    private suspend fun calculateConsumptionPoints(userId: Long, pointsBase: BigDecimal): PointsAward {
        // 按 id 升序取第一条：action_type 已建唯一索引，正常不会有同类型多行，
        // 但旧库可能残留重复数据，指定顺序可避免命中结果随查询顺序漂移
        val rule = PointsRules.selectAll()
            .where { (PointsRules.actionType eq "consumption") and (PointsRules.status eq 1) }
            .orderBy(PointsRules.id, SortOrder.ASC)
            .toList()
            .firstOrNull()
            ?: return PointsAward(0, DEFAULT_VALIDITY_MONTHS)

        val validityMonths = rule[PointsRules.validityMonths]
        // 每 unitAmount 元积 pointsPerUnit 分，不足一个计分单位的部分不计
        val raw = calculateRulePoints(pointsBase, rule[PointsRules.pointsPerUnit], rule[PointsRules.unitAmount])
        if (raw <= 0) return PointsAward(0, validityMonths)

        val cappedByDay = minOf(raw, remainingQuota(userId, "consumption", rule[PointsRules.dailyLimit], daily = true))
        val points = minOf(cappedByDay, remainingQuota(userId, "consumption", rule[PointsRules.monthlyLimit], daily = false))
        return PointsAward(points, validityMonths)
    }

    /** 某来源积分在当日/当月的剩余可发额度；未配置上限时不截断。 */
    private suspend fun remainingQuota(userId: Long, sourceType: String, limit: Int?, daily: Boolean): Int {
        if (limit == null || limit <= 0) return Int.MAX_VALUE

        val periodStart = if (daily) {
            LocalDate.now().atStartOfDay()
        } else {
            LocalDate.now().withDayOfMonth(1).atStartOfDay()
        }
        val granted = PointsRecords.selectAll()
            .where {
                (PointsRecords.userId eq userId) and
                    (PointsRecords.sourceType eq sourceType) and
                    (PointsRecords.createdAt greaterEq periodStart)
            }
            .toList()
            .sumOf { it[PointsRecords.changeAmount] }

        return (limit - granted).coerceAtLeast(0)
    }

    private suspend fun readPointsBalance(userId: Long): Int =
        UserPointsSummary.selectAll()
            .where { UserPointsSummary.userId eq userId }
            .toList()
            .singleOrNull()
            ?.get(UserPointsSummary.totalBalance) ?: 0

    /**
     * 计算本笔消费的积分抵扣（需求 3.4.2：100 积分抵 1 元，单笔最高抵扣应付金额的一定比例）。
     *
     * 抵扣基数为「会员折扣 + 优惠券之后、余额支付之前」的应付金额 [payable]，
     * 与「单笔最高抵扣消费金额的 10%」默认口径一致。兑换汇率与上限均由
     * [PointsDeductConfig] 驱动，管理端可热改。
     *
     * 纯校验+换算，不改库：实际扣分在消费记录落库后由结算主流程执行。
     */
    private suspend fun resolvePointsDeduction(
        userId: Long,
        usePoints: Int,
        payable: BigDecimal
    ): PointsDeduction {
        if (usePoints <= 0 || payable <= BigDecimal.ZERO) {
            return PointsDeduction(0, BigDecimal.ZERO)
        }
        if (!PointsDeductConfig.enabled()) {
            throw ValidationException("积分抵扣功能当前已关闭，请联系管理员或取消积分抵扣")
        }

        val perYuan = PointsDeductConfig.pointsPerYuan()
        val maxRatioPercent = PointsDeductConfig.maxRatioPercent()

        val balance = readPointsBalance(userId)
        if (balance <= 0) {
            throw ValidationException("该客户当前无可用积分，无法使用积分抵扣")
        }

        val deduction = ConsumptionDeductCalculator.calculatePointsDeduction(
            payable = payable,
            requestedPoints = usePoints,
            availablePoints = balance,
            pointsPerYuan = perYuan,
            maxRatioPercent = maxRatioPercent
        )
        val pointsUsed = deduction.pointsUsed
        if (pointsUsed <= 0) {
            throw ValidationException("本次可抵扣额度为 0，无法使用积分抵扣（单笔最高抵扣应付金额的 $maxRatioPercent%）")
        }

        return PointsDeduction(
            pointsUsed = pointsUsed,
            deductAmount = deduction.deductAmount,
            pointsPerYuan = perYuan,
            maxRatioPercent = maxRatioPercent
        )
    }

    /**
     * 累加消费并按门槛自动升级会员等级（需求 3.3.2）。
     *
     * 累计口径用折后消费金额 [ConsumptionRecords.amount]，与数据看板营收口径一致。
     * 只升不降：降级由「每年 1 月 1 日按上年度消费重新评定」的定时任务负责，
     * 消费链路不做降级，避免客户被单笔小额消费误降。
     */
    private suspend fun accumulateAndUpgradeLevel(
        userId: Long,
        amount: BigDecimal,
        snapshot: MemberLevelSnapshot,
        consumptionRecordId: Long
    ): LevelChangeResult {
        val now = LocalDateTime.now()
        val accumulated = (snapshot.userLevel?.get(UserMemberLevels.accumulatedConsumption) ?: BigDecimal.ZERO)
            .add(amount)

        // 达标的最高等级（levelCode 倒序取第一个满足门槛的）
        val qualifiedLevel = MemberLevels.selectAll()
            .where { MemberLevels.status eq 1 }
            .orderBy(MemberLevels.levelCode, SortOrder.DESC)
            .toList()
            .firstOrNull { accumulated >= it[MemberLevels.minConsumption] }

        if (snapshot.userLevel == null) {
            // 首次建档：无达标等级时兜底为 Lv1（注册即为普通会员）
            val levelRow = qualifiedLevel ?: MemberLevels.selectAll()
                .where { (MemberLevels.levelCode eq DEFAULT_LEVEL_CODE) and (MemberLevels.status eq 1) }
                .toList()
                .firstOrNull()
                ?: return LevelChangeResult(accumulated.toDouble(), null, false)

            UserMemberLevels.insert {
                it[UserMemberLevels.userId] = userId
                it[UserMemberLevels.levelId] = levelRow[MemberLevels.id]
                it[UserMemberLevels.accumulatedConsumption] = accumulated
                it[UserMemberLevels.effectiveFrom] = now
            }

            // Lv1 是注册默认等级，不算升级
            val upgraded = levelRow[MemberLevels.levelCode] > DEFAULT_LEVEL_CODE
            if (upgraded) notifyLevelChange(userId, levelRow, accumulated, consumptionRecordId)
            return LevelChangeResult(accumulated.toDouble(), levelRow[MemberLevels.levelName], upgraded)
        }

        val upgradeTo = qualifiedLevel?.takeIf { it[MemberLevels.levelCode] > snapshot.levelCode }

        // 即使不升级，累计消费也必须落库，否则下次判定会漏算
        UserMemberLevels.update({ UserMemberLevels.userId eq userId }) {
            it[UserMemberLevels.accumulatedConsumption] = accumulated
            if (upgradeTo != null) {
                it[UserMemberLevels.levelId] = upgradeTo[MemberLevels.id]
                it[UserMemberLevels.effectiveFrom] = now
            }
            it[UserMemberLevels.updatedAt] = now
        }

        if (upgradeTo != null) {
            notifyLevelChange(userId, upgradeTo, accumulated, consumptionRecordId)
        }

        return LevelChangeResult(
            accumulatedConsumption = accumulated.toDouble(),
            levelName = upgradeTo?.get(MemberLevels.levelName) ?: snapshot.level?.get(MemberLevels.levelName),
            upgraded = upgradeTo != null
        )
    }

    /**
     * 等级变动通知。需求 3.6.1 指定的渠道是微信模板消息，模板消息通道尚未接入，
     * 此处先落站内消息；接入后在同一位置补发即可。
     */
    private suspend fun notifyLevelChange(
        userId: Long,
        level: ResultRow,
        accumulated: BigDecimal,
        relatedId: Long
    ) {
        // 微信订阅消息优先，未配置/未授权时自动降级站内信
        ScheduledNotifier.notify(
            userId = userId,
            templateKey = "level_change",
            title = "会员等级提升",
            content = "恭喜！您的累计消费已达 ${accumulated.money()} 元，会员等级提升为" +
                "「${level[MemberLevels.levelName]}」，可享 ${formatDiscount(level[MemberLevels.discountRate])} 诊疗折扣。",
            subscribeData = mapOf(
                "thing1" to level[MemberLevels.levelName],
                "thing2" to "等级提升"
            ),
            page = "/pages/profile/profile",
            msgType = "system",
            relatedId = relatedId
        )
    }

    /** 折扣率转中文表述：0.95 → 9.5折，0.90 → 9折。 */
    private fun formatDiscount(rate: BigDecimal): String =
        rate.multiply(BigDecimal.TEN).stripTrailingZeros().toPlainString() + "折"

    /** 组装消费通知正文（需求 3.6.1 要求包含消费金额、余额、积分变动）。 */
    private fun buildConsumptionNotice(
        originalAmount: BigDecimal,
        discountAmount: BigDecimal,
        couponName: String?,
        couponDeduct: BigDecimal,
        pointsUsed: Int,
        pointsDeduct: BigDecimal,
        balanceUsed: BigDecimal,
        principalUsed: BigDecimal,
        bonusUsed: BigDecimal,
        wechatPaid: BigDecimal,
        balanceAfter: BigDecimal,
        pointsEarned: Int
    ): String = buildString {
        val payAmount = balanceUsed.add(wechatPaid).money()
        append("本次消费 ${payAmount.money()} 元")
        if (discountAmount > BigDecimal.ZERO) {
            append("（原价 ${originalAmount.money()} 元，会员折扣 -${discountAmount.money()} 元）")
        }
        if (couponDeduct > BigDecimal.ZERO) {
            append("，优惠券「$couponName」抵扣 -${couponDeduct.money()} 元")
        }
        if (pointsDeduct > BigDecimal.ZERO) {
            append("，积分抵扣 -${pointsDeduct.money()} 元（消耗 $pointsUsed 分）")
        }
        append("。")
        if (principalUsed > BigDecimal.ZERO) append("本金余额支付 ${principalUsed.money()} 元，")
        if (bonusUsed > BigDecimal.ZERO) append("赠送余额支付 ${bonusUsed.money()} 元，")
        if (wechatPaid > BigDecimal.ZERO) append("微信支付 ${wechatPaid.money()} 元，")
        if (pointsEarned > 0) append("获得 $pointsEarned 积分，")
        append("当前可用余额 ${balanceAfter.money()} 元。")
    }

    private fun toReferralSummary(outcome: ReferralRewardOutcome): ReferralRewardSummary? = when (outcome) {
        ReferralRewardOutcome.NoRelation -> null
        is ReferralRewardOutcome.FirstConsumption -> ReferralRewardSummary(
            stage = "first_consumption",
            referrerId = outcome.referrerId,
            points = outcome.points,
            bonusBalance = outcome.bonusBalance,
            newcomerCouponValue = outcome.newcomerCouponValue
        )
        is ReferralRewardOutcome.Ongoing -> ReferralRewardSummary(
            stage = "ongoing",
            referrerId = outcome.referrerId,
            points = outcome.points
        )
        is ReferralRewardOutcome.NoReward -> ReferralRewardSummary(
            stage = "none",
            referrerId = outcome.referrerId,
            remark = outcome.reason
        )
    }

    companion object {
        private val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        /** Lv1 为注册默认等级 */
        private const val DEFAULT_LEVEL_CODE = 1
        private const val DEFAULT_VALIDITY_MONTHS = 12

        /** 这些状态的预约不再被消费录入回改为已完成 */
        private val TERMINAL_APPOINTMENT_STATUS = setOf("completed", "cancelled", "no_show")
    }
}

/** 金额统一保留两位小数（四舍五入），避免浮点误差进入账目字段。 */
private fun BigDecimal.money(): BigDecimal = setScale(2, RoundingMode.HALF_UP)

// ------------------------------------------------------------------
// 内部值对象
// ------------------------------------------------------------------

/** 一次消费权益结算的返回快照。 */
private data class ConsumptionFinalizationOutcome(
    val pointsEarned: Int,
    val pointsBalanceAfter: Int,
    val accumulatedConsumption: Double,
    val levelName: String?,
    val levelUpgraded: Boolean,
    val referralReward: ReferralRewardSummary?
)

/** 客户当前会员等级快照 */
private data class MemberLevelSnapshot(
    val userLevel: ResultRow?,
    val level: ResultRow?,
    val levelCode: Int,
    val discountRate: BigDecimal
)

/**
 * 实付金额的支付拆分。
 *
 * 本金与赠送余额分开记录（fromBalance/fromBonus），使资金流水能区分两者的出账；
 * before 快照同样只为流水记账服务。
 */
private data class PaymentSplit(
    val fromBalance: BigDecimal,
    val fromBonus: BigDecimal,
    val wechatPaid: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
    val bonusBalanceBefore: BigDecimal,
    val bonusBalanceAfter: BigDecimal
) {
    /** 本次动用的余额合计（本金 + 赠送） */
    val balanceUsed: BigDecimal get() = fromBalance.add(fromBonus)
}

/** 通过校验、待核销的优惠券 */
private data class CouponRedemption(
    val userCouponId: Long,
    val templateId: Long,
    val name: String,
    val deduct: BigDecimal,
    val templateUsedQuantity: Int
)

/** 本次消费应得积分与有效期 */
private data class PointsAward(
    val points: Int,
    val validityMonths: Int
)

/** 积分抵扣诊疗费计算结果（需求 3.4.2） */
private data class PointsDeduction(
    val pointsUsed: Int,
    val deductAmount: BigDecimal,
    val pointsPerYuan: Int = 0,
    val maxRatioPercent: Int = 0
)

/** 累计消费与等级变动结果 */
private data class LevelChangeResult(
    val accumulatedConsumption: Double,
    val levelName: String?,
    val upgraded: Boolean
)

// ------------------------------------------------------------------
// DTO
// ------------------------------------------------------------------

@Serializable
data class CreateConsumptionRequest(
    val userId: Long,
    val clinicId: Long,
    val appointmentId: Long? = null,
    /** 项目原价（未打折） */
    val originalAmount: Double,
    /** 选用的用户优惠券ID，不传表示不使用优惠券 */
    val userCouponId: Long? = null,
    /** 是否优先使用钱包余额支付；false 表示全额记为微信支付 */
    val useBalance: Boolean = true,
    /** 本次要消耗的积分数量（需求 3.4.2 积分抵扣诊疗费）；0 或不传表示不使用积分抵扣 */
    val usePoints: Int = 0,
    val description: String? = null
)

@Serializable
data class ReferralRewardSummary(
    /** first_consumption / ongoing / none */
    val stage: String,
    val referrerId: Long? = null,
    val points: Int = 0,
    val bonusBalance: Double = 0.0,
    val newcomerCouponValue: Double? = null,
    val remark: String? = null
)

@Serializable
data class ConsumptionSettlementDto(
    val recordId: Long,
    val originalAmount: Double,
    val discountAmount: Double,
    val amount: Double,
    val couponName: String?,
    val couponDeduct: Double,
    val pointsUsed: Int,
    val pointsDeduct: Double,
    /** 积分兑换汇率：多少积分抵 1 元；1 积分抵 1/pointsPerYuan 元 */
    val pointsPerYuan: Int,
    /** 本笔积分最高抵扣比例快照（%） */
    val pointsMaxRatioPercent: Int,
    val payAmount: Double,
    val balanceUsed: Double,
    val principalUsed: Double,
    val bonusUsed: Double,
    /** 本笔赠送余额最高可抵扣金额 */
    val giftDeductCap: Double,
    /** 本笔赠送余额最高抵扣比例快照（%） */
    val giftMaxRatioPercent: Int,
    val wechatPaid: Double,
    val balanceAfter: Double,
    val bonusBalanceAfter: Double,
    val pointsEarned: Int,
    val pointsBalanceAfter: Int,
    val accumulatedConsumption: Double,
    val levelName: String?,
    val levelUpgraded: Boolean,
    val referralReward: ReferralRewardSummary?,
    val paymentStatus: String,
    val paidAt: String? = null,
    val createdAt: String
)

@Serializable
data class ConsumptionAdminDto(
    val id: Long,
    val userId: Long,
    val customerName: String?,
    val phone: String?,
    val clinicId: Long,
    val clinicName: String?,
    val appointmentId: Long?,
    val originalAmount: Double,
    val discountAmount: Double,
    val amount: Double,
    val couponDeduct: Double,
    val pointsUsed: Int,
    val pointsDeduct: Double,
    val payAmount: Double,
    val balanceUsed: Double,
    val principalUsed: Double,
    val bonusUsed: Double,
    val wechatPaid: Double,
    val pointsEarned: Int,
    val status: String,
    val paymentStatus: String,
    val paidAt: String?,
    val operatorName: String?,
    val description: String?,
    val createdAt: String
)

@Serializable
data class ConsumptionListResponse(
    val list: List<ConsumptionAdminDto>,
    val total: Long,
    val page: Int,
    val pageSize: Int
)

/** 消费撤销的回滚结果，供前端提示具体退了什么、扣了什么。 */
@Serializable
data class RevokeConsumptionResult(
    val recordId: Long,
    /** 退还的充值本金（元） */
    val refundedPrincipal: Double,
    /** 退还的赠送余额（元） */
    val refundedBonus: Double,
    /** 返还的积分抵扣消耗积分 */
    val pointsReturned: Int,
    /** 扣回的消费积分 */
    val pointsDeducted: Int,
    /** 扣回的推荐奖励积分（推荐人账户） */
    val referralPointsRevoked: Int,
    /** 扣回的推荐赠送余额（元） */
    val referralBonusRevoked: Double,
    /** 优惠券是否已恢复为未使用 */
    val couponRestored: Boolean,
    /** 关联预约是否已退回「已确认」 */
    val appointmentRestored: Boolean
)
