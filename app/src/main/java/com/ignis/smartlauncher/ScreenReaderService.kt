package com.ignis.smartlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

// Reads the FM frequency from the radio screen and switches to split screen.
class ScreenReaderService : AccessibilityService() {
    private val frequency = Regex("(?<![0-9.])(8[7-9]|9[0-9]|10[0-8])[.][0-9]{1,2}(?![0-9])")

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val app = event.packageName?.toString() ?: return
        if (app == packageName || app == "com.android.systemui") return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            packageManager.getLaunchIntentForPackage(app) != null
        ) lastApp = app

        val root = rootInActiveWindow ?: return
        val info = root.packageName?.toString() ?: return
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(info, 0)).toString()
        } catch (_: Exception) {
            return
        }
        val chosen = getSharedPreferences("radio", Context.MODE_PRIVATE).getString("package", null)?.substringBefore('/')
        if (info != chosen && !label.equals("Radio", ignoreCase = true)) return

        // The screen may also list presets, so take the frequency drawn largest.
        var best: String? = null
        var bestHeight = 0
        val seen = StringBuilder()
        fun visit(node: AccessibilityNodeInfo) {
            (node.text ?: node.contentDescription)?.let {
                seen.append(node.viewIdResourceName?.substringAfter('/') ?: "-").append(": ").append(it).append('\n')
            }
            val text = (node.text ?: node.contentDescription)?.toString()
            val match = text?.let { frequency.find(it) }
            if (match != null) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.height() > bestHeight) {
                    bestHeight = bounds.height()
                    best = match.value
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it) }
        }
        visit(root)
        getSharedPreferences("radio", Context.MODE_PRIVATE).edit()
            .putString("report", "App: $info\n" + seen.toString().take(2000).ifBlank { "No readable text on this screen" })
            .apply()
        best?.let { getSharedPreferences("radio", Context.MODE_PRIVATE).edit().putString("station", it).apply() }
    }

    // Opens Maps, turns on split screen, then places the second app beside it.
    fun splitWithMaps(secondApp: String?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        open("com.google.android.apps.maps", 0)
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({
            if (!performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)) {
                android.widget.Toast.makeText(this, "This head unit refused split screen", android.widget.Toast.LENGTH_LONG).show()
            } else if (secondApp != null) {
                handler.postDelayed({ open(secondApp, Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT) }, 1500)
            }
        }, 1500)
    }

    private fun open(app: String, extraFlags: Int) {
        val intent = ('/'.takeIf { it in app }?.let { android.content.ComponentName.unflattenFromString(app) }
            ?.let { Intent(Intent.ACTION_MAIN).setComponent(it) })
            ?: packageManager.getLaunchIntentForPackage(app)
            ?: packageManager.getPackageInfo(app, android.content.pm.PackageManager.GET_ACTIVITIES).activities
                ?.firstOrNull { it.exported && it.permission == null }
                ?.let { Intent().setClassName(app, it.name) }
            ?: return
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or extraFlags))
    }

    companion object {
        var instance: ScreenReaderService? = null
        var lastApp: String? = null

        fun lastStation(context: Context): String? =
            context.getSharedPreferences("radio", Context.MODE_PRIVATE).getString("station", null)
    }
}
