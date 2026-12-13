package com.dentalclinic.admin.service

import com.dentalclinic.admin.entity.PointsExchangeOrders
import com.dentalclinic.admin.entity.PointsGoods
import com.dentalclinic.admin.util.ConflictException
import com.dentalclinic.admin.util.NotFoundException
import com.dentalclinic.admin.util.ValidationException
import com.dentalclinic.common.BaseService
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 管理端积分商城服务：商品配置（P2）+ 核销台（P1-9）。
 */
class AdminPointsMallService : BaseService() {

    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * 商品列表（含下架商品）：C 端只看 status=1，管理端需要全量维护。
     */
    suspend fun listGoods(keyword: String?, status: Int?): List<AdminGoodsDto> = dbQuery {
        var condition: Op<Boolean> = Op.TRUE
        keyword?.trim()?.takeIf { it.isNotEmpty() }?.let {
            condition = condition and (PointsGoods.name.lowerCase() like "%${it.lowercase()}%")
        }
        status?.let { condition = condition and (PointsGoods.status eq it) }

        PointsGoods.selectAll()
            .where { condition }
            .orderBy(PointsGoods.sortOrder, SortOrder.ASC)
            .orderBy(PointsGoods.id, SortOrder.DESC)
            .toList()
            .map { it.toAdminGoodsDto() }
    }

    /** 新增商品，返回新商品 ID。 */
    suspend fun createGoods(request: SaveGoodsRequest): Long = dbQuery {
        validateGoods(request)
        PointsGoods.insert {
            it[name] = request.name.trim()
            it[goodsType] = request.goodsType
            it[pointsPrice] = request.pointsPrice
            it[coverImage] = request.coverImage?.takeIf { url -> url.isNotBlank() }
            it[description] = request.description?.takeIf { text -> text.isNotBlank() }
            it[totalStock] = request.totalStock
            it[sortOrder] = request.sortOrder
            it[status] = request.status
        } get PointsGoods.id
    }

    /**
     * 编辑商品。
     *
     * 限量商品的库存不允许调到已兑换数量之下：已兑出的额度不能再被收回，
     * 否则 C 端剩余库存会出现负数口径。
     */
    suspend fun updateGoods(id: Long, request: SaveGoodsRequest): Unit = dbQuery {
        val goods = PointsGoods.selectAll()
            .where { PointsGoods.id eq id }
            .toList()
            .singleOrNull()
            ?: throw NotFoundException("商品不存在")

        validateGoods(request)
        val exchanged = goods[PointsGoods.exchangedCount]
        if (request.totalStock != -1 && request.totalStock < exchanged) {
            throw ValidationException("库存不能小于已兑换数量（$exchanged）")
        }

        PointsGoods.update({ PointsGoods.id eq id }) {
            it[name] = request.name.trim()
            it[goodsType] = request.goodsType
            it[pointsPrice] = request.pointsPrice
            it[coverImage] = request.coverImage?.takeIf { url -> url.isNotBlank() }
            it[description] = request.description?.takeIf { text -> text.isNotBlank() }
            it[totalStock] = request.totalStock
            it[sortOrder] = request.sortOrder
            it[status] = request.status
            it[updatedAt] = LocalDateTime.now()
        }
    }

    /** 快捷上下架：列表页开关只改状态，无需回传整份商品配置。 */
    suspend fun updateGoodsStatus(id: Long, status: Int): Unit = dbQuery {
        if (status !in STATUS_RANGE) throw ValidationException("状态只能是上架或下架")
        val updated = PointsGoods.update({ PointsGoods.id eq id }) {
            it[PointsGoods.status] = status
            it[PointsGoods.updatedAt] = LocalDateTime.now()
        }
        if (updated == 0) throw NotFoundException("商品不存在")
    }

    /**
     * 删除商品。
     *
     * 兑换订单冗余了商品快照，但订单仍以 goodsId 关联商品；
     * 为保证历史订单可追溯，被引用过的商品禁止物理删除，应改为下架。
     */
    suspend fun deleteGoods(id: Long): Unit = dbQuery {
        val exists = PointsGoods.selectAll()
            .where { PointsGoods.id eq id }
            .count() > 0
        if (!exists) throw NotFoundException("商品不存在")

        val referenced = PointsExchangeOrders.selectAll()
            .where { PointsExchangeOrders.goodsId eq id }
            .count()
        if (referenced > 0) {
            throw ConflictException("该商品已被 $referenced 条兑换订单引用，无法删除，建议改为下架")
        }

        PointsGoods.deleteWhere { PointsGoods.id eq id }
    }

    private fun validateGoods(request: SaveGoodsRequest) {
        if (request.name.isBlank()) throw ValidationException("商品名称不能为空")
        if (request.name.trim().length > 100) throw ValidationException("商品名称不能超过 100 个字符")
        if (request.goodsType !in GOODS_TYPES) throw ValidationException("商品类型只能是 service 或 item")
        if (request.pointsPrice <= 0) throw ValidationException("兑换所需积分必须大于 0")
        if (request.totalStock < -1) throw ValidationException("库存不能小于 -1（-1 表示不限量）")
        if (request.sortOrder < 0) throw ValidationException("排序不能为负数")
        if (request.status !in STATUS_RANGE) throw ValidationException("状态只能是上架或下架")
        if ((request.coverImage?.length ?: 0) > 500) throw ValidationException("封面地址不能超过 500 个字符")
        if ((request.description?.length ?: 0) > 500) throw ValidationException("商品描述不能超过 500 个字符")
    }

    private fun ResultRow.toAdminGoodsDto(): AdminGoodsDto {
        val total = this[PointsGoods.totalStock]
        val exchanged = this[PointsGoods.exchangedCount]
        return AdminGoodsDto(
            id = this[PointsGoods.id],
            name = this[PointsGoods.name],
            goodsType = this[PointsGoods.goodsType],
            pointsPrice = this[PointsGoods.pointsPrice],
            coverImage = this[PointsGoods.coverImage],
            description = this[PointsGoods.description],
            totalStock = total,
            exchangedCount = exchanged,
            remainingStock = if (total < 0) -1 else (total - exchanged).coerceAtLeast(0),
            sortOrder = this[PointsGoods.sortOrder],
            status = this[PointsGoods.status],
            createdAt = this[PointsGoods.createdAt].format(dateTimeFormatter)
        )
    }

    private companion object {
        val GOODS_TYPES = setOf("service", "item")
        val STATUS_RANGE = setOf(0, 1)
    }

    /**
     * 核销积分兑换订单。
     *
     * 用户属于整个医院，兑换订单不绑定门店，也不做门店范围校验：
     * 任一具备核销权限的账号都可核销。
     *
     * @param redeemCode 兑换码
     * @param operatorName 核销操作员姓名
     * @return 核销结果
     */
    suspend fun redeemOrder(
        redeemCode: String,
        operatorName: String
    ): RedeemResult = dbQuery {
        val order = PointsExchangeOrders.selectAll()
            .where { PointsExchangeOrders.redeemCode eq redeemCode }
            .toList()
            .firstOrNull()
            ?: throw NotFoundException("兑换码不存在")

        if (order[PointsExchangeOrders.status] == "used") {
            throw ValidationException("该兑换码已使用")
        }

        val now = LocalDateTime.now()
        PointsExchangeOrders.update({ PointsExchangeOrders.id eq order[PointsExchangeOrders.id] }) {
            it[PointsExchangeOrders.status] = "used"
            it[PointsExchangeOrders.redeemedAt] = now
            it[PointsExchangeOrders.redeemedBy] = operatorName
        }

        RedeemResult(
            orderId = order[PointsExchangeOrders.id],
            userId = order[PointsExchangeOrders.userId],
            goodsName = order[PointsExchangeOrders.goodsName],
            pointsCost = order[PointsExchangeOrders.pointsCost],
            redeemedAt = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        )
    }

    /**
     * 查询待核销的兑换订单列表。
     *
     * 兑换订单不存 clinic_id，用户也是全局的，因此所有账号看到同一份全体订单。
     */
    suspend fun listPendingOrders(
        page: Int,
        pageSize: Int
    ): PendingOrdersResponse = dbQuery {
        val query = PointsExchangeOrders.selectAll()
            .where { PointsExchangeOrders.status eq "unused" }

        val total = query.count()

        val orders = query
            .orderBy(PointsExchangeOrders.createdAt, SortOrder.DESC)
            .limit(pageSize)
            .offset(((page - 1) * pageSize).toLong())
            .toList()
            .map { order ->
                PendingOrderDto(
                    id = order[PointsExchangeOrders.id],
                    userId = order[PointsExchangeOrders.userId],
                    goodsName = order[PointsExchangeOrders.goodsName],
                    pointsCost = order[PointsExchangeOrders.pointsCost],
                    redeemCode = order[PointsExchangeOrders.redeemCode],
                    createdAt = order[PointsExchangeOrders.createdAt].format(
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    )
                )
            }

        PendingOrdersResponse(
            list = orders,
            total = total,
            page = page,
            pageSize = pageSize
        )
    }
}

@Serializable
data class RedeemResult(
    val orderId: Long,
    val userId: Long,
    val goodsName: String,
    val pointsCost: Int,
    val redeemedAt: String
)

@Serializable
data class PendingOrderDto(
    val id: Long,
    val userId: Long,
    val goodsName: String,
    val pointsCost: Int,
    val redeemCode: String,
    val createdAt: String
)

@Serializable
data class PendingOrdersResponse(
    val list: List<PendingOrderDto>,
    val total: Long,
    val page: Int,
    val pageSize: Int
)

/** 管理端商品视图：额外暴露库存总量、已兑数、状态与创建时间（C 端 DTO 不含）。 */
@Serializable
data class AdminGoodsDto(
    val id: Long,
    val name: String,
    val goodsType: String,
    val pointsPrice: Int,
    val coverImage: String?,
    val description: String?,
    val totalStock: Int,
    val exchangedCount: Int,
    val remainingStock: Int,
    val sortOrder: Int,
    val status: Int,
    val createdAt: String
)

/**
 * 新建/编辑商品请求。
 *
 * 可空字段必须给出 `= null` 默认值：缺字段时 kotlinx.serialization 仍要求可空字段存在，
 * 否则小程序/前端省略字段会直接 400。
 */
@Serializable
data class SaveGoodsRequest(
    val name: String,
    val goodsType: String = "service",
    val pointsPrice: Int,
    val coverImage: String? = null,
    val description: String? = null,
    /** -1 表示不限量 */
    val totalStock: Int = -1,
    val sortOrder: Int = 0,
    /** 1=上架 0=下架 */
    val status: Int = 1
)
