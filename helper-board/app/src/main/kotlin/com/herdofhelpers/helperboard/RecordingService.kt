package com.herdofhelpers.helperboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps the mic allowed while you talk with the keyboard out of sight (raven575 12-11: the keyboard dropped and the
 * take stopped). Android only lets an app keep its mic when it shows a "recording" notification, so this is that
 * notification, with a Stop button. It runs only while a take is recording and goes away when it stops.
 */
class RecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            HelperBoardIme.instance?.stopFromOutside()
            stopSelf(); return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shows while Helper Board is recording your voice"; setSound(null, null) })
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("🎙 Helper Board is recording")
            .setContentText("Your take is being saved. Tap Stop when you're done.")
            .setOngoing(true).setShowWhen(true).setUsesChronometer(true)
            .addAction(Notification.Action.Builder(null, "⏹ Stop", stop).build())
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID, n)
        }.onFailure { android.util.Log.w("HelperBoard", "recording notice failed", it); stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 4207
        private const val ACTION_STOP = "stop"

        fun start(c: Context) = runCatching {
            val i = Intent(c, RecordingService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        fun stop(c: Context) = runCatching { c.stopService(Intent(c, RecordingService::class.java)) }
    }
}
