package com.railwake.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "stations", indices = [Index("code", unique = true), Index("name")])
data class StationEntity(
    @PrimaryKey val id: String, val code: String, val name: String,
    val city: String, val state: String, val lat: Double, val lon: Double,
)

@Entity(tableName = "routes")
data class RouteEntity(@PrimaryKey val id: String, val name: String)

@Entity(
    tableName = "route_stops", primaryKeys = ["routeId", "seq"],
    foreignKeys = [
        ForeignKey(entity = RouteEntity::class, parentColumns = ["id"], childColumns = ["routeId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StationEntity::class, parentColumns = ["id"], childColumns = ["stationId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("stationId")],
)
data class StopEntity(val routeId: String, val seq: Int, val stationId: String, val km: Double)

@Entity(
    tableName = "track_points", primaryKeys = ["routeId", "seq"],
    foreignKeys = [ForeignKey(entity = RouteEntity::class, parentColumns = ["id"], childColumns = ["routeId"], onDelete = ForeignKey.CASCADE)],
)
data class TrackPointEntity(val routeId: String, val seq: Int, val lat: Double, val lon: Double, val km: Double)

@Entity(tableName = "pack_metadata")
data class PackEntity(
    @PrimaryKey val id: String, val name: String, val version: String, val source: String,
    val importedAt: Long, val bytes: Long, val sha256: String,
)

@Entity(tableName = "journey_history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val from: String, val to: String, val startedAt: Long, val endedAt: Long,
    val alarm: String, val status: String,
)

@Dao
interface RailDao {
    @Query("SELECT * FROM stations WHERE name LIKE '%' || :q || '%' OR code LIKE :q || '%' OR city LIKE :q || '%' ORDER BY (code = UPPER(:q)) DESC, name LIMIT 50")
    suspend fun search(q: String): List<StationEntity>

    @Query("SELECT a.routeId FROM route_stops a JOIN route_stops b ON a.routeId = b.routeId WHERE a.stationId = :from AND b.stationId = :to AND a.km < b.km")
    suspend fun routeIdsBetween(from: String, to: String): List<String>

    @Query("SELECT * FROM routes WHERE id = :id") suspend fun route(id: String): RouteEntity?
    @Query("SELECT * FROM route_stops WHERE routeId = :id ORDER BY seq") suspend fun stops(id: String): List<StopEntity>
    @Query("SELECT * FROM track_points WHERE routeId = :id ORDER BY seq") suspend fun track(id: String): List<TrackPointEntity>
    @Query("SELECT * FROM stations WHERE id = :id") suspend fun station(id: String): StationEntity?
    @Query("SELECT COUNT(*) FROM stations") fun stationCount(): Flow<Int>
    @Query("SELECT * FROM pack_metadata") fun packs(): Flow<List<PackEntity>>

    @Insert suspend fun insertStations(x: List<StationEntity>)
    @Insert suspend fun insertRoutes(x: List<RouteEntity>)
    @Insert suspend fun insertStops(x: List<StopEntity>)
    @Insert suspend fun insertTrack(x: List<TrackPointEntity>)
    @Insert suspend fun insertPack(x: PackEntity)

    @Query("DELETE FROM routes") suspend fun clearRoutes()
    @Query("DELETE FROM stations") suspend fun clearStations()
    @Query("DELETE FROM pack_metadata") suspend fun clearPacks()

    @Insert suspend fun addHistory(x: HistoryEntity)
    @Query("SELECT * FROM journey_history ORDER BY startedAt DESC") fun history(): Flow<List<HistoryEntity>>
    @Query("DELETE FROM journey_history") suspend fun clearHistory()
}

@Database(
    entities = [StationEntity::class, RouteEntity::class, StopEntity::class, TrackPointEntity::class, PackEntity::class, HistoryEntity::class],
    version = 1, exportSchema = false,
)
abstract class RailDatabase : RoomDatabase() { abstract fun dao(): RailDao }
