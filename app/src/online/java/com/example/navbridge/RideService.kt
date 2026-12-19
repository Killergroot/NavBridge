package com.example.navbridge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

class RideService : Service(), LocationListener {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finishRide() }
    private var lastNavigation = 0L
    private var nextPing = 0L
    private var subscribed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        InfoRuntime.init(this)
        if (intent?.action == STOP || !InfoRuntime.settings.online || !hasLocation(this)) {
            finishRide()
            return START_NOT_STICKY
        }
        if (RideState.current != null) return START_NOT_STICKY
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("ride", "Ride mode", NotificationManager.IMPORTANCE_LOW))
            val stop = PendingIntent.getService(this, 0, Intent(this, RideService::class.java).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val note = Notification.Builder(this, "ride").setSmallIcon(R.drawable.ic_cue)
                .setContentTitle("NavBridge Ride mode").setContentText("Location active · tap Stop to end ride")
                .setOngoing(true).setContentIntent(open).addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
            if (Build.VERSION.SDK_INT >= 29) startForeground(70, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(70, note)
            val lm = getSystemService(LocationManager::class.java)
            val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val provider = if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER
                else LocationManager.NETWORK_PROVIDER
            if (!lm.isProviderEnabled(provider)) {
                finishRide()
                return START_NOT_STICKY
            }
            val now = SystemClock.elapsedRealtime()
            RideState.current = Ride(now)
            RideState.stop = ::finishRide
            RideState.navigationUpdate = ::navigation
            InfoRuntime.reset()
            navigation()
            nextPing = now + PING_INTERVAL
            lm.requestLocationUpdates(provider, 5000, 0f, this, Looper.getMainLooper())
            subscribed = true
        } catch (_: SecurityException) {
            finishRide()
        } catch (_: IllegalArgumentException) {
            finishRide()
        }
        return START_NOT_STICKY
    }

    private fun navigation() {
        lastNavigation = SystemClock.elapsedRealtime()
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 120_000)
    }

    override fun onLocationChanged(location: Location) {
        if (!InfoRuntime.settings.online || SystemClock.elapsedRealtime() - lastNavigation >= 120_000) {
            finishRide()
            return
        }
        val ride = RideState.current ?: return
        val stamp = location.elapsedRealtimeNanos / 1_000_000
        val previous = ride.fix
        if (SystemClock.elapsedRealtime() - stamp !in 0..15_000 || previous != null && stamp <= previous.elapsed) return
        val fix = RideFix(GeoPoint(location.latitude, location.longitude), stamp,
            if (location.hasSpeed()) location.speed.toDouble() * 3.6 else null,
            if (location.hasBearing()) location.bearing.toDouble() else null)
        RideState.current = ride.copy(fix = fix, metres = ride.metres + riddenSegment(previous, fix))
        InfoRuntime.refresh()
        if (InfoRuntime.settings.pings && fix.speedKmh != null && fix.speedKmh in 0.0..<3.0 && stamp >= nextPing) {
            if (CueNotifier.postInfo(this)) nextPing = stamp + PING_INTERVAL
        }
    }

    override fun onProviderDisabled(provider: String) { finishRide() }
    override fun onProviderEnabled(provider: String) = Unit
    @Deprecated("Legacy LocationListener callback")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun clearRide() {
        handler.removeCallbacks(timeout)
        if (subscribed) {
            try { getSystemService(LocationManager::class.java).removeUpdates(this) } catch (_: SecurityException) { }
            subscribed = false
        }
        if (RideState.current != null) {
            RideState.current = null
            RideState.stop = null
            RideState.navigationUpdate = null
            InfoRuntime.endRide()
        }
    }
    private fun finishRide() {
        clearRide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        clearRide()
        super.onDestroy()
    }
    companion object {
        private const val STOP = "com.example.navbridge.STOP_RIDE"
        private const val PING_INTERVAL = 600_000L
        internal fun hasLocation(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
