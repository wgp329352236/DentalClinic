package com.dentalclinic.user.route

import com.dentalclinic.admin.dto.response.ApiResponse
import com.dentalclinic.common.wx.WechatMiniClient
import com.dentalclinic.user.service.ReferralService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

private val logger = LoggerFactory.getLogger("PublicReferralRoutes")

/** 推荐码白名单：仅字母数字与下划线短横线，避免任意字符串触发微信接口调用 */
private val REFERRAL_CODE_PATTERN = Regex("^[A-Za-z0-9_-]{1,32}$")

/** 微信 URL Link 有效期 30 天，缓存 25 天留出重建余量 */
private const val URL_LINK_SUCCESS_TTL_MILLIS = 25L * 24 * 60 * 60 * 1000

/**
 * 失败结果缓存 10 分钟。
 *
 * 当前小程序为个人主体未认证时微信固定返回 85407/85412，若不缓存，
 * 每次打开邀请页都会多打一次微信接口（约 500ms）并刷日志；缓存后仅在
 * 资质补齐或微信侧恢复时才重新探测。
 */
private const val URL_LINK_FAILURE_TTL_MILLIS = 10L * 60 * 1000

/** 邀请进入的小程序页面，落地后由 app.ts 读取 query.ref 暂存推荐码 */
private const val TARGET_PAGE = "pages/index/index"

private data class CachedUrlLink(val url: String?, val expireAtMillis: Long)

/** 进程内缓存：微信 URL Link 接口有每日配额，同一推荐码只应生成一次。 */
private object UrlLinkCache {
    private val store = ConcurrentHashMap<String, CachedUrlLink>()

    fun get(code: String): CachedUrlLink? =
        store[code]?.takeIf { System.currentTimeMillis() < it.expireAtMillis }

    fun putSuccess(code: String, url: String) {
        store[code] = CachedUrlLink(url, System.currentTimeMillis() + URL_LINK_SUCCESS_TTL_MILLIS)
    }

    fun putFailure(code: String) {
        store[code] = CachedUrlLink(null, System.currentTimeMillis() + URL_LINK_FAILURE_TTL_MILLIS)
    }
}

/**
 * 邀请落地页专用公开路由（免登录）。
 *
 * 好友点开分享链接时尚未登录，不能用 userAuthenticated 包裹；
 * 这里只做「推荐码 → 微信 URL Link」的换取，不返回任何用户隐私数据。
 */
fun Application.publicReferralRoutes(referralService: ReferralService) {
    val linkMutex = Mutex()

    routing {
        route("/api/v1/public/referral") {
            /**
             * 取「打开小程序」链接。
             * GET /api/v1/public/referral/wechat-link?code=REF123
             *
             * 成功返回 urlLink（微信内点击直达小程序并带上 ref）；
             * 微信侧不可用（小程序未发布、凭证缺失、配额耗尽）时 available=false，
             * 落地页据此降级为「复制邀请码」引导，不影响主流程。
             */
            get("/wechat-link") {
                val code = call.request.queryParameters["code"]?.trim().orEmpty()
                if (!REFERRAL_CODE_PATTERN.matches(code)) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiResponse<ReferralWechatLinkResponse>(code = 400, message = "推荐码不合法")
                    )
                    return@get
                }
                if (!referralService.referralCodeExists(code)) {
                    call.respond(
                        HttpStatusCode.NotFound,
                        ApiResponse<ReferralWechatLinkResponse>(code = 404, message = "推荐码不存在")
                    )
                    return@get
                }

                // 缓存命中（含失败结果）直接复用，避免重复消耗微信配额
                val cached = UrlLinkCache.get(code)
                val urlLink = if (cached != null) {
                    cached.url
                } else {
                    linkMutex.withLock {
                        // 二次检查：等锁期间可能已被其他请求写入
                        UrlLinkCache.get(code)?.let { it.url } ?: generateAndCache(code)
                    }
                }

                if (urlLink == null) {
                    logger.warn("[Referral]: 微信 URL Link 不可用 code={}，落地页降级为复制邀请码", code)
                }
                call.respond(
                    ApiResponse(
                        code = 0,
                        message = "success",
                        data = ReferralWechatLinkResponse(urlLink = urlLink, available = urlLink != null)
                    )
                )
            }
        }
    }
}

@Serializable
data class ReferralWechatLinkResponse(
    val urlLink: String? = null,
    val available: Boolean = false
)

/** 调用微信生成 URL Link 并写入缓存（成功/失败都缓存），须在 linkMutex 内调用。 */
private suspend fun generateAndCache(code: String): String? {
    val generated = WechatMiniClient.generateUrlLink(page = TARGET_PAGE, query = "ref=$code")
    if (generated != null) UrlLinkCache.putSuccess(code, generated) else UrlLinkCache.putFailure(code)
    return generated
}
