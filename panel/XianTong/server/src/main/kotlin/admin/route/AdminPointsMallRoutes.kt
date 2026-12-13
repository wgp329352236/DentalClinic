package com.dentalclinic.admin.route

import com.dentalclinic.admin.auth.AdminPrincipalKey
import com.dentalclinic.admin.auth.authenticated
import com.dentalclinic.admin.auth.requirePermission
import com.dentalclinic.admin.dto.response.ApiResponse
import com.dentalclinic.admin.service.AdminPointsMallService
import com.dentalclinic.admin.service.SaveGoodsRequest
import com.dentalclinic.admin.util.ValidationException
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable

/**
 * 管理端积分商城路由：商品配置（P2）+ 核销台（P1-9）。
 */
fun Route.adminPointsMallRoutes(adminPointsMallService: AdminPointsMallService) {
    route("/points-mall") {
        // 必须显式包 authenticated{}：本路由不在 clinicRoutes 等已鉴权路由块内，
        // 缺了它 JwtAuthInterceptor 不生效，AdminPrincipalKey 取不到值，接口恒返回 401。
        //
        // 商品维护复用积分权限 points:view / points:manage：权限校验读的是登录时签发的
        // JWT 快照，新增权限码会让所有旧 token 直接 403，运营升级后还得先重新登录才能用。
        authenticated {
            // 商品列表（含下架）
            requirePermission("points:view") {
                get("/goods") {
                    val keyword = call.request.queryParameters["keyword"]
                    val status = call.request.queryParameters["status"]?.toIntOrNull()
                    call.respond(ApiResponse.ok(adminPointsMallService.listGoods(keyword, status)))
                }
            }

            // 新增商品
            requirePermission("points:manage") {
                post("/goods") {
                    val request = call.receive<SaveGoodsRequest>()
                    val id = adminPointsMallService.createGoods(request)
                    call.respond(ApiResponse.ok(mapOf("id" to id), "创建成功"))
                }
            }

            // 编辑商品
            requirePermission("points:manage") {
                put("/goods/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull()
                        ?: throw ValidationException("无效的商品ID")
                    adminPointsMallService.updateGoods(id, call.receive<SaveGoodsRequest>())
                    call.respond(ApiResponse.ok<Unit>(message = "更新成功"))
                }
            }

            // 快捷上下架
            requirePermission("points:manage") {
                put("/goods/{id}/status") {
                    val id = call.parameters["id"]?.toLongOrNull()
                        ?: throw ValidationException("无效的商品ID")
                    val request = call.receive<UpdateGoodsStatusRequest>()
                    adminPointsMallService.updateGoodsStatus(id, request.status)
                    call.respond(ApiResponse.ok<Unit>(message = "操作成功"))
                }
            }

            // 删除商品（已被兑换订单引用时 409）
            requirePermission("points:manage") {
                delete("/goods/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull()
                        ?: throw ValidationException("无效的商品ID")
                    adminPointsMallService.deleteGoods(id)
                    call.respond(ApiResponse.ok<Unit>(message = "删除成功"))
                }
            }

            // 查询待核销订单列表
            requirePermission("points_mall:redeem") {
                get("/pending-orders") {
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 20

                    val response = adminPointsMallService.listPendingOrders(page, pageSize)
                    call.respond(ApiResponse.ok(response))
                }
            }

            // 核销兑换订单
            requirePermission("points_mall:redeem") {
                post("/redeem") {
                    val request = call.receive<RedeemRequest>()
                    val principal = call.attributes[AdminPrincipalKey]
                    val operatorName = principal.username

                    val result = adminPointsMallService.redeemOrder(request.redeemCode, operatorName)
                    call.respond(ApiResponse.ok(result, "核销成功"))
                }
            }
        }
    }
}

@Serializable
data class RedeemRequest(val redeemCode: String)

@Serializable
data class UpdateGoodsStatusRequest(val status: Int)
