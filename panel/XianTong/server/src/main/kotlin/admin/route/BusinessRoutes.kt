package com.dentalclinic.admin.route

import com.dentalclinic.admin.auth.adminPrincipal
import com.dentalclinic.admin.auth.authenticated
import com.dentalclinic.admin.auth.clinicScope
import com.dentalclinic.admin.auth.requirePermission
import com.dentalclinic.admin.dto.response.*
import com.dentalclinic.admin.service.*
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.admin.util.ok
import com.dentalclinic.common.security.CheckinCodeService
import io.ktor.server.request.*
import io.ktor.server.routing.*

// ==================== 门诊管理 ====================

fun Route.clinicRoutes(clinicService: ClinicService, checkinCodeService: CheckinCodeService) {
    route("/clinics") {
        authenticated {
            requirePermission("clinic:list") {
                get {
                    val data = clinicService.listClinics(call.clinicScope())
                    call.ok(data)
                }
            }
            // 取门店到店签到码（HMAC 签名，确定性输出，可重复打印）
            requirePermission("clinic:list") {
                get("/{id}/checkin-code") {
                    val id = call.parameters["id"]?.toLongOrNull()
                        ?: throw ValidationException("无效的ID")
                    val clinic = clinicService.getClinic(id, call.clinicScope())
                    val code = checkinCodeService.issue(id)
                    call.ok(
                        ClinicCheckinCodeResponse(
                            clinicId = id,
                            name = clinic.name,
                            code = code
                        )
                    )
                }
            }
            requirePermission("clinic:create") {
                post {
                    val req = call.receive<ClinicRequest>()
                    val id = clinicService.createClinic(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "创建成功")
                }
            }
            requirePermission("clinic:update") {
                put("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<ClinicRequest>()
                    clinicService.updateClinic(id, req, call.clinicScope())
                    call.ok<Unit>(message = "更新成功")
                }
            }
            requirePermission("clinic:delete") {
                delete("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    clinicService.deleteClinic(id, call.clinicScope())
                    call.ok<Unit>(message = "删除成功")
                }
            }
        }
    }
}

// ==================== 科室管理 ====================

fun Route.departmentRoutes(departmentService: DepartmentService) {
    route("/departments") {
        authenticated {
            requirePermission("department:list") {
                get {
                    val cid = call.request.queryParameters["clinicId"]?.toLongOrNull()
                    val data = departmentService.listDepartments(cid, call.clinicScope())
                    call.ok(data)
                }
            }
            requirePermission("department:create") {
                post {
                    val req = call.receive<DepartmentRequest>()
                    val id = departmentService.createDepartment(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "创建成功")
                }
            }
            requirePermission("department:update") {
                put("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<DepartmentRequest>()
                    departmentService.updateDepartment(id, req, call.clinicScope())
                    call.ok<Unit>(message = "更新成功")
                }
            }
            requirePermission("department:delete") {
                delete("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    departmentService.deleteDepartment(id, call.clinicScope())
                    call.ok<Unit>(message = "删除成功")
                }
            }
        }
    }
}

// ==================== 医生管理 ====================

fun Route.doctorRoutes(doctorService: DoctorService) {
    route("/doctors") {
        authenticated {
            requirePermission("doctor:list") {
                get {
                    val data = doctorService.listDoctors(call.clinicScope())
                    call.ok(data)
                }
            }
            requirePermission("doctor:create") {
                post {
                    val req = call.receive<DoctorRequest>()
                    val id = doctorService.createDoctor(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "创建成功")
                }
            }
            requirePermission("doctor:update") {
                put("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<DoctorRequest>()
                    doctorService.updateDoctor(id, req, call.clinicScope())
                    call.ok<Unit>(message = "更新成功")
                }
            }
            requirePermission("doctor:delete") {
                delete("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    doctorService.deleteDoctor(id, call.clinicScope())
                    call.ok<Unit>(message = "删除成功")
                }
            }
        }
    }
}

// ==================== 排班管理 ====================

fun Route.scheduleRoutes(scheduleService: ScheduleService) {
    route("/schedules") {
        authenticated {
            requirePermission("doctor:list") {
                get("/overview") {
                    val data = scheduleService.listScheduleOverview(call.clinicScope())
                    call.ok(data)
                }
            }
            requirePermission("doctor:list") {
                get {
                    val did = call.request.queryParameters["doctorId"]?.toLongOrNull()
                        ?: throw ValidationException("缺少医生ID")
                    val data = scheduleService.listSchedules(did, call.clinicScope())
                    call.ok(data)
                }
            }
            requirePermission("doctor:update") {
                post {
                    val req = call.receive<ScheduleRequest>()
                    val id = scheduleService.createSchedule(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "创建成功")
                }
            }
            requirePermission("doctor:update") {
                post("/batch") {
                    val req = call.receive<ScheduleBatchRequest>()
                    val ids = scheduleService.createSchedules(req, call.clinicScope())
                    // 返回纯数组，避免 Map 混类型值触发序列化推断问题
                    call.ok(ids, "创建成功")
                }
            }
            requirePermission("doctor:update") {
                put("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<ScheduleRequest>()
                    scheduleService.updateSchedule(id, req, call.clinicScope())
                    call.ok<Unit>(message = "更新成功")
                }
            }
            requirePermission("doctor:update") {
                delete("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    scheduleService.deleteSchedule(id, call.clinicScope())
                    call.ok<Unit>(message = "删除成功")
                }
            }
        }
    }
}

// ==================== 预约管理 ====================

fun Route.appointmentAdminRoutes(appointmentService: AppointmentAdminService) {
    route("/appointments") {
        authenticated {
            requirePermission("appointment:list") {
                get {
                    val status = call.request.queryParameters["status"]
                    val clinicId = call.request.queryParameters["clinicId"]?.toLongOrNull()
                    val doctorId = call.request.queryParameters["doctorId"]?.toLongOrNull()
                    // userId：供「录入消费」弹窗按所选客户联动其预约列表
                    val userId = call.request.queryParameters["userId"]?.toLongOrNull()
                    // dateFrom/dateTo：按就诊日期过滤（yyyy-MM-dd），时间轴看板按天查询时两者传同一天
                    val dateFrom = call.request.queryParameters["dateFrom"]
                    val dateTo = call.request.queryParameters["dateTo"]
                    // 分页参数保持可选：不传则返回全量，下拉选择器依赖这一行为一次拿全
                    val page = call.request.queryParameters["page"]?.toIntOrNull()
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull()
                    val data = appointmentService.listAppointments(
                        status = status,
                        clinicId = clinicId,
                        doctorId = doctorId,
                        userId = userId,
                        dateFrom = dateFrom,
                        dateTo = dateTo,
                        scope = call.clinicScope(),
                        page = page?.coerceAtLeast(1),
                        pageSize = pageSize?.coerceIn(1, 100)
                    )
                    call.ok(data)
                }
            }

            // POST /api/admin/appointments - 代客预约（前台/客服替客户下单，默认 confirmed）
            requirePermission("appointment:create") {
                post {
                    val req = call.receive<AdminCreateAppointmentRequest>()
                    val id = appointmentService.createAppointment(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "代客预约成功")
                }
            }

            requirePermission("appointment:update") {
                put("/{id}/status") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<AppointmentStatusRequest>()
                    appointmentService.updateStatus(id, req, call.adminPrincipal().userId, call.clinicScope())
                    call.ok<Unit>(message = "状态更新成功")
                }
            }

            requirePermission("appointment:update") {
                put("/{id}/cancel") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<Map<String, String?>>()
                    appointmentService.cancelAppointment(
                        id,
                        req["reason"],
                        call.adminPrincipal().userId,
                        call.clinicScope()
                    )
                    call.ok<Unit>(message = "预约已取消")
                }
            }

            requirePermission("appointment:update") {
                put("/{id}/cancel-request/approve") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    appointmentService.approveCancelRequest(id, call.adminPrincipal().userId, call.clinicScope())
                    call.ok<Unit>(message = "已同意取消申请")
                }
            }

            requirePermission("appointment:update") {
                put("/{id}/cancel-request/reject") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    appointmentService.rejectCancelRequest(id, call.adminPrincipal().userId, call.clinicScope())
                    call.ok<Unit>(message = "已驳回取消申请")
                }
            }

            // PUT /api/admin/appointments/{id}/confirm - 确认预约（仅 pending 可确认）
            requirePermission("appointment:update") {
                put("/{id}/confirm") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    appointmentService.confirmAppointment(id, call.clinicScope())
                    call.ok<Unit>(message = "预约已确认")
                }
            }

            // PUT /api/admin/appointments/{id}/reject - 拒绝预约（仅 pending 可拒绝，需填原因）
            requirePermission("appointment:update") {
                put("/{id}/reject") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<Map<String, String?>>()
                    val reason = req["reason"]?.trim().orEmpty()
                    if (reason.isEmpty()) throw ValidationException("请填写拒绝原因")
                    appointmentService.rejectAppointment(id, reason, call.clinicScope())
                    call.ok<Unit>(message = "预约已拒绝")
                }
            }

            // GET /api/admin/appointments/{id} - 查看预约详情（含病历）
            requirePermission("appointment:view") {
                get("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val response = appointmentService.getAppointmentDetail(id, call.clinicScope())
                    call.ok(response)
                }
            }

            // PUT /api/admin/appointments/{id}/medical-record - 编辑病历摘要
            requirePermission("appointment:update") {
                put("/{id}/medical-record") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的ID")
                    val req = call.receive<MedicalRecordUpdateRequest>()
                    appointmentService.updateMedicalRecord(id, req, call.clinicScope())
                    call.ok<Unit>(message = "病历更新成功")
                }
            }
        }
    }
}

// ==================== 客户管理 ====================

fun Route.customerRoutes(customerService: CustomerService) {
    route("/customers") {
        authenticated {
            requirePermission("customer:list") {
                get {
                    val keyword = call.request.queryParameters["keyword"]
                    val clinicId = call.request.queryParameters["clinicId"]?.toLongOrNull()
                    val tagId = call.request.queryParameters["tagId"]?.toLongOrNull()
                    val memberLevel = call.request.queryParameters["memberLevel"]?.toIntOrNull()
                    val startDate = call.request.queryParameters["startDate"]
                    val endDate = call.request.queryParameters["endDate"]
                    // 分页参数保持可选：不传则返回全量，「录入消费」弹窗的客户下拉依赖这一行为
                    val page = call.request.queryParameters["page"]?.toIntOrNull()
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull()
                    // 状态筛选：默认 1（只看正常客户），传 0 查已删除档案
                    val status = call.request.queryParameters["status"]?.toIntOrNull() ?: 1
                    val data = customerService.listCustomers(
                        keyword = keyword,
                        clinicId = clinicId,
                        scope = call.clinicScope(),
                        page = page?.coerceAtLeast(1),
                        pageSize = pageSize?.coerceIn(1, 100),
                        tagId = tagId,
                        memberLevel = memberLevel,
                        startDate = startDate,
                        endDate = endDate,
                        status = status
                    )
                    call.ok(data)
                }
            }

            // 门店前台为到店客户建档：客户可能没有微信身份，openid 由服务端占位。
            // 复用「更新客户信息」权限：RBAC 校验的权限固化在登录签发的 JWT 里，
            // 若为此单独新增权限码，升级后所有角色（含超级管理员）都必须重新登录才能建档，
            // 各门店自定义角色还会一直 403 —— 建档与调整同属维护客户档案，复用同一权限。
            requirePermission("customer:update") {
                post {
                    val req = call.receive<CreateCustomerRequest>()
                    val id = customerService.createCustomer(req, call.clinicScope())
                    call.ok(mapOf("id" to id), "客户建档成功")
                }
            }

            requirePermission("customer:view") {
                get("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val data = customerService.getCustomerDetail(id, call.clinicScope())
                    call.ok(data)
                }
            }

            requirePermission("customer:update") {
                put("/{id}/wallet") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<WalletAdjustRequest>()
                    // 资金调整必须留痕：reason 落入 wallet_transaction，operator 记录是谁调的
                    val principal = call.adminPrincipal()
                    val result =
                        customerService.adjustWallet(id, req.amount, req.reason, principal.username, call.clinicScope())
                    call.ok(result, "余额调整成功")
                }
            }

            requirePermission("customer:update") {
                put("/{id}/level") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<LevelAdjustRequest>()
                    customerService.adjustLevel(id, req.levelCode, req.reason, call.clinicScope())
                    call.ok<Unit>(message = "会员等级调整成功")
                }
            }

            requirePermission("customer:update") {
                put("/{id}/points") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<PointsAdjustRequest>()
                    val principal = call.adminPrincipal()
                    customerService.adjustPoints(id, req, principal.username, call.clinicScope())
                    call.ok<Unit>(message = "积分调整成功")
                }
            }

            // P2-18: 更新客户备注
            requirePermission("customer:update") {
                put("/{id}/remark") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<RemarkUpdateRequest>()
                    customerService.updateRemark(id, req.remark, call.clinicScope())
                    call.ok<Unit>(message = "备注更新成功")
                }
            }

            // 客户资料编辑：姓名/性别/年龄/手机号/备注/标签
            requirePermission("customer:update") {
                put("/{id}/profile") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<UpdateCustomerRequest>()
                    customerService.updateProfile(id, req, call.clinicScope())
                    call.ok<Unit>(message = "客户资料已更新")
                }
            }

            // 合并客户档案：手机号重复且两份档案都有业务数据时的兜底，不可撤销
            requirePermission("customer:update") {
                post("/{id}/merge") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val req = call.receive<MergeCustomerRequest>()
                    val sourceId = req.sourceId ?: throw ValidationException("请选择被合并的客户")
                    customerService.mergeCustomers(
                        targetId = id,
                        sourceId = sourceId,
                        reason = req.reason,
                        operatorName = call.adminPrincipal().username,
                        scope = call.clinicScope()
                    )
                    call.ok<Unit>(message = "客户档案已合并")
                }
            }

            // 删除客户：空档案物理删除，有业务痕迹的逻辑删除（历史流水保留）
            requirePermission("customer:delete") {
                delete("/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw ValidationException("无效的客户ID")
                    val archived = customerService.deleteCustomer(id, call.clinicScope())
                    call.ok(
                        mapOf("archived" to archived),
                        if (archived) "客户已删除，历史消费与资金流水保留" else "空档案已彻底删除"
                    )
                }
            }
        }
    }
}
