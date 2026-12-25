package com.dentalclinic.admin.dto.response

import kotlinx.serialization.Serializable

// ==================== 基础数据 Response ====================

@Serializable
data class ClinicResponse(
    val id: Long, val name: String, val address: String, val phone: String,
    val openTime: String, val closeTime: String,
    val businessDays: String,
    val latitude: Double?, val longitude: Double?,
    val description: String?, val coverImage: String?,
    val status: Int, val sortOrder: Int
)

// 门店签到码（必须用具名 DTO：mapOf 混存 Long/String 会推断出不可序列化的交叉类型）
@Serializable
data class ClinicCheckinCodeResponse(
    val clinicId: Long, val name: String, val code: String
)

@Serializable
data class DepartmentResponse(
    val id: Long, val clinicId: Long, val deptName: String, val description: String?
)

@Serializable
data class DoctorResponse(
    val id: Long, val name: String, val title: String?, val specialties: String?,
    val introduction: String?, val avatar: String?, val clinicIds: List<Long>
)

@Serializable
data class ScheduleResponse(
    val id: Long, val doctorId: Long, val dayOfWeek: Int,
    val startTime: String, val endTime: String,
    val maxAppointments: Int, val slotDuration: Int, val isEnabled: Int
)

// ==================== 基础数据 Request ====================

@Serializable
data class ClinicRequest(
    val name: String, val address: String, val phone: String,
    val openTime: String, val closeTime: String,
    val businessDays: String = "1,2,3,4,5,6,7",
    val description: String? = null, val coverImage: String? = null,
    val latitude: Double? = null, val longitude: Double? = null,
    val status: Int = 1, val sortOrder: Int = 0
)

@Serializable
data class DepartmentRequest(val clinicId: Long, val name: String, val description: String? = null)

@Serializable
data class DoctorRequest(
    val name: String, val title: String, val specialties: String,
    val introduction: String? = null, val avatar: String? = null,
    val clinicIds: List<Long> = emptyList(),
    val status: Int = 1 // 1=在职 0=离职
)

@Serializable
data class ScheduleRequest(
    val doctorId: Long, val dayOfWeek: Int,
    val startTime: String, val endTime: String,
    val maxAppointments: Int = 1,
    val slotDuration: Int = 30
)

/** 批量排班：一次为多个星期写入同一时间段 */
@Serializable
data class ScheduleBatchRequest(
    val doctorId: Long, val days: List<Int> = emptyList(),
    val startTime: String, val endTime: String,
    val maxAppointments: Int = 1,
    val slotDuration: Int = 30
)

/** 医生排班总览：医生信息 + 该医生全部排班（无排班时 schedules 为空数组） */
@Serializable
data class DoctorScheduleOverview(
    val doctorId: Long, val name: String, val title: String?, val specialties: String?,
    val avatar: String?, val schedules: List<ScheduleResponse>,
    val clinicIds: List<Long> = emptyList()
)

// ==================== 预约管理 ====================

@Serializable
data class AppointmentAdminResponse(
    val id: Long,
    val userId: Long,
    val userName: String?,
    val userPhone: String?,
    val clinicId: Long,
    val clinicName: String,
    val doctorId: Long,
    val doctorName: String,
    val departmentId: Long?,
    val departmentName: String?,
    val appointmentDate: String,
    val startTime: String,
    val endTime: String?,
    val status: String,
    val remark: String?,
    val cancelReason: String? = null,
    val cancelledBy: Long? = null,
    val cancelledAt: String? = null,
    val cancelRequestStatus: String? = null,
    val cancelRequestReason: String? = null,
    val cancelRequestedAt: String? = null,
    val cancelReviewedBy: Long? = null,
    val cancelReviewedAt: String? = null,
    val createdAt: String
)

@Serializable
data class AppointmentStatusRequest(
    val status: String,
    val remark: String? = null,
    val cancelReason: String? = null
)

/**
 * 管理端代客预约请求（前台/客服替客户下单）。
 * 不经过 C 端爽约黑名单，初始状态直接为 confirmed（到院仍需正常签到流转）。
 */
@Serializable
data class AdminCreateAppointmentRequest(
    val userId: Long,
    val clinicId: Long,
    val doctorId: Long,
    val departmentId: Long? = null,
    /** yyyy-MM-dd */
    val appointmentDate: String,
    /** HH:mm，必须落在医生当天启用排班的某个时段内 */
    val startTime: String,
    val remark: String? = null
)

@Serializable
data class AppointmentDetailResponse(
    val appointment: AppointmentDetailDto,
    val consumption: ConsumptionSummaryDto
)

@Serializable
data class AppointmentDetailDto(
    val id: Long,
    val userId: Long,
    val userName: String?,
    val userPhone: String?,
    val clinicId: Long,
    val clinicName: String?,
    val doctorId: Long,
    val doctorName: String?,
    val departmentId: Long?,
    val departmentName: String?,
    val appointmentDate: String,
    val startTime: String,
    val endTime: String?,
    val status: String,
    val diagnosis: String?,
    val treatmentPlan: String?,
    val remark: String?,
    val cancelReason: String? = null,
    val cancelledBy: Long? = null,
    val cancelledAt: String? = null,
    val cancelRequestStatus: String? = null,
    val cancelRequestReason: String? = null,
    val cancelRequestedAt: String? = null,
    val cancelReviewedBy: Long? = null,
    val cancelReviewedByName: String? = null,
    val cancelReviewedAt: String? = null,
    val arrivedAt: String?,
    val completedAt: String?,
    val createdAt: String
)

@Serializable
data class ConsumptionSummaryDto(
    val totalAmount: Double,
    val recordCount: Int
)

@Serializable
data class MedicalRecordUpdateRequest(
    /** 前端未填写时不会发送该键，必须给默认值，否则反序列化抛 MissingField 并回 400 */
    val diagnosis: String? = null,
    val treatmentPlan: String? = null
)

// ==================== 客户管理 ====================

@Serializable
data class CustomerResponse(
    val id: Long,
    val phone: String?,
    val nickname: String?,
    val realName: String?,
    val gender: Int?,
    val age: Int?,
    val birthDate: String? = null,
    val avatar: String?,
    val balance: Double,
    val bonusBalance: Double,
    val memberLevel: Int?,
    val levelName: String?,
    val totalConsumption: Double,
    val tags: List<CustomerTagDto> = emptyList(),
    /** 1=正常，0=已删除（逻辑删除，仅保留历史流水） */
    val status: Int = 1,
    val createdAt: String
)

@Serializable
data class AppointmentListResponse(
    val list: List<AppointmentAdminResponse>,
    val total: Long,
    /** 当前页码；为 null 表示本次返回的是全量（未传分页参数） */
    val page: Int? = null,
    val pageSize: Int? = null
)

@Serializable
data class CustomerListResponse(
    val list: List<CustomerResponse>,
    val total: Long,
    /** 当前页码；为 null 表示本次返回的是全量（未传分页参数） */
    val page: Int? = null,
    val pageSize: Int? = null
)

@Serializable
data class CustomerDetailResponse(
    val user: CustomerInfoDto,
    val wallet: CustomerWalletDto,
    val memberLevel: CustomerLevelDto,
    val summary: CustomerProfileSummaryDto,
    val appointments: List<CustomerProfileAppointmentDto> = emptyList(),
    val consumptions: List<CustomerProfileConsumptionDto> = emptyList(),
    val pointsRecords: List<CustomerProfilePointsRecordDto> = emptyList()
)

/** 客户完整画像摘要：口径与客户列表、营收看板保持一致。 */
@Serializable
data class CustomerProfileSummaryDto(
    val totalConsumption: Double,
    val totalPaidAmount: Double,
    val consumptionCount: Int,
    val appointmentTotal: Int,
    val appointmentCompleted: Int,
    val appointmentCancelled: Int,
    val pointsBalance: Int,
    val recentVisitAt: String? = null,
    val recentConsumptionAt: String? = null
)

@Serializable
data class CustomerProfileAppointmentDto(
    val id: Long,
    val appointmentDate: String,
    val startTime: String,
    val endTime: String?,
    val clinicName: String,
    val doctorName: String,
    val departmentName: String?,
    val status: String,
    val remark: String?,
    val createdAt: String
)

@Serializable
data class CustomerProfileConsumptionDto(
    val id: Long,
    val clinicName: String,
    val amount: Double,
    val payAmount: Double,
    val couponDeduct: Double,
    val pointsEarned: Int,
    val status: String,
    val paymentStatus: String,
    val description: String?,
    val createdAt: String
)

@Serializable
data class CustomerProfilePointsRecordDto(
    val id: Long,
    val changeAmount: Int,
    val balanceAfter: Int,
    val sourceType: String,
    val description: String?,
    val expiresAt: String,
    val createdAt: String
)

@Serializable
data class CustomerInfoDto(
    val id: Long,
    val phone: String?,
    val nickname: String?,
    val realName: String?,
    val gender: Int?,
    val age: Int?,
    val birthDate: String? = null,
    val avatar: String?,
    /** 关联门店（客户与门店的业务关系），按最近到店时间倒序 */
    val clinics: List<CustomerClinicDto> = emptyList(),
    val tags: List<CustomerTagDto> = emptyList(),
    val remark: String? = null,
    /** 1=正常，0=已删除（逻辑删除，仅保留历史流水） */
    val status: Int = 1,
    val createdAt: String
)

/** 客户在某家门店的业务关系：首次/最近到店时间。 */
@Serializable
data class CustomerClinicDto(
    val clinicId: Long,
    val clinicName: String,
    val firstVisitAt: String,
    val lastVisitAt: String
)

@Serializable
data class CustomerWalletDto(
    val balance: Double,
    val bonusBalance: Double,
    val version: Int
)

@Serializable
data class CustomerLevelDto(
    val levelCode: Int?,
    val levelName: String?,
    val minConsumption: Double,
    val discount: Double
)

@Serializable
data class WalletAdjustRequest(
    /** 正数=入账，负数=出账；仅作用于本金余额 */
    val amount: Double,
    /** 调整原因，必填，写入 wallet_transaction 供长期追溯 */
    val reason: String
)

/** 余额调整结果：回传调整后的钱包状态，便于前端就地刷新而无需重拉详情。 */
@Serializable
data class WalletAdjustResult(
    val balance: Double,
    val bonusBalance: Double,
    val version: Int
)

@Serializable
data class LevelAdjustRequest(val levelCode: Int, val reason: String)

@Serializable
data class RemarkUpdateRequest(val remark: String? = null)

/**
 * 门店前台为到店客户建档。
 *
 * 到店客户可能从未用过小程序，openid 由服务端生成占位值（见 CustomerService.MANUAL_OPENID_PREFIX），
 * 该客户日后用同一手机号授权登录时由登录链路认领并回填真实 openid。
 */
@Serializable
data class CreateCustomerRequest(
    val realName: String? = null,
    /** 必填：用于客户去重、身份识别和手机号搜索；同一手机号全局只能建档一次 */
    val phone: String? = null,
    val gender: Int? = null,
    val age: Int? = null,
    val birthDate: String? = null,
    val remark: String? = null,
    /** 首次就诊门店：客户列表按门店业务关系收敛，不写关系则录入它的门店自己也看不到 */
    val clinicId: Long? = null,
    val tagIds: List<Long> = emptyList()
)

/**
 * 客户资料编辑。
 *
 * [phone] 必填且不可清空，按大陆手机号校验后重新加密写入密文与盲索引；
 * 其余字段为 null 表示不修改。
 */
@Serializable
data class UpdateCustomerRequest(
    val realName: String? = null,
    val phone: String? = null,
    val gender: Int? = null,
    val age: Int? = null,
    /** null=不修改；空串=清除出生日期 */
    val birthDate: String? = null,
    val remark: String? = null,
    /** null 表示不改标签，传数组则整体覆盖 */
    val tagIds: List<Long>? = null
)

/**
 * 合并客户档案：把 [sourceId] 的档案并入路径参数指定的保留档案，随后删除来源档案。
 *
 * 用于「手机号重复但两份档案都已有业务数据」的例外情况，不可撤销。
 */
@Serializable
data class MergeCustomerRequest(
    val sourceId: Long? = null,
    /** 合并原因，写入资金流水与审计日志，便于事后追溯 */
    val reason: String? = null
)

// PointsAdjustRequest is defined in AdminPointsService.kt (com.dentalclinic.admin.service)
