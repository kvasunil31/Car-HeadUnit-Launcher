package com.ignis.smartlauncher

import android.service.notification.NotificationListenerService

class NowPlayingListener : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    companion object {
        var instance: NowPlayingListener? = null
    }
}
