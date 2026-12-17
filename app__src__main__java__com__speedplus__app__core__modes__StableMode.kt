package com.speedplus.app.core.modes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.speedplus.app.MainActivity
import com.speedplus.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Live state of Stable Mode, shown in Modes > Stable. */
data class StableUi(
    val on: Boolean = false,
    val sinceMs: Long = 0L,
    /** "Wi-Fi", "SIM", "Wi-Fi + VPN", "SIM + VPN", "Ethernet", "none" ... */
    val route: String = "none",
    val wifiLockHeld: Boolean = false,
    val simReady: Boolean = false,
    val simReadyWanted: Boolean = false,
    val pings: Int = 0,
    val fails: Int = 0,
    val lastMs: Long? = null,
    val message: String? = null
)

/**
 * Stable Mode: keeps the line awake and honest while you watch.
 *
 * What it really does:
 *  - Holds a Wi-Fi low-latency lock (Android 10+) so Wi-Fi does not doze off
 *    into power-save between bursts — that dozing is a classic buffer cause.
 *  - Sends one tiny keeper request every 25 s so NAT/VPN tunnels stay warm
 *    and dead-line moments show up in the fail count instead of mid-video.
 *  - Optionally keeps the SIM network requested ("SIM ready") so Android's
 *    own Wi-Fi -> SIM failover has a warm radio to land on.
 *
 * What it cannot do (said plainly in the UI too): force Android to switch
 * networks, speed up a slow server, or change the 1.1.1.1 app's route.
 */
class StableService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var keeperJob: Job? = null
    private var generation = 0
    private var wifiLock: WifiManager.WifiLock? = null
    private var simCallback: ConnectivityManager.NetworkCallback? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_SIM_READY -> {
                val want = intent.getBooleanExtra(EXTRA_SIM_READY, false)
                _state.update { it.copy(simReadyWanted = want) }
                if (_state.value.on) applySimReady(want)
                return START_STICKY
            }
        }
        startEverything()
        return START_STICKY
    }

    private fun startEverything() {
        if (_state.value.on) {
            updateNotification()
            return
        }
        createChannel()
        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(on = false, message = "Stable Mode could not start. " +
                    "Android blocked it — try again from the app screen.")
            }
            stopSelf()
            return
        }
        val lockHeld = acquireWifiLock()
        _state.update {
            it.copy(
                on = true,
                sinceMs = System.currentTimeMillis(),
                route = currentRoute(),
                wifiLockHeld = lockHeld,
                pings = 0,
                fails = 0,
                lastMs = null,
                message = null
            )
        }
        if (_state.value.simReadyWanted) applySimReady(true)
        keeperJob?.cancel()
        val gen = ++generation
        keeperJob = scope.launch { keeperLoop(gen) }
        updateNotification()
    }

    private fun stopEverything() {
        generation++
        keeperJob?.cancel()
        keeperJob = null
        applySimReady(false)
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            // Already released; nothing to fix.
        }
        wifiLock = null
        _state.update {
            it.copy(on = false, wifiLockHeld = false, simReady = false, route = "none")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // Same cleanup as Stop, so a system destroy cannot leave the UI
        // claiming ON with the Wi-Fi lock / SIM callback still held.
        stopEverything()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------- wifi lock

    private fun acquireWifiLock(): Boolean {
        return try {
            val wm = applicationContext
                .getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val lock = wm.createWifiLock(mode, "speedplus:stable")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
            lock.isHeld
        } catch (e: Exception) {
            wifiLock = null
            false
        }
    }

    // -------------------------------------------------------------- sim ready

    /**
     * Asks Android to keep a cellular network available. This only warms the
     * SIM radio; Android still decides when traffic actually switches, and
     * keeping it up can sip battery and a little SIM data.
     */
    private fun applySimReady(want: Boolean) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (!want) {
            simCallback?.let {
                try {
                    cm.unregisterNetworkCallback(it)
                } catch (e: Exception) {
                    // Not registered anymore; fine.
                }
            }
            simCallback = null
            _state.update { it.copy(simReady = false) }
            return
        }
        if (simCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _state.update { it.copy(simReady = true) }
            }

            override fun onLost(network: Network) {
                _state.update { it.copy(simReady = false) }
            }

            override fun onUnavailable() {
                // Clear the handle so the next toggle can ask again instead
                // of being stuck on "asking Android..." forever.
                simCallback = null
                _state.update {
                    it.copy(
                        simReady = false,
                        message = "SIM did not come up. No signal, or mobile " +
                            "data is off — check that first."
                    )
                }
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            cm.requestNetwork(request, callback, SIM_REQUEST_TIMEOUT_MS)
            simCallback = callback
        } catch (e: Exception) {
            _state.update {
                it.copy(message = "Could not ask Android for the SIM network.")
            }
        }
    }

    // ---------------------------------------------------------------- keeper

    private suspend fun keeperLoop(gen: Int) {
        while (scope.isActive && _state.value.on && gen == generation) {
            val started = System.nanoTime()
            var ok = false
            try {
                val req = Request.Builder()
                    .url(KEEPER_URL)
                    .header("User-Agent", "SpeedPlus-Stable/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    // Drain the tiny body so the connection can be reused.
                    resp.body?.bytes()
                    ok = resp.isSuccessful
                }
            } catch (e: Exception) {
                ok = false
            }
            val ms = (System.nanoTime() - started) / 1_000_000L
            _state.update {
                it.copy(
                    route = currentRoute(),
                    pings = it.pings + 1,
                    fails = it.fails + if (ok) 0 else 1,
                    lastMs = if (ok) ms else it.lastMs
                )
            }
            updateNotification()
            delay(KEEPER_GAP_MS)
        }
    }

    private fun currentRoute(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return "none"
            val caps = cm.getNetworkCapabilities(network) ?: return "none"
            val base = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "SIM"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "other"
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "$base + VPN" else base
        } catch (e: Exception) {
            "none"
        }
    }

    // ----------------------------------------------------------- notification

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Stable Mode",
            NotificationManager.IMPORTANCE_LOW
        )
        channel.description = "Shows while Stable Mode keeps your line awake."
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val s = _state.value
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, StableService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val detail = buildString {
            append("Route: ").append(s.route)
            s.lastMs?.let { append(" · last keeper ").append(it).append(" ms") }
            if (s.fails > 0) append(" · fails ").append(s.fails)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Stable Mode is on — line kept awake")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification() {
        if (!_state.value.on) return
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildNotification())
        } catch (e: Exception) {
            // Notification permission may be off; the service still runs.
        }
    }

    companion object {
        const val ACTION_START = "com.speedplus.app.STABLE_START"
        const val ACTION_STOP = "com.speedplus.app.STABLE_STOP"
        const val ACTION_SIM_READY = "com.speedplus.app.STABLE_SIM_READY"
        const val EXTRA_SIM_READY = "sim_ready"

        private const val CHANNEL_ID = "stable_mode"
        private const val NOTIF_ID = 4201
        private const val KEEPER_GAP_MS = 25_000L
        private const val SIM_REQUEST_TIMEOUT_MS = 30_000
        private const val KEEPER_URL = "https://www.cloudflare.com/cdn-cgi/trace"

        private val _state = MutableStateFlow(StableUi())
        val state: StateFlow<StableUi> = _state.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, StableService::class.java)
                .setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, StableService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun setSimReady(context: Context, want: Boolean) {
            _state.update { it.copy(simReadyWanted = want) }
            if (!_state.value.on) return
            val intent = Intent(context, StableService::class.java)
                .setAction(ACTION_SIM_READY)
                .putExtra(EXTRA_SIM_READY, want)
            context.startService(intent)
        }
    }
}
