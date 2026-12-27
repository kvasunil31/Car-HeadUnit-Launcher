package com.ignis.smartlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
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

class MainActivity : ComponentActivity() {
    private var showApps by mutableStateOf(false)

    // Pressing Home while the app list is open returns to the dashboard.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showApps = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color(0xFF101820),
                surface = Color(0xFF263544),
                primary = Color(0xFF8CC8FF)
            )) {
                if (showApps) AllApps(onClose = { showApps = false })
                else LauncherScreen(
                    onOpenApps = { showApps = true },
                    mapsActive = { mapsActive() },
                    onSplit = { splitMaps() },
                    onOpenWifi = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                    onOpenBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                    onOpenMaps = { openAppOrMarket(MAPS) },
                    onOpenRadio = { openRadioApp() },
                    onOpenAmazon = { openAmazonMusic() },
                    readNowPlaying = { nowPlaying() },
                    onAllowAccess = { openNotificationAccess() },
                    onOpenPhone = { openAppOrMarket("com.android.dialer") },
                    onOpenMusic = { openAppOrMarket("com.google.android.apps.youtube.music") }
                )
            }
        }
    }

    private fun openAppOrMarket(packageName: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) startActivity(launch)
        else startActivity(Intent(Settings.ACTION_SETTINGS))
    }

    // Finds the head unit's own radio app by its name, so no package name is needed.
    private val radioApp: String? by lazy {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(query, 0)
            .firstOrNull { it.loadLabel(packageManager).toString().equals("Radio", ignoreCase = true) }
            ?.activityInfo?.packageName
    }

    private fun openRadioApp() {
        val radio = radioApp
        val others = mediaSessions().filter { it.packageName != radio && it.isPlaying() }
        others.forEach { it.transportControls.pause() }
        if (audio().isMusicActive) takeAudioFocus()
        openAppOrMarket(radio ?: "com.ts.radio")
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
        if (!hasNotificationAccess()) return null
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
        val radio = radioApp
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
        return ScreenReaderService.lastStation(this)?.let { "FM $it (last seen)" }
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
        if (service == null) openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        else service.splitWithMaps(radioApp)
    }

    // Asks for whichever of the two permissions is still missing.
    private fun openNotificationAccess() {
        openSettings(
            if (!hasNotificationAccess()) "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
            else Settings.ACTION_ACCESSIBILITY_SETTINGS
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
private fun AllApps(onClose: () -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val manager = context.packageManager
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            manager.queryIntentActivities(query, 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .map {
                    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
                    val drawable = it.loadIcon(manager)
                    drawable.setBounds(0, 0, 96, 96)
                    drawable.draw(Canvas(bitmap))
                    AppEntry(it.loadLabel(manager).toString(), it.activityInfo.packageName, bitmap)
                }
                .sortedBy { it.name.lowercase() }
        }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(NightColors.background).padding(20.dp)) {
        Text("< BACK", color = NightColors.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
        LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.fillMaxSize()) {
            items(apps) { app ->
                Column(
                    modifier = Modifier.clickable {
                        context.packageManager.getLaunchIntentForPackage(app.packageName)
                            ?.let { context.startActivity(it) }
                    }.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(app.icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(56.dp))
                    Text(app.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun LauncherScreen(
    onOpenWifi: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenMaps: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenPhone: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenAmazon: () -> Unit,
    readNowPlaying: () -> String?,
    onAllowAccess: () -> Unit,
    onOpenApps: () -> Unit,
    mapsActive: () -> Boolean,
    onSplit: () -> Unit
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var weather by remember { mutableStateOf("") }
    var weatherDetail by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<String?>(null) }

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
            showSplit = mapsActive()
            delay(1000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val result = withContext(Dispatchers.IO) {
                    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=17.3850&longitude=78.4867&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,is_day&timezone=Asia%2FKolkata")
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
                    parts.getOrElse(2) { "Hyderabad" }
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
    val date = remember(now) { SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(Date(now)).uppercase(Locale.getDefault()) }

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
                Text("V1.2", color = c.muted, fontSize = 12.sp)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(time, color = c.text, fontSize = 92.sp, fontWeight = FontWeight.Black, lineHeight = 94.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(amPm, color = c.accent, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 12.dp))
                }
                Text(
                    date,
                    color = c.text,
                    fontSize = 24.sp,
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
                            Text(weather, color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Black)
                            Text(weatherDetail, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .background(c.card, RoundedCornerShape(14.dp))
                        .clickable(onClick = { if (playing == null) onAllowAccess() })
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
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DashboardTile("RADIO", "Open radio app", Icons.Default.Radio, Modifier.weight(1f), onOpenRadio)
                DashboardTile("BLUETOOTH", "Bluetooth settings", Icons.Default.Bluetooth, Modifier.weight(1f), onOpenBluetooth)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DashboardTile("WI-FI", "Wi-Fi settings", Icons.Default.Wifi, Modifier.weight(1f), onOpenWifi)
                DashboardTile("CALLS", "Phone app", Icons.Default.Call, Modifier.weight(1f), onOpenPhone)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DashboardTile("MUSIC", "Music app", Icons.Default.MusicNote, Modifier.weight(1f), onOpenMusic)
                DashboardTile("AMAZON", "Amazon Music", Icons.Default.LibraryMusic, Modifier.weight(1f), onOpenAmazon)
                DashboardTile("MAPS", "Navigation", Icons.Default.Map, Modifier.weight(1f), onOpenMaps)
            }
        }
    }
    }
}

@Composable
private fun DashboardTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = LocalColors.current
    Column(
        modifier = modifier.fillMaxHeight()
            .background(c.card, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = c.muted, fontSize = 11.sp)
    }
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
