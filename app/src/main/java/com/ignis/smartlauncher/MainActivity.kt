package com.ignis.smartlauncher

import android.Manifest
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.bluetooth.BluetoothAdapter
import android.net.wifi.WifiManager
import android.os.Build
import android.app.AlarmManager
import android.app.PendingIntent
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.view.WindowManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private var crashHandlerSet = false

class MainActivity : ComponentActivity() {
    private var showApps by mutableStateOf(false)
    private var pickRadio by mutableStateOf(false)
    private var pickPhone by mutableStateOf(false)
    private var splitHelp by mutableStateOf(false)
    private var report by mutableStateOf<String?>(null)
    private var speed by mutableStateOf<Int?>(null)
    private var place by mutableStateOf("")
    private var position by mutableStateOf<Pair<Double, Double>?>(null)
    private var lastFix = 0L
    private var lastGeocoded: Location? = null
    private var geocoding = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.provider == LocationManager.GPS_PROVIDER) {
                lastFix = System.currentTimeMillis()
                val kmh = if (l.hasSpeed()) (l.speed * 3.6f).toInt() else 0
                speed = if (kmh < 3) 0 else kmh
            }
            position = l.latitude to l.longitude
            val previous = lastGeocoded
            if (!geocoding && (previous == null || previous.distanceTo(l) > 300f)) {
                geocoding = true
                Thread {
                    try {
                        @Suppress("DEPRECATION")
                        val a = Geocoder(this@MainActivity, Locale.getDefault())
                            .getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()
                        val name = listOfNotNull(a?.subLocality, a?.locality).distinct().joinToString(", ")
                        if (name.isNotBlank()) runOnUiThread { place = name; lastGeocoded = l }
                    } catch (_: Exception) {
                    } finally {
                        geocoding = false
                    }
                }.start()
            }
        }
        // Required on older Android versions, otherwise the app can crash.
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private fun startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        manager.removeUpdates(locationListener)
        listOf(LocationManager.GPS_PROVIDER to 1000L, LocationManager.NETWORK_PROVIDER to 10_000L).forEach { (p, ms) ->
            if (manager.allProviders.contains(p)) manager.requestLocationUpdates(p, ms, 0f, locationListener)
        }
    }

    override fun onStop() {
        (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(locationListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Also picks up location right after the permission dialog closes.
        startLocation()
        hideBars()
    }

    // Name of the connected Wi-Fi network. Needs Location to be on.
    @Suppress("DEPRECATION")
    private fun wifiName(): String = try {
        val info = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo
        val name = info?.ssid?.trim('"')
        if (info?.supplicantState != android.net.wifi.SupplicantState.COMPLETED) "Not connected"
        else if (name == null || name == "<unknown ssid>") "Connected" else name
    } catch (_: Exception) {
        "Wi-Fi settings"
    }

    // Connected paired devices. Head units with a separate Bluetooth module report none.
    @Suppress("DEPRECATION", "MissingPermission")
    private fun bluetoothName(): String = try {
        BluetoothAdapter.getDefaultAdapter()?.bondedDevices
            ?.filter { it.javaClass.getMethod("isConnected").invoke(it) == true }
            ?.joinToString { it.name ?: "Device" }
            ?.ifBlank { null } ?: "Bluetooth settings"
    } catch (_: Exception) {
        "Bluetooth settings"
    }

    // Restarts the launcher after a crash, at most once every 15 seconds to avoid a loop.
    private fun restartOnCrash() {
        val app = applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (crashHandlerSet) return
        crashHandlerSet = true
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val prefs = app.getSharedPreferences("crash", Context.MODE_PRIVATE)
            val time = System.currentTimeMillis()
            if (time - prefs.getLong("time", 0) > 15_000) {
                prefs.edit().putLong("time", time).commit()
                val intent = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pending = PendingIntent.getActivity(app, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
                    .set(AlarmManager.RTC, time + 800, pending)
                android.os.Process.killProcess(android.os.Process.myPid())
            } else previous?.uncaughtException(thread, error)
        }
    }

    // Pressing Home while the app list is open returns to the dashboard.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showApps = false
        pickRadio = false
        pickPhone = false
    }

    // Hides the system bars again every time the launcher comes back to the front.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restartOnCrash()
        hideBars()
        radioApp = findRadio()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        } else if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color(0xFF101820),
                surface = Color(0xFF263544),
                primary = Color(0xFF8CC8FF)
            )) {
                if (splitHelp) AlertDialog(
                    onDismissRequest = { splitHelp = false },
                    title = { Text("Turn on split screen") },
                    text = { Text("On the next screen open Car settings (Accessibility), choose Ignis Radio and Split Screen and switch it on.") },
                    confirmButton = { TextButton({ splitHelp = false; openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }) { Text("OPEN") } },
                    dismissButton = { TextButton({ splitHelp = false }) { Text("CANCEL") } }
                )
                report?.let { details ->
                    AlertDialog(
                        onDismissRequest = { report = null },
                        title = { Text("Radio details") },
                        text = { Text(details, fontSize = 13.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
                        confirmButton = { TextButton({ report = null }) { Text("CLOSE") } }
                    )
                }
                if (showApps) AllApps(
                    title = if (pickRadio) "CHOOSE YOUR RADIO APP" else if (pickPhone) "CHOOSE YOUR PHONE APP" else "< BACK",
                    onClose = { showApps = false; pickRadio = false; pickPhone = false },
                    onSelect = { name ->
                        if (pickRadio) {
                            saveRadio(name)
                            showApps = false
                            pickRadio = false
                        }
                        if (pickPhone) {
                            getSharedPreferences("radio", Context.MODE_PRIVATE).edit().putString("phone", name).apply()
                            showApps = false
                            pickPhone = false
                        }
                        openAppOrMarket(name)
                    }
                )
                else LauncherScreen(
                    onOpenApps = { showApps = true },
                    onRefresh = { recreate() },
                    onShowReport = {
                        val prefs = getSharedPreferences("radio", Context.MODE_PRIVATE)
                        report = "Screen reader: ${if (ScreenReaderService.instance != null) "ON" else "OFF"}\n" +
                            "Chosen radio: ${prefs.getString("package", "none")}\n" +
                            "Media apps: ${mediaSessions().joinToString { it.packageName }.ifBlank { "none" }}\n" +
                            (prefs.getString("report", null) ?: "Radio screen not read yet")
                    },
                    wifiName = { wifiName() },
                    bluetoothName = { bluetoothName() },
                    onOpenSettings = { openSettings(Settings.ACTION_SETTINGS) },
                    speed = { speed?.takeIf { System.currentTimeMillis() - lastFix < 5000 } },
                    place = { place },
                    position = { position },
                    mapsActive = { mapsActive() },
                    onSplit = { splitMaps() },
                    onOpenWifi = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                    onOpenBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                    onOpenMaps = { openAppOrMarket(MAPS) },
                    onOpenRadio = { openRadioApp() },
                    onChooseRadio = { pickRadio = true; showApps = true },
                    onOpenAmazon = { openAmazonMusic() },
                    readNowPlaying = { nowPlaying() },
                    onAllowAccess = { openNotificationAccess() },
                    onOpenPhone = {
                        val phone = getSharedPreferences("radio", Context.MODE_PRIVATE).getString("phone", null)
                        if (phone != null && appIntent(phone) != null) openAppOrMarket(phone)
                        else { pickPhone = true; showApps = true }
                    },
                    onChoosePhone = { pickPhone = true; showApps = true },
                    onOpenMusic = { openAppOrMarket("com.google.android.apps.youtube.music") }
                )
            }
        }
    }

    private fun openAppOrMarket(packageName: String) {
        val launch = appIntent(packageName)
        if (launch != null) startActivity(launch) else message("App not installed: $packageName")
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // The chosen app first, then known head-unit radios, then any app with "radio" in its name.
    private fun findRadio(): String? {
        val saved = getSharedPreferences("radio", Context.MODE_PRIVATE).getString("package", null)
        val known = listOfNotNull(saved, "com.android.fmradio", "com.ts.radio", "com.syu.radio", "com.tw.radio")
        val found = known.firstOrNull { appIntent(it) != null && !it.contains("settings", true) }
            ?: packageManager.getInstalledApplications(0)
                .filter { it.packageName != packageName && !it.packageName.contains("settings", true) }
                .filter { it.loadLabel(packageManager).toString().contains("radio", ignoreCase = true) }
                .firstOrNull { appIntent(it.packageName) != null }
                ?.packageName
        if (found != null) saveRadio(found)
        return found
    }

    private fun saveRadio(name: String) {
        getSharedPreferences("radio", Context.MODE_PRIVATE).edit().putString("package", name).apply()
        radioApp = name
    }

    private var radioApp: String? = null

    private fun openRadioApp() {
        val radio = findRadio()
        if (radio == null) {
            message("Choose your radio app")
            pickRadio = true
            showApps = true
            return
        }
        val others = mediaSessions().filter { it.packageName != radio.substringBefore('/') && it.isPlaying() }
        others.forEach { it.transportControls.pause() }
        if (audio().isMusicActive) takeAudioFocus()
        openAppOrMarket(radio)
    }

    private fun openAmazonMusic() {
        // Asks the radio to stop. Skipped if music is already playing, so it isn't paused.
        if (!audio().isMusicActive) takeAudioFocus()
        openAppOrMarket("com.amazon.mp3")
    }

    private fun audio() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Suppress("DEPRECATION")
    private fun takeAudioFocus() {
        val listener = AudioManager.OnAudioFocusChangeListener { }
        audio().requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        audio().abandonAudioFocus(listener)
    }

    private fun hasNotificationAccess(): Boolean =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true

    private fun mediaSessions(): List<MediaController> = try {
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        manager.getActiveSessions(ComponentName(this, NowPlayingListener::class.java))
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun MediaController.isPlaying() = playbackState?.state == PlaybackState.STATE_PLAYING

    private fun nowPlaying(): String? {
        val playing = mediaSessions().firstOrNull { it.isPlaying() }
        if (playing != null) {
            val data = playing.metadata
            val text = listOfNotNull(
                data?.getString(MediaMetadata.METADATA_KEY_TITLE),
                data?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ).joinToString(" · ")
            if (text.isNotBlank()) return text
        }
        // Fallback: whatever the radio app shows in its notification.
        val radio = radioApp?.substringBefore('/')
        val extras = try {
            NowPlayingListener.instance?.activeNotifications
                ?.firstOrNull { it.packageName == radio }?.notification?.extras
        } catch (_: SecurityException) {
            null
        }
        val text = listOfNotNull(
            extras?.getCharSequence("android.title"),
            extras?.getCharSequence("android.text")
        ).joinToString(" · ")
        if (text.isNotBlank()) return text
        if (ScreenReaderService.instance == null) return null
        return ScreenReaderService.lastStation(this)?.let { stationLabel(it) }
            ?: "Open Radio once to read the station"
    }

    private fun mapsActive(): Boolean {
        val navigating = try {
            NowPlayingListener.instance?.activeNotifications
                ?.any { it.packageName == MAPS && it.isOngoing } == true
        } catch (_: SecurityException) {
            false
        }
        return navigating || ScreenReaderService.lastApp == MAPS
    }

    private fun splitMaps() {
        val service = ScreenReaderService.instance
        if (service == null) {
            splitHelp = true
        } else service.splitWithMaps("$packageName/$packageName.SplitPanelActivity")
    }

    // Asks for whichever of the two permissions is still missing.
    private fun openNotificationAccess() {
        openSettings(
            if (ScreenReaderService.instance == null) Settings.ACTION_ACCESSIBILITY_SETTINGS
            else "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
        )
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

// Normal launch entry, or the first open screen for apps that have none.
internal fun Context.appIntent(name: String): Intent? {
    if ('/' in name) {
        val component = ComponentName.unflattenFromString(name) ?: return null
        val intent = Intent(Intent.ACTION_MAIN).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (intent.resolveActivity(packageManager) != null) intent else null
    }
    packageManager.getLaunchIntentForPackage(name)?.let { return it }
    val activity = try {
        packageManager.getPackageInfo(name, PackageManager.GET_ACTIVITIES).activities
            ?.firstOrNull { it.exported && it.enabled && it.permission == null }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } ?: return null
    return Intent().setClassName(name, activity.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

private const val MAPS = "com.google.android.apps.maps"

private data class Palette(val background: Color, val card: Color, val text: Color, val muted: Color, val accent: Color)

private val NightColors = Palette(Color(0xFF101820), Color(0xFF263544), Color.White, Color(0xFFB8C4D0), Color(0xFF8CC8FF))
private val DayColors = Palette(Color(0xFFE9EEF5), Color.White, Color(0xFF0B1520), Color(0xFF3D4C5C), Color(0xFF0B63C4))
private val LocalColors = staticCompositionLocalOf { NightColors }

@Composable
private fun SmallButton(title: String, icon: ImageVector, c: Palette, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(76.dp).fillMaxHeight()
            .background(c.card, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(26.dp))
        Text(title, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

private data class AppEntry(val name: String, val packageName: String, val icon: Bitmap)

@Composable
private fun AllApps(title: String, onClose: () -> Unit, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val manager = context.packageManager
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val listed = manager.queryIntentActivities(query, 0).map {
                Triple(ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString(),
                    it.loadLabel(manager).toString(), it.loadIcon(manager))
            }
            val listedPackages = listed.map { it.first.substringBefore('/') }.toSet()
            // Some built-in radios have no app icon entry, so add them by name.
            val hidden = manager.getInstalledApplications(0).filter {
                it.packageName !in listedPackages &&
                    listOf("radio", "phone", "dial", "bluetooth").any { word -> it.loadLabel(manager).toString().contains(word, ignoreCase = true) } &&
                    context.appIntent(it.packageName) != null
            }.map { Triple(it.packageName, it.loadLabel(manager).toString(), it.loadIcon(manager)) }
            (listed + hidden)
                .filter { it.first.substringBefore('/') != context.packageName }
                .map { (id, label, drawable) ->
                    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0, 0, 96, 96)
                    drawable.draw(Canvas(bitmap))
                    AppEntry(label, id, bitmap)
                }
                .sortedBy { it.name.lowercase() }
        }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(NightColors.background).padding(20.dp)) {
        Text(title, color = NightColors.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
        LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.fillMaxSize()) {
            items(apps) { app ->
                Column(
                    modifier = Modifier.clickable { onSelect(app.packageName) }.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(app.icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(56.dp))
                    Text(app.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherScreen(
    onOpenWifi: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenMaps: () -> Unit,
    onOpenRadio: () -> Unit,
    onChooseRadio: () -> Unit,
    onOpenPhone: () -> Unit,
    onChoosePhone: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenAmazon: () -> Unit,
    readNowPlaying: () -> String?,
    onAllowAccess: () -> Unit,
    onOpenApps: () -> Unit,
    mapsActive: () -> Boolean,
    onSplit: () -> Unit,
    onRefresh: () -> Unit,
    onShowReport: () -> Unit,
    wifiName: () -> String,
    bluetoothName: () -> String,
    onOpenSettings: () -> Unit,
    speed: () -> Int?,
    place: () -> String,
    position: () -> Pair<Double, Double>?
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var weather by remember { mutableStateOf("") }
    var weatherDetail by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<String?>(null) }

    var wifi by remember { mutableStateOf("") }
    var bluetooth by remember { mutableStateOf("") }
    var apiDay by remember { mutableStateOf<Boolean?>(null) }
    var showSplit by remember { mutableStateOf(false) }
    // Sunrise and sunset from the weather service; 6 AM to 6 PM when offline.
    val hour = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
    val isDay = apiDay ?: (hour in 6..17)
    val c = if (isDay) DayColors else NightColors

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            playing = readNowPlaying()
            wifi = wifiName()
            bluetooth = bluetoothName()
            showSplit = mapsActive()
            delay(1000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val result = withContext(Dispatchers.IO) {
                    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${position()?.first ?: 17.3850}&longitude=${position()?.second ?: 78.4867}&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,is_day&timezone=Asia%2FKolkata")
                    val connection = url.openConnection()
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 10_000
                    val text = connection.getInputStream().bufferedReader().use { it.readText() }
                    val current = JSONObject(text).getJSONObject("current")
                    val temp = current.getDouble("temperature_2m").toInt()
                    val humidity = current.getInt("relative_humidity_2m")
                    val wind = current.getDouble("wind_speed_10m").toInt()
                    val code = current.getInt("weather_code")
                    val label = weatherLabel(code)
                    apiDay = current.getInt("is_day") == 1
                    "$temp°C|$label|Humidity $humidity% · Wind $wind km/h"
                }
                val parts = result.split("|")
                weather = parts.getOrElse(0) { "--°C" }
                weatherDetail = parts.getOrElse(1) { "Weather unavailable" } + " · " +
                    parts.getOrElse(2) { "" }
            } catch (_: Exception) {
                weather = ""
                apiDay = null
            }
            // Retry soon while offline, otherwise refresh every 30 minutes.
            delay(if (weather.isEmpty()) 30_000L else 30 * 60 * 1000L)
        }
    }

    val time = remember(now) { SimpleDateFormat("h:mm", Locale.getDefault()).format(Date(now)) }
    val amPm = remember(now) { SimpleDateFormat("a", Locale.getDefault()).format(Date(now)) }
    val date = remember(now) { SimpleDateFormat("EEEE\ndd MMMM yyyy", Locale.getDefault()).format(Date(now)).uppercase(Locale.getDefault()) }

    CompositionLocalProvider(LocalColors provides c) {
    Row(
        modifier = Modifier.fillMaxSize().background(c.background).padding(22.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(
            modifier = Modifier.weight(1.12f).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DirectionsCar, null, tint = c.accent, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(10.dp))
                Text("IGNIS SMART", color = c.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.weight(1f))
                Text("V1.7", color = c.muted, fontSize = 12.sp)
                Spacer(Modifier.width(12.dp))
                Icon(Icons.Default.Home, "Refresh", tint = c.accent,
                    modifier = Modifier.size(40.dp).clickable(onClick = onRefresh).padding(4.dp))
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(time, color = c.text, fontSize = 76.sp, fontWeight = FontWeight.Black, lineHeight = 78.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(amPm, color = c.accent, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 12.dp))
                }
                Text(
                    date,
                    color = c.text,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.7.sp,
                    lineHeight = 26.sp
                )
                Spacer(Modifier.height(5.dp))
                if (weather.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (isDay) Icons.Default.WbSunny else Icons.Default.NightsStay, null, tint = Color(0xFFFFC857), modifier = Modifier.size(44.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(weather, color = c.text, fontSize = 30.sp, fontWeight = FontWeight.Black)
                            Text(weatherDetail, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        }
                    }
                }
                // "now" ticks every second, which redraws speed and location.
                key(now) {
                    Text("${speed()?.toString() ?: "--"} km/h  ·  ${place().ifBlank { "Locating…" }}",
                        color = c.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .background(c.card, RoundedCornerShape(14.dp))
                        .combinedClickable(onClick = { if (playing == null) onAllowAccess() }, onLongClick = onShowReport)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("NOW PLAYING", color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(playing ?: "Tap to allow access", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SmallButton("ALL APPS", Icons.Default.Apps, c, onOpenApps)
                if (showSplit) SmallButton("SPLIT", Icons.Default.VerticalSplit, c, onSplit)
            }
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tiles = listOf(
                Tile("RADIO", "Hold to change", Icons.Default.Radio, onOpenRadio, onChooseRadio),
                Tile("BLUETOOTH", bluetooth, Icons.Default.Bluetooth, onOpenBluetooth),
                Tile("WI-FI", wifi, Icons.Default.Wifi, onOpenWifi),
                Tile("CALLS", "Hold to change", Icons.Default.Call, onOpenPhone, onChoosePhone),
                Tile("MUSIC", "Music app", Icons.Default.MusicNote, onOpenMusic),
                Tile("AMAZON", "Amazon Music", Icons.Default.LibraryMusic, onOpenAmazon),
                Tile("MAPS", "Navigation", Icons.Default.Map, onOpenMaps),
                Tile("SETTINGS", "System", Icons.Default.Settings, onOpenSettings)
            )
            tiles.chunked(if (tiles.size <= 4) 2 else 3).forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { t ->
                        DashboardTile(t.title, t.subtitle, t.icon, Modifier.weight(1f), t.onClick, t.onLongClick)
                    }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val c = LocalColors.current
    Column(
        modifier = modifier.fillMaxHeight()
            .background(c.card, RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = c.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class Tile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null
)

// Hyderabad stations. Other frequencies are shown as numbers.
private fun stationLabel(frequency: String): String {
    val name = when (frequency.toFloatOrNull()?.let { Math.round(it * 10) }) {
        904 -> "Bol Radio"
        911 -> "Radio City"
        927 -> "BIG FM"
        935 -> "Red FM"
        983 -> "Radio Mirchi"
        1028 -> "Vividh Bharati"
        1064 -> "Magic FM"
        1078 -> "Radio Charminar"
        else -> null
    }
    return if (name == null) "FM $frequency" else "$name · $frequency"
}

private fun weatherLabel(code: Int): String = when (code) {
    0 -> "Clear sky"
    1, 2 -> "Mostly clear"
    3 -> "Cloudy"
    45, 48 -> "Foggy"
    51, 53, 55 -> "Drizzle"
    61, 63, 65, 80, 81, 82 -> "Rain"
    71, 73, 75, 77 -> "Snow"
    95, 96, 99 -> "Thunderstorm"
    else -> "Current conditions"
}
