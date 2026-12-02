package com.gero.personal.data

import androidx.room.withTransaction
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.MaintenanceCadence
import com.gero.personal.domain.MaintenanceRepeat
import com.gero.personal.domain.StarterPlan
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

internal data class CareSnapshot(
    val maintenance: List<MaintenanceTask>,
    val history: List<MaintenanceEvent>,
    val products: List<CareProduct>,
    val shopping: List<CareShoppingItem>,
    val healthTodos: List<CareHealthTodo>,
)

internal class CareStore(
    private val database: GeroDatabase,
    private val dao: CareDao,
    private val clock: Clock,
    private val recordPurchaseExpense: (suspend (Long, LocalDate, Long?, String) -> Unit)? = null,
) {
    val canLogPurchaseExpense: Boolean get() = recordPurchaseExpense != null
    val products = dao.products()
    val snapshot = combine(dao.maintenance(), dao.history(), products, dao.shopping(), dao.healthTodos(), ::CareSnapshot)

    suspend fun saveMaintenance(original: MaintenanceTask?, task: MaintenanceTask) = database.withTransaction {
        if (original != null) check(dao.maintenance(original.id) == original)
        val cadence = task.cadence()
        require(task.title.isNotBlank() && task.id == (original?.id ?: 0L))
        require(task.nextDue != null || cadence.repeat == MaintenanceRepeat.AS_NEEDED)
        dao.saveMaintenance(task.copy(lastCompleted = original?.lastCompleted, revision = (original?.revision ?: -1) + 1))
    }

    suspend fun changeMaintenance(
        task: MaintenanceTask,
        action: MaintenanceAction,
        today: LocalDate,
        newDue: LocalDate? = null,
    ) = database.withTransaction {
        if (dao.maintenance(task.id) != task) return@withTransaction
        val next = when (action) {
            MaintenanceAction.DONE, MaintenanceAction.SKIPPED ->
                task.cadence().after(task.nextDue?.let(LocalDate::parse), today, completed = action == MaintenanceAction.DONE)
            MaintenanceAction.SNOOZED -> maxOf(today, task.nextDue?.let(LocalDate::parse) ?: today).plusDays(1)
            MaintenanceAction.RESCHEDULED -> requireNotNull(newDue).also { require(it >= today) }
        }
        dao.saveMaintenance(
            task.copy(
                nextDue = next?.toString(),
                lastCompleted = if (action == MaintenanceAction.DONE) today.toString() else task.lastCompleted,
                revision = task.revision + 1,
            ),
        )
        dao.appendMaintenance(
            MaintenanceEvent(taskId = task.id, title = task.title, due = task.nextDue, action = action, localDate = today.toString(), changedAtMillis = clock.millis()),
        )
    }

    suspend fun deleteMaintenance(task: MaintenanceTask) = database.withTransaction {
        if (dao.maintenance(task.id) == task) dao.deleteMaintenance(task.id)
    }

    suspend fun saveProduct(original: CareProduct?, product: CareProduct) = database.withTransaction {
        if (original != null) check(dao.product(original.id) == original)
        require(product.name.isNotBlank() && product.id == (original?.id ?: 0L))
        require(product.quantity == null || product.quantity.isFinite() && product.quantity >= 0)
        require(product.weeklyUsage == null || product.weeklyUsage.isFinite() && product.weeklyUsage > 0)
        require(product.price == null || product.price >= 0)
        val prior = if (product.status == CareProductStatus.PAUSED) {
            original?.status?.takeIf { it != CareProductStatus.PAUSED } ?: original?.previousStatus
        } else {
            null
        }
        dao.saveProduct(product.copy(previousStatus = prior))
    }

    suspend fun pauseProduct(product: CareProduct) = saveProduct(product, product.copy(status = CareProductStatus.PAUSED))

    suspend fun resumeProduct(product: CareProduct) = saveProduct(
        product,
        product.copy(status = product.previousStatus ?: CareProductStatus.IN_USE),
    )

    suspend fun addShopping(name: String) {
        require(name.isNotBlank())
        dao.saveShopping(CareShoppingItem(name = name))
    }

    suspend fun addFromInventory(product: CareProduct) = database.withTransaction {
        val current = dao.product(product.id) ?: return@withTransaction
        if (current.status.needsRestock && dao.pendingCartItem(current.id) == null) {
            dao.saveShopping(CareShoppingItem(productId = current.id, name = current.name))
        }
    }

    suspend fun markPurchased(item: CareShoppingItem, today: LocalDate, price: Long?, logExpense: Boolean) = database.withTransaction {
        if (dao.cartItem(item.id) != item || item.purchased) return@withTransaction
        require(price == null || price in 0..StarterPlan.MAX_BUDGET)
        if (item.productId != null) {
            val purchase = dao.appendPurchase(CareProductPurchase(productId = item.productId, name = item.name, date = today.toString(), price = price))
            if (logExpense) {
                requireNotNull(recordPurchaseExpense).invoke(purchase, today, requireNotNull(price).also { require(it > 0) }, item.name)
            }
        }
        dao.saveShopping(item.copy(purchased = true))
    }

    suspend fun deleteShopping(item: CareShoppingItem) = database.withTransaction {
        if (dao.cartItem(item.id) == item) dao.deleteShopping(item.id)
    }

    suspend fun saveHealthTodo(original: CareHealthTodo?, task: CareHealthTodo, today: LocalDate) = database.withTransaction {
        if (original != null) check(dao.healthTodo(original.id) == original)
        require(task.title.isNotBlank() && task.id == (original?.id ?: 0L))
        val completed = if (task.status == CareHealthStatus.COMPLETED) original?.completedDate ?: today.toString() else null
        dao.saveHealthTodo(task.copy(completedDate = completed))
    }

    suspend fun deleteHealthTodo(task: CareHealthTodo) = database.withTransaction {
        if (dao.healthTodo(task.id) == task) dao.deleteHealthTodo(task.id)
    }
}

internal fun MaintenanceTask.cadence() = MaintenanceCadence(
    repeat,
    interval,
    DayOfWeek.entries.filter { weekdayMask and (1 shl it.ordinal) != 0 }.toSet(),
)
