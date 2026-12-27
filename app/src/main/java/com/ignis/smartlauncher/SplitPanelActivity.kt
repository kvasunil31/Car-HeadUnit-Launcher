package com.ignis.smartlauncher

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The music and phone controls shown beside Maps in split screen.
class SplitPanelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(
                    Modifier.fillMaxSize().background(Color(0xFF101820)).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Line {
                        Key("⏮") { media(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                        Key("⏯") { media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                        Key("⏭") { media(KeyEvent.KEYCODE_MEDIA_NEXT) }
                    }
                    Line {
                        Key("RADIO") { openSaved("package", "Radio") }
                        Key("AMAZON") { open("com.amazon.mp3") }
                    }
                    Line {
                        Key("BLUETOOTH") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        Key("CALLS") { openSaved("phone", "Calls") }
                    }
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.Line(content: @Composable RowScope.() -> Unit) =
        Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(8.dp), content = content)

    @Composable
    private fun RowScope.Key(label: String, onClick: () -> Unit) =
        Button(onClick, Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(4.dp)) {
            Text(label, fontSize = 16.sp, maxLines = 1)
        }

    private fun media(code: Int) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun openSaved(key: String, title: String) {
        val id = getSharedPreferences("radio", Context.MODE_PRIVATE).getString(key, null)
        if (id == null) toast("Choose the $title app from the home screen first") else open(id)
    }

    private fun open(id: String) {
        val intent = appIntent(id)
        if (intent != null) startActivity(intent) else toast("App not found")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
