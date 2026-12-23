package com.railwake.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.railwake.core.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Module @InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton
    fun database(@ApplicationContext c: Context): RailDatabase =
        Room.databaseBuilder(c, RailDatabase::class.java, "railwake.db").build()
}

@Singleton
class RailRepository @Inject constructor(private val db: RailDatabase) {
    private val dao = db.dao()
    val stationCount = dao.stationCount()
    val packs = dao.packs()
    val history = dao.history()

    suspend fun search(q: String) = if (q.isBlank()) emptyList() else dao.search(q.trim())
    suspend fun station(id: String) = dao.station(id)
    suspend fun routesBetween(from: String, to: String) = dao.routeIdsBetween(from, to).mapNotNull { route(it) }
    suspend fun addHistory(h: HistoryEntity) = dao.addHistory(h)
    suspend fun clearHistory() = dao.clearHistory()

    suspend fun route(id: String): Route? {
        val r = dao.route(id) ?: return null
        val stops = dao.stops(id).map { s ->
            val st = dao.station(s.stationId) ?: return null
            Stop(Station(st.id, st.name, st.code, GeoPoint(st.lat, st.lon), st.city, st.state), s.km)
        }
        return Route(r.id, r.name, stops, dao.track(id).map { TrackPoint(GeoPoint(it.lat, it.lon), it.km) })
    }

    /** Parses and validates fully before touching the database, then replaces in one transaction. */
    suspend fun importPack(input: InputStream) = withContext(Dispatchers.IO) {
        val bytes = input.use { it.readNBytesCompat(MAX_BYTES + 1) }
        require(bytes.size <= MAX_BYTES) { "File is larger than 60 MB" }
        val pack = parse(String(bytes, Charsets.UTF_8))
        val problems = PackValidator.validate(pack)
        require(problems.isEmpty()) { "Pack rejected:\n" + problems.joinToString("\n") }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        db.withTransaction {
            dao.clearRoutes(); dao.clearStations(); dao.clearPacks()
            dao.insertStations(pack.stations.map {
                StationEntity(it.id, it.code.uppercase(), it.name, it.city, it.state, it.location.lat, it.location.lon)
            })
            dao.insertRoutes(pack.routes.map { RouteEntity(it.id, it.name) })
            pack.routes.forEach { r ->
                dao.insertStops(r.stops.mapIndexed { i, s -> StopEntity(r.id, i, s.stationId, s.km) })
                dao.insertTrack(r.geometry.mapIndexed { i, p -> TrackPointEntity(r.id, i, p.location.lat, p.location.lon, p.km) })
            }
            dao.insertPack(PackEntity(pack.id, pack.name, pack.version, pack.source, System.currentTimeMillis(), bytes.size.toLong(), hash))
        }
    }

    private fun InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun <T> JSONArray.map(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }

    private fun parse(text: String): DataPack {
        val j = JSONObject(text)
        require(j.getInt("formatVersion") == 1) { "Unsupported pack format" }
        return DataPack(
            j.getString("id"), j.getString("name"), j.getString("version"), j.getString("source"),
            j.getJSONArray("stations").map {
                Station(it.getString("id"), it.getString("name"), it.getString("code"),
                    GeoPoint(it.getDouble("lat"), it.getDouble("lon")), it.optString("city"), it.optString("state"))
            },
            j.getJSONArray("routes").map { r ->
                PackRoute(r.getString("id"), r.getString("name"),
                    r.getJSONArray("stops").map { PackStop(it.getString("station"), it.getDouble("km")) },
                    r.optJSONArray("geometry")?.map {
                        TrackPoint(GeoPoint(it.getDouble("lat"), it.getDouble("lon")), it.getDouble("km"))
                    }.orEmpty())
            },
        )
    }

    private companion object { const val MAX_BYTES = 60 * 1024 * 1024 }
}
