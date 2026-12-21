package com.dentalclinic.user.route

import com.dentalclinic.admin.dto.response.ApiResponse
import com.dentalclinic.common.config.GlobalConfig.appConfig
import com.dentalclinic.user.auth.userAuthenticated
import com.dentalclinic.user.auth.userId
import com.dentalclinic.user.service.ReferralQrCodeResponse
import com.dentalclinic.user.service.ReferralResult
import com.dentalclinic.user.service.ReferralService
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("UserReferralRoutes")

/**
 * User referral routes (protected by JWT).
 */
fun Application.userReferralRoutes(referralService: ReferralService) {
    // 分享落地页域名外置到配置，避免把 example.com 占位地址硬编码在源码里随包上线。
    // 未配置时仍回落到占位值，以保持响应字段结构不变（小程序端不会因 shareLink 消失而报错），
    // 但启动即告警，把这个「上线前必须改」的项从代码注释里提到日志里。
    val placeholderShareBase = "https://example.com/register"
    val shareBaseUrl = appConfig.propertyOrNull("referral.shareBaseUrl")
        ?.getString()?.trim()?.trimEnd('/')
        ?.takeIf { it.isNotEmpty() }
        ?: placeholderShareBase
    if (shareBaseUrl == placeholderShareBase) {
        logger.warn(
            "[Referral]: 未配置 referral.shareBaseUrl，分享链接仍指向占位域名 $placeholderShareBase，上线前必须替换"
        )
    }

    routing {
        route("/api/v1/referral") {
            userAuthenticated {
                /**
                 * Get user's referral code.
                 * GET /api/v1/referral/code
                 */
                get("/code") {
                    val userId = call.userId()
                    val code = referralService.getReferralCode(userId)
                    call.respond(
                        ApiResponse(
                            code = 0,
                            message = "success",
                            // 参数名与小程序码 scene（ref=xxx）、小程序 app.ts 的 pendingReferralCode 保持一致，
                            // 否则好友从链接进入后推荐码会在小程序侧被丢弃。
                            data = mapOf("referralCode" to code, "shareLink" to "$shareBaseUrl?ref=$code")
                        )
                    )
                }

                /**
                 * Get referral QR code (P2-16).
                 * GET /api/v1/referral/qrcode
                 */
                get("/qrcode") {
                    val userId = call.userId()
                    val code = referralService.getReferralCode(userId)
                    val payload = "ref=$code"

                    // 始终返回 JSON：成功带 data URI，失败给出可降级提示，
                    // 不再出现「成功返回 PNG、失败返回 JSON」导致前端解析不一致。
                    val qrImage = com.dentalclinic.common.wx.WechatMiniClient.getWxaCodeUnlimit(
                        scene = payload,
                        page = "pages/index/index"
                    )
                    val data = if (qrImage != null) {
                        // getwxacodeunlimit 当前实际返回 JPEG；不能把二进制统一声明成 PNG，
                        // 否则部分小程序基础库/预览环境会判定图片格式不合法而无法渲染。
                        val mimeType = when {
                            qrImage.size >= 3 &&
                                    qrImage[0] == 0xFF.toByte() &&
                                    qrImage[1] == 0xD8.toByte() &&
                                    qrImage[2] == 0xFF.toByte() -> "image/jpeg"

                            qrImage.size >= 8 &&
                                    qrImage[0] == 0x89.toByte() &&
                                    qrImage[1] == 0x50.toByte() &&
                                    qrImage[2] == 0x4E.toByte() &&
                                    qrImage[3] == 0x47.toByte() -> "image/png"

                            else -> "image/jpeg"
                        }
                        ReferralQrCodeResponse(
                            available = true,
                            payload = payload,
                            qrcodeImageBase64 = "data:$mimeType;base64," +
                                    java.util.Base64.getEncoder().encodeToString(qrImage)
                        )
                    } else {
                        ReferralQrCodeResponse(
                            available = false,
                            payload = payload,
                            message = "当前环境无法生成小程序码，请使用分享按钮邀请好友"
                        )
                    }
                    call.respond(ApiResponse(code = 0, message = "success", data = data))
                }

                /**
                 * Get referral records (people referred by user).
                 * GET /api/v1/referral/records?page=1&pageSize=20
                 */
                get("/records") {
                    val userId = call.userId()
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 20

                    val response = referralService.getReferralRecords(userId, page, pageSize)
                    // 直接返回具名响应体：mapOf 会被推断为 Map<String, Any>，kotlinx 无对应序列化器
                    call.respond(ApiResponse(code = 0, message = "success", data = response))
                }

                /**
                 * Register with referral code (called during user registration).
                 * POST /api/v1/referral/register
                 */
                post("/register") {
                    val userId = call.userId()

                    try {
                        val request = call.receive<RegisterWithReferralRequest>()
                        when (val result = referralService.registerWithReferral(userId, request.referralCode)) {
                            is ReferralResult.Success -> {
                                call.respond(ApiResponse<Unit>(code = 0, message = "推荐关系绑定成功"))
                            }

                            is ReferralResult.Error -> {
                                call.respond(ApiResponse<Unit>(code = 400, message = result.message))
                            }
                        }
                    } catch (e: Exception) {
                        // 业务错误已由 ReferralResult.Error 走 400 分支，落到这里的只能是底层异常
                        val (code, message) = translateApiError(
                            logger, "[Referral]: 用户 $userId 绑定推荐关系", "绑定失败，请稍后重试", e
                        )
                        call.respond(ApiResponse<Unit>(code = code, message = message))
                    }
                }
            }
        }
    }
}

@Serializable
data class RegisterWithReferralRequest(val referralCode: String)
