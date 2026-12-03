package com.gero.personal.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@Entity(tableName = "health_steps", primaryKeys = ["date", "zoneId"])
internal data class HealthStepDay(
    val date: String,
    val zoneId: String,
    val count: Long?,
    val sourcePackages: String,
    val syncedAt: Long,
)

@Dao
internal interface HealthStepDao {
    @Query("SELECT * FROM health_steps WHERE date = :date AND zoneId = :zone")
    suspend fun cached(date: String, zone: String): HealthStepDay?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun store(day: HealthStepDay)

    @Query("DELETE FROM health_steps")
    suspend fun clear()
}

internal enum class HealthStepAccess { UNAVAILABLE, PROVIDER_REQUIRED, DENIED, READY, FAILED }

internal data class HealthStepStatus(val access: HealthStepAccess, val day: HealthStepDay? = null)

internal val stepsPermission = HealthPermission.getReadPermission(StepsRecord::class)

internal class HealthStepStore(
    context: Context,
    private val dao: HealthStepDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val app = context.applicationContext

    suspend fun status(date: LocalDate, zone: ZoneId, refresh: Boolean = false): HealthStepStatus {
        if (android.os.Build.VERSION.SDK_INT < 28) return HealthStepStatus(HealthStepAccess.UNAVAILABLE)
        return try {
            when (HealthConnectClient.getSdkStatus(app)) {
                HealthConnectClient.SDK_UNAVAILABLE -> HealthStepStatus(HealthStepAccess.UNAVAILABLE)
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthStepStatus(HealthStepAccess.PROVIDER_REQUIRED)
                HealthConnectClient.SDK_AVAILABLE -> {
                    val client = HealthConnectClient.getOrCreate(app)
                    if (stepsPermission !in client.permissionController.getGrantedPermissions()) {
                        HealthStepStatus(HealthStepAccess.DENIED)
                    } else {
                        val cached = dao.cached(date.toString(), zone.id)
                        val value = if (refresh || cached == null) {
                            val result = client.aggregate(
                                AggregateRequest(
                                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                                    timeRangeFilter = TimeRangeFilter.between(
                                        date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant(),
                                    ),
                                ),
                            )
                            HealthStepDay(
                                date.toString(), zone.id, result[StepsRecord.COUNT_TOTAL],
                                result.dataOrigins.map { it.packageName }.sorted().joinToString(","), clock.millis(),
                            ).also { dao.store(it) }
                        } else cached
                        HealthStepStatus(HealthStepAccess.READY, value)
                    }
                }
                else -> HealthStepStatus(HealthStepAccess.UNAVAILABLE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            HealthStepStatus(HealthStepAccess.DENIED)
        } catch (_: Exception) {
            HealthStepStatus(HealthStepAccess.FAILED)
        }
    }

    suspend fun clear() = dao.clear()
}
