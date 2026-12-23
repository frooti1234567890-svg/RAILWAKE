package com.railwake.settings

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.railwake.core.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.store by preferencesDataStore("journey")

data class ActiveJourney(
    val routeId: String, val fromId: String, val toId: String, val toName: String,
    val setting: AlarmSetting, val startedAt: Long,
    val km: Double? = null, val stage: Stage = Stage.NONE, val acknowledged: Stage = Stage.NONE,
    val backupAt: Long? = null, val paused: Boolean = false, val seenAt: Long? = null,
)

@Singleton
class JourneyStore @Inject constructor(@ApplicationContext private val context: Context) {
    private object K {
        val route = stringPreferencesKey("route"); val from = stringPreferencesKey("from")
        val to = stringPreferencesKey("to"); val toName = stringPreferencesKey("toName")
        val mode = stringPreferencesKey("mode"); val value = doublePreferencesKey("value")
        val started = longPreferencesKey("started"); val km = doublePreferencesKey("km")
        val stage = stringPreferencesKey("stage"); val ack = stringPreferencesKey("ack")
        val backup = longPreferencesKey("backup"); val paused = booleanPreferencesKey("paused")
        val onboarded = booleanPreferencesKey("onboarded"); val seen = longPreferencesKey("seenAt")
    }

    val active = context.store.data.map { p ->
        val route = p[K.route] ?: return@map null
        ActiveJourney(
            route, p[K.from]!!, p[K.to]!!, p[K.toName]!!,
            AlarmSetting(AlarmMode.valueOf(p[K.mode]!!), p[K.value]!!), p[K.started]!!,
            p[K.km], Stage.valueOf(p[K.stage] ?: "NONE"), Stage.valueOf(p[K.ack] ?: "NONE"),
            p[K.backup], p[K.paused] ?: false, p[K.seen],
        )
    }
    val onboarded = context.store.data.map { it[K.onboarded] ?: false }
    suspend fun setOnboarded() { context.store.edit { it[K.onboarded] = true } }
    suspend fun current() = active.first()

    suspend fun save(j: ActiveJourney) {
        context.store.edit { p ->
            p[K.route] = j.routeId; p[K.from] = j.fromId; p[K.to] = j.toId; p[K.toName] = j.toName
            p[K.mode] = j.setting.mode.name; p[K.value] = j.setting.value; p[K.started] = j.startedAt
            j.km?.let { p[K.km] = it }
            p[K.stage] = j.stage.name; p[K.ack] = j.acknowledged.name
            j.backupAt?.let { p[K.backup] = it }
            p[K.paused] = j.paused
            j.seenAt?.let { p[K.seen] = it }
        }
    }

    suspend fun update(f: (ActiveJourney) -> ActiveJourney) { current()?.let { save(f(it)) } }
    suspend fun clear() {
        context.store.edit { p -> val seen = p[K.onboarded]; p.clear(); if (seen != null) p[K.onboarded] = seen }
    }
}
