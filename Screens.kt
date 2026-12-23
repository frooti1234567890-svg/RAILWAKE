package com.railwake.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import com.railwake.alarm.BackupAlarm
import com.railwake.core.*
import com.railwake.tracking.TrackingState

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
private fun Context.canNotify() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun Title(text: String) = Text(text, fontSize = 30.sp, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Note(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Big(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(text) }

@Composable
fun RailWakeApp(vm: MainViewModel = hiltViewModel()) {
    val onboarded by vm.onboarded.collectAsStateWithLifecycle()
    val journey by vm.journey.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
        when {
            onboarded == null -> Page { Title("RailWake"); Note("Sleep peacefully. Wake before your station.") }
            onboarded == false -> Onboarding(vm::finishOnboarding)
            journey != null -> ActiveScreen(vm)
            else -> {
                val nav = rememberNavController()
                NavHost(nav, "home") {
                    composable("home") { Home(vm) { nav.navigate(it) } }
                    composable("from") { Search(vm, "Boarding station") { vm.from = it; nav.navigate("to") } }
                    composable("to") { Search(vm, "Destination") { vm.to = it; nav.navigate("setup") } }
                    composable("setup") { Setup(vm) }
                    composable("data") { Data(vm) }
                    composable("history") { History(vm) }
                }
            }
        }
    }
    message?.let {
        AlertDialog(onDismissRequest = { vm.message.value = null }, text = { Text(it) },
            confirmButton = { TextButton({ vm.message.value = null }) { Text("OK") } })
    }
}

@Composable
private fun Onboarding(done: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val pages = listOf(
        "Never miss your station again." to "RailWake tracks your train journey and alerts you before your destination, even without internet.",
        "Works beyond network coverage." to "GPS works without mobile data when satellite signals are available. Route data is stored and ETA is calculated on your phone. Your journey data stays on your phone.",
        "Better GPS. Better accuracy." to "Keep your phone near a window. Metal coaches weaken satellite signals, and tunnels and covered areas block them.",
        "Permissions" to "We ask for location and notifications only when you arm your first journey. No app can guarantee an alarm: keep your phone charged, raise the alarm volume and check Do Not Disturb.",
    )
    Page {
        Spacer(Modifier.height(80.dp))
        Title(pages[page].first)
        Text(pages[page].second, fontSize = 18.sp)
        Spacer(Modifier.height(40.dp))
        Big(if (page == pages.lastIndex) "Get started" else "Next") { if (page == pages.lastIndex) done() else page++ }
    }
}

@Composable
private fun Home(vm: MainViewModel, go: (String) -> Unit) {
    val context = LocalContext.current
    val count by vm.stationCount.collectAsStateWithLifecycle()
    val battery = remember { context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
    Page {
        Title("RailWake")
        Note("100% OFFLINE • ON-DEVICE ONLY")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(if (count == 0) "No railway data installed" else "Railway data: $count stations")
                Text("Battery: $battery%")
                Text(if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) "Precise location: allowed" else "Precise location: not allowed yet")
                Text(if (context.canNotify()) "Notifications: allowed" else "Notifications: not allowed yet")
            }
        }
        if (battery in 0..20) Text("Low battery: tracking and alarm may stop. Plug in before sleeping.", color = MaterialTheme.colorScheme.error)
        Big("Start a journey", count > 0) { vm.search(""); go("from") }
        OutlinedButton({ go("data") }, Modifier.fillMaxWidth()) { Text("Railway data and permissions") }
        OutlinedButton({ go("history") }, Modifier.fillMaxWidth()) { Text("Journey history and privacy") }
    }
}

@Composable
private fun Search(vm: MainViewModel, title: String, pick: (com.railwake.data.StationEntity) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val results by vm.results.collectAsStateWithLifecycle()
    LaunchedEffect(q) { vm.search(q) }
    Page {
        Title(title)
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Name, code or city") }, singleLine = true,
            trailingIcon = { if (q.isNotEmpty()) TextButton({ q = "" }) { Text("Clear") } })
        if (q.isNotBlank() && results.isEmpty()) Note("No station found in the installed data.")
        results.forEach { s ->
            Column(Modifier.fillMaxWidth().clickable { pick(s) }.padding(vertical = 10.dp)) {
                Text("${s.name} (${s.code})", fontSize = 20.sp)
                Note(listOf(s.city, s.state).filter { it.isNotBlank() }.joinToString(", "))
            }
        }
    }
}

@Composable
private fun Setup(vm: MainViewModel) {
    val context = LocalContext.current
    val routes by vm.routes.collectAsStateWithLifecycle()
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    var byTime by rememberSaveable { mutableStateOf(true) }
    var value by rememberSaveable { mutableStateOf("30") }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.loadRoutes() }

    val number = value.toDoubleOrNull()?.takeIf { it > 0 && it <= 500 }
    val permissions = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION) && context.canNotify()) confirm = true
        else vm.message.value = "Not armed. RailWake needs precise location to follow the train and notifications to show the alarm. Allow both in Android Settings."
    }

    Page {
        Title("${vm.from?.code} → ${vm.to?.code}")
        val list = routes ?: run { Note("Looking up routes…"); return@Page }
        if (list.isEmpty()) { Text("The installed data has no route from ${vm.from?.name} to ${vm.to?.name}."); return@Page }
        list.forEachIndexed { i, r ->
            Card(Modifier.fillMaxWidth().clickable { chosen = i }) {
                Row(Modifier.padding(12.dp)) {
                    RadioButton(i == chosen, { chosen = i })
                    Column {
                        Text(r.name)
                        val a = r.kmOf(vm.from!!.id)!!
                        val b = r.kmOf(vm.to!!.id)!!
                        Note("%.0f km • ".format(b - a) + r.stops.filter { it.km in a..b }.joinToString(" – ") { it.station.code })
                        if (!r.hasGeometry) Note("No surveyed track: position accuracy is lower.")
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(byTime, { byTime = true; value = "30" }, { Text("Time before") })
            FilterChip(!byTime, { byTime = false; value = "10" }, { Text("Distance before") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (byTime) listOf(15, 20, 30, 45, 60) else listOf(2, 5, 10, 15)).forEach {
                FilterChip(value == "$it", { value = "$it" }, { Text("$it") })
            }
        }
        OutlinedTextField(value, { value = it }, label = { Text(if (byTime) "Minutes" else "Kilometres") }, singleLine = true)
        number?.let {
            Note("First alert about ${it.toInt()} ${if (byTime) "minutes" else "km"} before ${vm.to?.name}, then louder stages. If GPS is lost, the alarm errs early.")
        }
        Big("ARM MY RAILWAKE", number != null) { ask.launch(permissions) }
    }

    val route = routes?.getOrNull(chosen)
    if (confirm && route != null && number != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Arm this journey?") },
        text = {
            Text("${vm.from?.name} → ${vm.to?.name}\n${route.name}\n${number.toInt()} ${if (byTime) "min" else "km"} before\n\n" +
                "Keep the phone charged and near a window. Turn up alarm volume. Do not force-stop RailWake." +
                if (!BackupAlarm.canBeExact(context)) "\n\nExact alarms are off, so the backup alarm may be late." else "")
        },
        confirmButton = {
            TextButton({ confirm = false; vm.arm(route, AlarmSetting(if (byTime) AlarmMode.TIME else AlarmMode.DISTANCE, number)) }) { Text("Arm") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}

@Composable
private fun ActiveScreen(vm: MainViewModel) {
    val journey by vm.journey.collectAsStateWithLifecycle()
    val snap by TrackingState.snapshot.collectAsStateWithLifecycle()
    var ending by remember { mutableStateOf(false) }
    val j = journey ?: return
    LaunchedEffect(Unit) { vm.resumeService() }
    Page {
        Note("Destination")
        Title(j.toName)
        val s = snap
        if (s == null) Note("Starting tracking…") else {
            Text(s.etaMinutes?.let { "${it.toInt()} min" } ?: "--", fontSize = 64.sp)
            Text("%.1f km".format(s.remainingKm), fontSize = 44.sp)
            val total = s.km + s.remainingKm
            if (total > 0) LinearProgressIndicator({ (s.km / total).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
            Note("Speed: ${s.speedKmh?.toInt()?.let { "$it km/h" } ?: "unknown"}")
            Note("GPS: ${s.secondsSinceFix?.let { "$it s ago, ±${s.accuracyM?.toInt()} m" } ?: "no fix yet"}")
            Note("Confidence: ${s.confidence.name.lowercase()} • Tracking: ${s.mode.name.lowercase().replace('_', ' ')}")
            Note("Movement: ${s.movement.name.lowercase().replace('_', ' ')} • Alarm: ${if (s.stage == Stage.NONE) "armed" else s.stage.name.lowercase()}")
            if (s.movement == Movement.OUTER_HALT) Note("Possibly an outer-signal halt. This cannot be confirmed. Your alarm is unchanged.")
            if (s.confidence == Confidence.LOW) Text("Position uncertain. Distance shows the last reliable point; the alarm assumes you may be closer.", color = MaterialTheme.colorScheme.error)
            if (s.offRoute) Text("GPS is away from the selected route. Check that you chose the right one.", color = MaterialTheme.colorScheme.error)
        }
        Note("Offline mode cannot detect diversions or platform changes. Listen for railway announcements.")
        if (j.stage > j.acknowledged) Big("I'm awake") { vm.acknowledge() }
        OutlinedButton(vm::togglePause, Modifier.fillMaxWidth()) { Text(if (j.paused) "Resume tracking" else "Pause GPS tracking") }
        if (j.paused) Note("GPS is paused. The alarm now relies on worst-case estimates.")
        OutlinedButton({ ending = true }, Modifier.fillMaxWidth()) { Text("End journey") }
    }
    if (ending) AlertDialog(onDismissRequest = { ending = false }, title = { Text("End this journey?") },
        text = { Text("All alarms for it will be cancelled.") },
        confirmButton = { TextButton({ ending = false; vm.end(true) }) { Text("I have arrived") } },
        dismissButton = {
            Row {
                TextButton({ ending = false; vm.end(false) }) { Text("Cancel journey") }
                TextButton({ ending = false }) { Text("Keep") }
            }
        })
}

@Composable
private fun Data(vm: MainViewModel) {
    val context = LocalContext.current
    val packs by vm.packs.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> vm.import(uri) } }
    fun open(action: String) {
        runCatching { context.startActivity(Intent(action, Uri.parse("package:${context.packageName}"))) }
            .onFailure { vm.message.value = "This setting is not available on your phone." }
    }
    Page {
        Title("Railway data")
        if (packs.isEmpty()) Note("Nothing installed.")
        packs.forEach { Text("${it.name}\nVersion ${it.version} • ${it.bytes / 1024} KB\nSource: ${it.source}\nSHA-256: ${it.sha256.take(16)}…") }
        Big("Import a data pack (JSON)") { pick.launch(arrayOf("application/json", "application/octet-stream")) }
        OutlinedButton({ vm.import(null) }, Modifier.fillMaxWidth()) { Text("Load FICTIONAL sample data") }
        Title("Permissions")
        OutlinedButton({ open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }, Modifier.fillMaxWidth()) { Text("App permissions and battery") }
        if (Build.VERSION.SDK_INT >= 34) OutlinedButton({ open(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) }, Modifier.fillMaxWidth()) { Text("Allow full-screen alarm") }
        Note("Some phones stop background apps. Set RailWake's battery use to Unrestricted.")
    }
}

@Composable
private fun History(vm: MainViewModel) {
    val items by vm.history.collectAsStateWithLifecycle()
    Page {
        Title("Your journey belongs to you.")
        Note("Location is processed on this phone. No account, no server, no analytics code of ours.")
        items.forEach { Text("${it.from} → ${it.to}\n${java.text.DateFormat.getDateTimeInstance().format(it.startedAt)} • ${it.alarm} • ${it.status} • ${(it.endedAt - it.startedAt) / 60000} min") }
        if (items.isEmpty()) Note("No journeys yet.") else OutlinedButton(vm::clearHistory, Modifier.fillMaxWidth()) { Text("Delete all history") }
    }
}
