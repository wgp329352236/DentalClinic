package com.dentalclinic.user.service

import com.dentalclinic.admin.entity.MANUAL_CUSTOMER_OPENID_PREFIX
import com.dentalclinic.admin.entity.UserWallets
import com.dentalclinic.admin.entity.Users
import com.dentalclinic.common.BaseService
import com.dentalclinic.common.CouponIssuanceService
import com.dentalclinic.common.CouponIssueRuleService
import com.dentalclinic.common.CustomerIdentityService
import com.dentalclinic.common.scheduler.ScheduledNotifier
import com.dentalclinic.common.security.PhoneCipherService
import com.dentalclinic.common.wx.WechatApiException
import com.dentalclinic.common.wx.WechatConfig
import com.dentalclinic.common.wx.WechatMiniClient
import com.dentalclinic.user.auth.UserJwtConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import org.slf4j.LoggerFactory
import java.time.LocalDateTime

/**
 * User authentication service for C-end patients.
 */
class UserAuthService : BaseService() {

    private val logger = LoggerFactory.getLogger("UserAuthService")

    companion object {
        /** 未配置微信凭证时使用的固定演示 openid，与 server/demo-data.sql 中的演示账号一致 */
        private const val MOCK_OPENID = "mock_openid_demo"
    }

    /**
     * 微信资料（小程序 wx.getUserProfile 兜底返回，字段都允许为空）。
     */
    data class WxProfile(
        val nickname: String? = null,
        val avatarUrl: String? = null,
        val gender: Int? = null
    )

    /**
     * Login/register via WeChat code.
     *
     * 已配置 appId/appSecret 时走真实 auth.code2Session；未配置时降级为 mock_openid，
     * 保证本地/演示环境在没有微信凭证时仍可联调（mock 登录的用户与真实 openid 天然隔离）。
     *
     * @param phoneCode getPhoneNumber 回调的动态令牌；为空表示本次未授权手机号
     */
    suspend fun wechatLogin(
        code: String,
        phoneCode: String? = null,
        profile: WxProfile? = null
    ): WechatLoginResponse {
        // 外部 HTTP 调用必须放在数据库事务之外：事务里挂起等待微信接口会长时间占用连接
        val session = resolveSession(code)
        val phone = resolvePhone(phoneCode)

        var registrationCoupon: CouponIssuanceService.IssuedCoupon? = null
        val response = dbQuery {
            // Check if user exists
            val existingRow = Users.selectAll()
                .where { Users.openid eq session.openid }
                .toList()
                .singleOrNull()

            var userId: Long
            val isNewUser: Boolean

            if (existingRow != null) {
                // 已注销账户：禁止复用原 openid 再次登录（需求 5.2 用户数据删除）
                if (existingRow[Users.status] == 0) {
                    throw AccountDeletedException()
                }
                val existingPhone = PhoneCipherService.readPhone(
                    existingRow[Users.phoneCipher],
                    existingRow[Users.phone]
                )
                // 本次授权了手机号、账号却还没有号码：号码可能已存在于门店档案里，
                // 与 bind-phone 走同一套接管规则，否则唯一索引会直接 409 让用户无从下手。
                val takeoverId = if (phone != null && existingPhone == null) {
                    takeOverIfBlank(existingRow, phone, profile)
                } else {
                    null
                }
                if (takeoverId != null) {
                    userId = takeoverId
                } else {
                    // Existing user - update last login, and backfill previously missing info
                    userId = existingRow[Users.id]
                    Users.update({ Users.id eq userId }) {
                        it[Users.lastLoginAt] = LocalDateTime.now()
                        // 用户先静默登录、后授权手机号/资料的场景：仅在原值为空时补，不覆盖已改资料。
                        if (phone != null && existingPhone == null) {
                            val encrypted = PhoneCipherService.encrypt(phone)
                            it[Users.phone] = null
                            it[Users.phoneCipher] = encrypted.ciphertext
                            it[Users.phoneHash] = encrypted.blindIndex
                        } else if (existingPhone != null && existingRow[Users.phoneCipher].isNullOrBlank()) {
                            // 历史明文在登录时顺带迁移，避免等待下一次启动迁移窗口。
                            val encrypted = PhoneCipherService.encrypt(existingPhone)
                            it[Users.phone] = null
                            it[Users.phoneCipher] = encrypted.ciphertext
                            it[Users.phoneHash] = encrypted.blindIndex
                        }
                        val nickname = profile?.nickname?.takeIf { v -> v.isNotBlank() }
                        if (nickname != null && existingRow[Users.nickname] == null) it[Users.nickname] = nickname
                        val avatar = profile?.avatarUrl?.takeIf { v -> v.isNotBlank() }
                        if (avatar != null && existingRow[Users.avatar] == null) it[Users.avatar] = avatar
                    }
                }
                isNewUser = false
            } else {
                // 门店前台建过档：手机号命中既有一份档案时不能再新建，否则同一位患者会有两份客户。
                val holder = phone?.let { CustomerIdentityService.findByPhone(it) }
                if (holder != null) {
                    if (holder[Users.status] == 0) throw AccountDeletedException()
                    userId = CustomerIdentityService.takeOverStoreProfile(
                        holder = holder,
                        currentUserId = null,
                        openid = session.openid,
                        unionid = session.unionid,
                        nickname = profile?.nickname,
                        avatar = profile?.avatarUrl,
                        gender = profile?.gender
                    )
                    isNewUser = false
                    logger.info("[Auth]: 认领门店建档客户 userId={}", userId)
                } else {
                    // New user - create with default values；手机号只写密文和盲索引。
                    val encryptedPhone = phone?.let(PhoneCipherService::encrypt)
                    val insertResult = Users.insert {
                        it[Users.openid] = session.openid
                        it[Users.unionid] = session.unionid
                        it[Users.phone] = null
                        it[Users.phoneCipher] = encryptedPhone?.ciphertext
                        it[Users.phoneHash] = encryptedPhone?.blindIndex
                        it[Users.nickname] = profile?.nickname?.takeIf { v -> v.isNotBlank() }
                        it[Users.avatar] = profile?.avatarUrl?.takeIf { v -> v.isNotBlank() }
                        it[Users.gender] = profile?.gender?.takeIf { g -> g == 1 || g == 2 }
                        it[Users.sourceType] = "self"
                        it[Users.status] = 1
                    }
                    userId = insertResult[Users.id]

                    // Initialize wallet
                    UserWallets.insert {
                        it[UserWallets.userId] = userId
                        it[UserWallets.balance] = 0.0.toBigDecimal()
                        it[UserWallets.bonusBalance] = 0.0.toBigDecimal()
                        it[UserWallets.version] = 0
                    }

                    val couponResult = CouponIssueRuleService.issue(
                        scene = CouponIssueRuleService.Scene.REGISTRATION_NEW_USER,
                        eventUser = userId,
                        beneficiary = userId,
                        eventKey = "registration:user:$userId"
                    )
                    if (couponResult is CouponIssueRuleService.Result.Success && !couponResult.alreadyIssued) {
                        registrationCoupon = couponResult.coupons.firstOrNull()
                    }

                    isNewUser = true
                }
            }

            // Generate tokens
            val accessToken = UserJwtConfig.generateAccessToken(userId, session.openid)
            val refreshToken = UserJwtConfig.generateRefreshToken(userId)

            WechatLoginResponse(
                userId = userId,
                openid = session.openid,
                accessToken = accessToken,
                refreshToken = refreshToken,
                isNewUser = isNewUser,
                // 回带解密后的手机号：前端登录成功后同步到全局态，供编辑资料页只读展示，
                // 避免再发一次 /profile/me 才能拿到手机号
                phone = phone
            )
        }
        registrationCoupon?.let { coupon ->
            ScheduledNotifier.notify(
                userId = response.userId,
                templateKey = "registration_coupon",
                title = "新人券已到账",
                content = "欢迎加入！${coupon.templateName}已发放至「我的优惠券」，请在 ${coupon.validTo} 前使用。",
                page = "/pages/coupon/coupon",
                msgType = "activity"
            )
        }
        logger.info(
            "[Auth]: 微信登录成功 userId=${response.userId} isNewUser=${response.isNewUser} 手机号={}",
            if (response.phone != null) "已授权" else "未授权"
        )
        return response
    }

    /**
     * 登录时手机号已被其他档案占用：按与 bind-phone 相同的规则判断能否接管。
     *
     * 只有「当前账号是空号 + 号码属于门店占位档案」才允许身份转移；
     * 号码已绑定真实微信账号、或当前账号已有业务数据时，一律抛 [PhoneAlreadyBoundException]
     * 交给门店核实/合并，而不是静默覆盖或另建重复档案。
     *
     * @return 接管后保留的档案 ID；号码未被占用时返回 null，调用方照常把号码写到当前账号
     */
    private suspend fun takeOverIfBlank(
        current: ResultRow,
        phone: String,
        profile: WxProfile?
    ): Long? {
        val holder = CustomerIdentityService.findByPhone(phone) ?: return null
        val currentId = current[Users.id]
        if (holder[Users.id] == currentId) return null
        if (!CustomerIdentityService.isBlankAccount(currentId)) {
            throw PhoneAlreadyBoundException(
                if (holder[Users.openid].startsWith(MANUAL_CUSTOMER_OPENID_PREFIX)) {
                    CustomerIdentityService.NEED_STORE_MERGE
                } else {
                    CustomerIdentityService.PHONE_OWNED_BY_WECHAT
                }
            )
        }
        val holderId = CustomerIdentityService.takeOverStoreProfile(
            holder = holder,
            currentUserId = currentId,
            openid = current[Users.openid],
            unionid = current[Users.unionid],
            nickname = profile?.nickname ?: current[Users.nickname],
            avatar = profile?.avatarUrl ?: current[Users.avatar],
            gender = profile?.gender ?: current[Users.gender]
        )
        logger.info("[Auth]: 登录时接管门店建档客户 userId={}（原空号 {}）", holderId, currentId)
        return holderId
    }

    /**
     * 已登录用户通过「重新授权手机号」补绑/换绑手机号。
     *
     * 登录时若用户取消了手机号授权（走静默登录），或后续需要更换手机号，
     * 可在「编辑资料」页点「重新授权」拿到 phoneCode 后调用本方法。
     * 与登录链路共用 [resolvePhone] 换取手机号；获取失败返回 null，由路由层提示。
     *
     * 号码重复时不能一律回 409：门店前台可能已经给这位患者建过档（占位 openid），
     * 患者本人永远绑不上自己的号码。规则与登录认领保持一致：
     * 1. 号码属于真实微信账号 → 409，由门店核实；
     * 2. 号码属于门店占位档案，且当前账号是空号 → 身份转移（门店档案接管当前微信身份，
     *    空号删除），并重新签发 token，因为 token 里的 subject 是档案 ID；
     * 3. 号码属于门店占位档案，但当前账号已有业务数据 → 409，提示走门店合并。
     *
     * @return 绑定结果；换取手机号失败或用户不存在时返回 null
     */
    suspend fun bindPhone(userId: Long, phoneCode: String): BindPhoneResult? {
        val phone = resolvePhone(phoneCode) ?: return null
        val result = dbQuery {
            val current = Users.selectAll()
                .where { Users.id eq userId }
                .toList()
                .singleOrNull()
                ?: return@dbQuery null
            val holder = CustomerIdentityService.findByPhone(phone)
            if (holder != null && holder[Users.id] != userId) {
                if (!holder[Users.openid].startsWith(MANUAL_CUSTOMER_OPENID_PREFIX)) {
                    throw PhoneAlreadyBoundException(CustomerIdentityService.PHONE_OWNED_BY_WECHAT)
                }
                if (!CustomerIdentityService.isBlankAccount(userId)) {
                    throw PhoneAlreadyBoundException(CustomerIdentityService.NEED_STORE_MERGE)
                }
                val holderId = CustomerIdentityService.takeOverStoreProfile(
                    holder = holder,
                    currentUserId = userId,
                    openid = current[Users.openid],
                    unionid = current[Users.unionid],
                    nickname = current[Users.nickname],
                    avatar = current[Users.avatar],
                    gender = current[Users.gender]
                )
                BindPhoneResult(
                    phone = phone,
                    userId = holderId,
                    identitySwapped = true,
                    accessToken = UserJwtConfig.generateAccessToken(holderId, current[Users.openid]),
                    refreshToken = UserJwtConfig.generateRefreshToken(holderId)
                )
            } else {
                val encrypted = PhoneCipherService.encrypt(phone)
                Users.update({ Users.id eq userId }) {
                    it[Users.phone] = null
                    it[Users.phoneCipher] = encrypted.ciphertext
                    it[Users.phoneHash] = encrypted.blindIndex
                    it[Users.updatedAt] = LocalDateTime.now()
                }
                BindPhoneResult(phone = phone, userId = userId)
            }
        }
        if (result == null) return null
        if (result.identitySwapped) {
            logger.info("[Auth]: 用户 {} 绑定手机号时接管门店档案，档案 ID 变为 {}", userId, result.userId)
        } else {
            logger.info("[Auth]: 用户 {} 补绑手机号成功", userId)
        }
        return result
    }

    /**
     * code2session：配置齐全走真实接口，否则降级 mock（仅限本地开发）。
     */
    private suspend fun resolveSession(code: String): SessionInfo {
        if (!WechatConfig.miniApp.enabled) {
            // 固定 openid：wx.login 每次的 code 都不同，若拼进 openid 会导致每次登录都新建用户，
            // 演示数据（demo-data.sql）便无法挂到登录后的账号上。本地多人共用同一后端会共享该账号。
            logger.warn("[Auth]: 微信登录未配置，使用固定演示 openid=$MOCK_OPENID（忽略 code=$code）")
            return SessionInfo(openid = MOCK_OPENID, unionid = null)
        }
        val session = try {
            WechatMiniClient.jscode2session(code)
        } catch (e: WechatApiException) {
            // 40029 invalid code / 45011 frequency limit 等都属于用户可重试错误，
            // 日志保留细节，交给路由层返回通用提示
            logger.warn("[Auth]: code2session 失败: ${e.message}")
            throw e
        }
        return SessionInfo(openid = session.openid, unionid = session.unionid)
    }

    /**
     * 手机号换取。失败不阻断登录主流程：登录态以 openid 为准，
     * 手机号可以稍后在「编辑资料」里再补。
     */
    private suspend fun resolvePhone(phoneCode: String?): String? {
        if (phoneCode.isNullOrBlank()) return null
        if (!WechatConfig.miniApp.enabled) return null
        return try {
            WechatMiniClient.getPhoneNumber(phoneCode)
        } catch (e: Exception) {
            if (e is CancellationException) {
                currentCoroutineContext().ensureActive()
            }
            // 登录与重新授权共用：失败返回 null，登录静默降级、重新授权由路由层提示用户重试
            logger.warn("[Auth]: 获取微信手机号失败: ${e.message}")
            null
        }
    }

    private data class SessionInfo(val openid: String, val unionid: String?)

    /**
     * Refresh access token using refresh token.
     */
    suspend fun refreshToken(refreshToken: String): String? {
        val decoded = UserJwtConfig.verifyToken(refreshToken.replace("Bearer ", ""))
            ?: return null

        // Verify it's actually a refresh token
        if (decoded.getClaim("type").asString() != "refresh") return null

        val userId = decoded.subject.toLong()
        // Get openid from user record since refresh token doesn't contain it
        val openid = dbQuery {
            Users.selectAll()
                .where { Users.id eq userId }
                .toList()
                .singleOrNull()
                ?.get(Users.openid)
        } ?: return null

        return UserJwtConfig.generateAccessToken(userId, openid)
    }
}

data class WechatLoginResponse(
    val userId: Long,
    val openid: String,
    val accessToken: String,
    val refreshToken: String,
    val isNewUser: Boolean,
    /** 本次登录解密得到的手机号（未授权/换取失败时为 null），回带给前端同步全局态 */
    val phone: String? = null
)

/** 账户已注销（status=0）后再次尝试登录时抛出，路由层映射为 403「账号已注销」。 */
class AccountDeletedException : RuntimeException("账号已注销，无法登录")

/**
 * 手机号已归属其他客户档案。
 *
 * 门店建档档案的认领只允许「占位 openid + 当前账号是空号」的场景；其余情况说明号码归属
 * 存在真实冲突，必须由门店核实后处理，不能让本次登录悄悄接管或另建重复客户。
 */
class PhoneAlreadyBoundException(
    message: String = "该手机号已绑定其他微信账号，请联系门店处理"
) : RuntimeException(message)

/**
 * bind-phone 结果。
 *
 * [identitySwapped] 为 true 表示命中了门店档案并完成了身份转移：保留的档案是 [userId]，
 * 本地登录态里的旧账号已删除，前端必须用 [accessToken]/[refreshToken] 替换后再继续请求。
 */
data class BindPhoneResult(
    val phone: String,
    val userId: Long,
    val identitySwapped: Boolean = false,
    val accessToken: String? = null,
    val refreshToken: String? = null
)
