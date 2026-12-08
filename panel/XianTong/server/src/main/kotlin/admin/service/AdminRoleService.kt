package com.dentalclinic.admin.service

import com.dentalclinic.admin.auth.ClinicScope
import com.dentalclinic.admin.dto.response.PermissionGroup
import com.dentalclinic.admin.dto.response.PermissionItem
import com.dentalclinic.admin.dto.response.RoleDetail
import com.dentalclinic.admin.entity.*
import com.dentalclinic.admin.util.ConflictException
import com.dentalclinic.admin.util.NotFoundException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.admin.util.toDisplayString
import com.dentalclinic.common.BaseService
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.*

/**
 * 权限模块 code → 中文分组名。
 * 只影响展示：分组键仍是 admin_permissions.module 的英文原值（权限码命名空间），
 * 未收录的模块（如历史遗留模块）回落为原值，避免漏配时显示空白。
 */
private val MODULE_NAMES = mapOf(
    "dashboard" to "数据看板",
    "appointment" to "预约管理",
    "customer" to "客户运营",
    "consumption" to "消费管理",
    "recharge" to "充值会员",
    "notification" to "通知管理",
    "clinic" to "门店管理",
    "department" to "科室管理",
    "doctor" to "医生管理",
    "coupon" to "优惠券",
    "points" to "积分管理",
    "referral" to "推荐活动",
    "content" to "小程序内容",
    "audit" to "审计日志",
    "config" to "系统配置",
    "menu" to "菜单管理",
    "role" to "角色管理",
    "user" to "管理员账号"
)

class AdminRoleService : BaseService() {

    suspend fun listRoles(): List<RoleDetail> = dbQuery {
        AdminRoles.selectAll().orderBy(AdminRoles.id).toList().map { row ->
            val roleId = row[AdminRoles.id]
            RoleDetail(
                id = roleId,
                roleCode = row[AdminRoles.roleCode],
                roleName = row[AdminRoles.roleName],
                description = row[AdminRoles.description],
                isSystem = row[AdminRoles.isSystem],
                permissions = getRolePermissions(roleId),
                createdAt = row[AdminRoles.createdAt].toDisplayString() ?: ""
            )
        }
    }

    suspend fun getRole(id: Long): RoleDetail = dbQuery {
        val row = AdminRoles.selectAll().where { AdminRoles.id eq id }.toList().singleOrNull()
            ?: throw NotFoundException("角色不存在")
        RoleDetail(
            id = row[AdminRoles.id],
            roleCode = row[AdminRoles.roleCode],
            roleName = row[AdminRoles.roleName],
            description = row[AdminRoles.description],
            isSystem = row[AdminRoles.isSystem],
            permissions = getRolePermissions(id),
            createdAt = row[AdminRoles.createdAt].toDisplayString() ?: ""
        )
    }

    suspend fun createRole(
        roleCode: String,
        roleName: String,
        description: String?,
        permissionIds: List<Long>,
        scope: ClinicScope
    ): Long =
        dbQuery {
            requireFullClinicScope(scope, "仅全部门店管理员可以创建角色")

            // 唯一性检查
            val exists = AdminRoles.selectAll().where { AdminRoles.roleCode eq roleCode }.count() > 0
            if (exists) throw ConflictException("角色编码已存在: $roleCode")

            val roleId = AdminRoles.insert {
                it[AdminRoles.roleCode] = roleCode
                it[AdminRoles.roleName] = roleName
                it[AdminRoles.description] = description
            }[AdminRoles.id]

            // 分配权限
            if (permissionIds.isNotEmpty()) {
                AdminRolePermissions.batchInsert(permissionIds, body = { permId ->
                    this[AdminRolePermissions.roleId] = roleId
                    this[AdminRolePermissions.permissionId] = permId
                })
            }
            roleId
        }

    suspend fun updateRole(
        id: Long,
        roleName: String?,
        description: String?,
        permissionIds: List<Long>?,
        scope: ClinicScope
    ) = dbQuery {
        requireFullClinicScope(scope, "仅全部门店管理员可以修改角色权限")

        val role = AdminRoles.selectAll().where { AdminRoles.id eq id }.toList().singleOrNull()
            ?: throw NotFoundException("角色不存在")

        // 仅更新权限时不带任何字段，需跳过空 UPDATE（Exposed 会直接抛异常）
        if (roleName != null || description != null) {
            AdminRoles.update({ AdminRoles.id eq id }) {
                if (roleName != null) it[AdminRoles.roleName] = roleName
                if (description != null) it[AdminRoles.description] = description
            }
        }

        // 更新权限分配
        if (permissionIds != null) {
            AdminRolePermissions.deleteWhere { roleId eq id }
            if (permissionIds.isNotEmpty()) {
                AdminRolePermissions.batchInsert(permissionIds, body = { permId ->
                    this[AdminRolePermissions.roleId] = id
                    this[AdminRolePermissions.permissionId] = permId
                })
            }
        }
    }

    suspend fun deleteRole(id: Long, scope: ClinicScope) = dbQuery {
        requireFullClinicScope(scope, "仅全部门店管理员可以删除角色")

        val role = AdminRoles.selectAll().where { AdminRoles.id eq id }.toList().singleOrNull()
            ?: throw NotFoundException("角色不存在")

        if (role[AdminRoles.isSystem] == 1) {
            throw ValidationException("系统内置角色不可删除")
        }

        AdminRolePermissions.deleteWhere { roleId eq id }
        AdminRoleMenus.deleteWhere { roleId eq id }
        AdminUserRoles.deleteWhere { roleId eq id }
        AdminRoles.deleteWhere { AdminRoles.id eq id }
    }

    suspend fun getAllPermissions(): List<PermissionGroup> = dbQuery {
        AdminPermissions.selectAll()
            .orderBy(AdminPermissions.module to SortOrder.ASC, AdminPermissions.id to SortOrder.ASC)
            .toList()
            .map { row ->
                PermissionItem(
                    id = row[AdminPermissions.id],
                    permissionCode = row[AdminPermissions.permissionCode],
                    permissionName = row[AdminPermissions.permissionName],
                    module = row[AdminPermissions.module],
                    description = row[AdminPermissions.description]
                )
            }
            .groupBy { it.module }
            .map { (module, perms) ->
                PermissionGroup(
                    module = module,
                    moduleName = MODULE_NAMES[module] ?: module,
                    permissions = perms
                )
            }
    }

    private suspend fun getRolePermissions(roleId: Long): List<PermissionItem> {
        return AdminRolePermissions
            .join(
                AdminPermissions, JoinType.INNER,
                AdminRolePermissions.permissionId, AdminPermissions.id
            )
            .selectAll().where { AdminRolePermissions.roleId eq roleId }
            .toList()
            .map { row ->
                PermissionItem(
                    id = row[AdminPermissions.id],
                    permissionCode = row[AdminPermissions.permissionCode],
                    permissionName = row[AdminPermissions.permissionName],
                    module = row[AdminPermissions.module],
                    description = row[AdminPermissions.description]
                )
            }
    }
}
