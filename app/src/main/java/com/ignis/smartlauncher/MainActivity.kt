package com.ignis.smartlauncher

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
                LauncherScreen(
                    onOpenWifi = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                    onOpenBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                    onOpenMaps = { openAppOrMarket("com.google.android.apps.maps") },
                    onOpenRadio = { openRadioApp() },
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

    private fun openRadioApp() {
        // Radio integration is head-unit specific; this tries common radio package names.
        val candidates = listOf("com.android.fmradio", "com.ts.radio", "com.syu.radio", "com.tw.radio")
        val intent = candidates.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) startActivity(intent)
        else startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

@Composable
private fun LauncherScreen(
    onOpenWifi: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenMaps: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenPhone: () -> Unit,
    onOpenMusic: () -> Unit
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var weather by remember { mutableStateOf("Loading weather…") }
    var weatherDetail by remember { mutableStateOf("Hyderabad · Live forecast") }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val result = withContext(Dispatchers.IO) {
                    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=17.3850&longitude=78.4867&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&timezone=Asia%2FKolkata")
                    val text = url.readText()
                    val current = JSONObject(text).getJSONObject("current")
                    val temp = current.getDouble("temperature_2m").toInt()
                    val humidity = current.getInt("relative_humidity_2m")
                    val wind = current.getDouble("wind_speed_10m").toInt()
                    val code = current.getInt("weather_code")
                    val label = weatherLabel(code)
                    "$temp°C|$label|Humidity $humidity% · Wind $wind km/h"
                }
                val parts = result.split("|")
                weather = parts.getOrElse(0) { "--°C" }
                weatherDetail = parts.getOrElse(1) { "Weather unavailable" } + " · " +
                    parts.getOrElse(2) { "Hyderabad" }
            } catch (_: Exception) {
                weather = "--°C"
                weatherDetail = "Weather unavailable · Check internet"
            }
            delay(30 * 60 * 1000L)
        }
    }

    val time = remember(now) { SimpleDateFormat("h:mm", Locale.getDefault()).format(Date(now)) }
    val amPm = remember(now) { SimpleDateFormat("a", Locale.getDefault()).format(Date(now)) }
    val date = remember(now) { SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(Date(now)).uppercase(Locale.getDefault()) }

    Row(
        modifier = Modifier.fillMaxSize().background(Color(0xFF101820)).padding(22.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(
            modifier = Modifier.weight(1.12f).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DirectionsCar, null, tint = Color(0xFF8CC8FF), modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(10.dp))
                Text("IGNIS SMART", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.weight(1f))
                Text("V1.0", color = Color(0xFF9BAAB8), fontSize = 12.sp)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(time, color = Color.White, fontSize = 76.sp, fontWeight = FontWeight.Bold, lineHeight = 78.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(amPm, color = Color(0xFF8CC8FF), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
                }
                Text(
                    date,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp,
                    lineHeight = 26.sp
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WbSunny, null, tint = Color(0xFFFFC857), modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(weather, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Text(weatherDetail, color = Color(0xFFB8C4D0), fontSize = 12.sp, maxLines = 2)
                    }
                }
            }
            Text("HYDERABAD WEATHER · AUTO REFRESH 30 MIN", color = Color(0xFF8293A2), fontSize = 10.sp, letterSpacing = 0.8.sp)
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
                DashboardTile("MAPS", "Navigation", Icons.Default.Map, Modifier.weight(1f), onOpenMaps)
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
    Column(
        modifier = modifier.fillMaxHeight()
            .background(Color(0xFF263544), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF8CC8FF), modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = Color(0xFFB8C4D0), fontSize = 11.sp)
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
