package com.railwake.alarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.railwake.core.AlarmPolicy
import com.railwake.settings.JourneyStore
import com.railwake.tracking.TrackingState
import com.railwake.ui.RailWakeTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class AlarmActivity : ComponentActivity() {
    @Inject lateinit var store: JourneyStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RailWakeTheme {
                val journey by store.active.collectAsState(null)
                val snap by TrackingState.snapshot.collectAsState()
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                        Text("YOUR STATION IS APPROACHING", fontSize = 28.sp, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(24.dp))
                        Text(journey?.toName ?: "", fontSize = 44.sp, textAlign = TextAlign.Center)
                        snap?.let {
                            Text("%.1f km  •  %s".format(it.remainingKm,
                                it.etaMinutes?.let { m -> "about ${m.toInt()} min" } ?: "ETA unknown"), fontSize = 24.sp)
                            Text("Stage: ${it.stage.name.lowercase()}  •  confidence: ${it.confidence.name.lowercase()}")
                        } ?: Text("No live GPS data. Check your position.")
                        Spacer(Modifier.height(48.dp))
                        Button({ send(AlarmReceiver.ACK); finish() }, Modifier.fillMaxWidth().height(80.dp)) {
                            Text("I'M AWAKE", fontSize = 24.sp)
                        }
                        val s = snap
                        if (s != null) AlarmPolicy.snoozeMinutes.filter { AlarmPolicy.canSnooze(s.stage, s.earliestMinutes, it) }
                            .forEach { m -> TextButton({ snooze(m) }) { Text("Snooze $m min") } }
                        if (s != null && !AlarmPolicy.canSnooze(s.stage, s.earliestMinutes, 1))
                            Text("Snooze is off: your station is too close.")
                    }
                }
            }
        }
    }

    private fun send(action: String) = sendBroadcast(android.content.Intent(this, AlarmReceiver::class.java).setAction(action))

    private fun snooze(minutes: Int) {
        lifecycleScope.launch {
            // Silence now and re-arm; the unacknowledged state is kept.
            AlarmRinger.stop(this@AlarmActivity)
            BackupAlarm.schedule(this@AlarmActivity, System.currentTimeMillis() + minutes * 60_000L)
            TrackingState.snoozedUntil = android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
            finish()
        }
    }
}
