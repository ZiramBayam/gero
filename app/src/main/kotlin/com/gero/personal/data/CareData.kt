package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.gero.personal.domain.CareProductRole
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.MaintenanceRepeat
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "care_maintenance")
internal data class MaintenanceTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val repeat: MaintenanceRepeat,
    val interval: Int,
    val weekdayMask: Int,
    val nextDue: String?,
    val lastCompleted: String? = null,
    val revision: Long = 0,
)

@Entity(tableName = "care_maintenance_event", indices = [Index("taskId")])
internal data class MaintenanceEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val due: String?,
    val action: MaintenanceAction,
    val localDate: String,
    val changedAtMillis: Long,
)

internal enum class MaintenanceAction { DONE, SKIPPED, SNOOZED, RESCHEDULED }

@Entity(tableName = "care_product", indices = [Index(value = ["presetId"], unique = true)])
internal data class CareProduct(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val role: CareProductRole,
    val status: CareProductStatus,
    val previousStatus: CareProductStatus? = null,
    val routineMask: Int,
    val variant: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val weeklyUsage: Double? = null,
    val opened: String? = null,
    val expiry: String? = null,
    val paoMonths: Int? = null,
    val price: Long? = null,
    val retailer: String? = null,
    val notes: String? = null,
    val presetId: String? = null,
)

@Entity(tableName = "care_shopping", indices = [Index("productId")])
internal data class CareShoppingItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long? = null,
    val name: String,
    val purchased: Boolean = false,
)

@Entity(tableName = "care_purchase", indices = [Index("productId")])
internal data class CareProductPurchase(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val name: String,
    val date: String,
    val price: Long?,
)

@Entity(tableName = "care_health_todo")
internal data class CareHealthTodo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val due: String? = null,
    val notes: String? = null,
    val status: CareHealthStatus = CareHealthStatus.PENDING,
    val completedDate: String? = null,
)

internal enum class CareHealthStatus { PENDING, BOOKED, COMPLETED, DEFERRED, DECLINED }

@Dao
internal interface CareDao {
    @Query("SELECT * FROM care_maintenance ORDER BY nextDue IS NULL, nextDue, id")
    fun maintenance(): Flow<List<MaintenanceTask>>

    @Query("SELECT * FROM care_maintenance WHERE id = :id")
    suspend fun maintenance(id: Long): MaintenanceTask?

    @Upsert
    suspend fun saveMaintenance(task: MaintenanceTask)

    @Query("DELETE FROM care_maintenance WHERE id = :id")
    suspend fun deleteMaintenance(id: Long)

    @Query("SELECT * FROM care_maintenance_event ORDER BY id DESC")
    fun history(): Flow<List<MaintenanceEvent>>

    @Insert
    suspend fun appendMaintenance(event: MaintenanceEvent)

    @Query("SELECT * FROM care_product ORDER BY name COLLATE NOCASE, id")
    fun products(): Flow<List<CareProduct>>

    @Query("SELECT * FROM care_product WHERE id = :id")
    suspend fun product(id: Long): CareProduct?

    @Query("SELECT EXISTS(SELECT 1 FROM care_product WHERE presetId = :id)")
    suspend fun hasPresetProduct(id: String): Boolean

    @Upsert
    suspend fun saveProduct(product: CareProduct)

    @Query("SELECT * FROM care_shopping ORDER BY purchased, id DESC")
    fun shopping(): Flow<List<CareShoppingItem>>

    @Query("SELECT * FROM care_shopping WHERE productId = :id AND purchased = 0 LIMIT 1")
    suspend fun pendingCartItem(id: Long): CareShoppingItem?

    @Query("SELECT * FROM care_shopping WHERE id = :id")
    suspend fun cartItem(id: Long): CareShoppingItem?

    @Upsert
    suspend fun saveShopping(item: CareShoppingItem)

    @Query("DELETE FROM care_shopping WHERE id = :id")
    suspend fun deleteShopping(id: Long)

    @Insert
    suspend fun appendPurchase(purchase: CareProductPurchase): Long

    @Query("SELECT * FROM care_health_todo ORDER BY due IS NULL, due, id")
    fun healthTodos(): Flow<List<CareHealthTodo>>

    @Query("SELECT * FROM care_health_todo WHERE id = :id")
    suspend fun healthTodo(id: Long): CareHealthTodo?

    @Upsert
    suspend fun saveHealthTodo(task: CareHealthTodo)

    @Query("DELETE FROM care_health_todo WHERE id = :id")
    suspend fun deleteHealthTodo(id: Long)
}
