package com.railwake.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.railwake.alarm.*
import com.railwake.core.*
import com.railwake.data.*
import com.railwake.settings.*
import com.railwake.tracking.TrackingService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: RailRepository,
    private val store: JourneyStore,
) : ViewModel() {
    private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val onboarded = store.onboarded.map<Boolean, Boolean?> { it }.state(null)
    val journey = store.active.state(null)
    val stationCount = repo.stationCount.state(0)
    val packs = repo.packs.state(emptyList())
    val history = repo.history.state(emptyList())
    val results = MutableStateFlow<List<StationEntity>>(emptyList())
    val routes = MutableStateFlow<List<Route>?>(null)
    val message = MutableStateFlow<String?>(null)
    var from: StationEntity? = null
    var to: StationEntity? = null

    fun finishOnboarding() = viewModelScope.launch { store.setOnboarded() }
    fun search(q: String) = viewModelScope.launch { results.value = repo.search(q) }
    fun loadRoutes() = viewModelScope.launch {
        routes.value = null
        val a = from ?: return@launch
        val b = to ?: return@launch
        routes.value = repo.routesBetween(a.id, b.id)
    }

    fun import(uri: Uri?) = viewModelScope.launch {
        if (journey.value != null) { message.value = "End your journey before changing railway data."; return@launch }
        message.value = runCatching {
            val input = if (uri == null) context.assets.open("sample_pack.json")
                else requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open file" }
            repo.importPack(input)
            "Railway data installed."
        }.getOrElse { "Import failed. Your previous data is unchanged.\n${it.message}" }
    }

    fun arm(route: Route, setting: AlarmSetting) = viewModelScope.launch {
        val a = from ?: return@launch
        val b = to ?: return@launch
        AlarmRinger.stop(context)
        store.clear()
        store.save(ActiveJourney(route.id, a.id, b.id, b.name, setting, System.currentTimeMillis()))
        runCatching { TrackingService.start(context) }
            .onFailure { message.value = "Tracking could not start. The journey is NOT armed."; store.clear() }
    }

    fun acknowledge() {
        context.sendBroadcast(android.content.Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACK))
    }

    fun resumeService() { runCatching { TrackingService.start(context) } }
    fun togglePause() = viewModelScope.launch { store.update { it.copy(paused = !it.paused) } }

    fun end(completed: Boolean) = viewModelScope.launch {
        val j = store.current() ?: return@launch
        TrackingService.stop(context)
        BackupAlarm.cancel(context)
        AlarmRinger.stop(context)
        Notifications.cancel(context, Notifications.ALARM_ID)
        repo.addHistory(HistoryEntity(
            from = repo.station(j.fromId)?.name ?: j.fromId, to = j.toName,
            startedAt = j.startedAt, endedAt = System.currentTimeMillis(),
            alarm = "${j.setting.value.toInt()} ${if (j.setting.mode == AlarmMode.TIME) "min" else "km"}",
            status = if (completed) "Arrived" else "Cancelled"))
        store.clear()
    }

    fun clearHistory() = viewModelScope.launch { repo.clearHistory() }
}
