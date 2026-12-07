package org.maraberto.app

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
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Foreground Service nativo para manter o lease (PT15M) e a posição do
 * guarda-vidas ativos mesmo com a tela apagada ou o app em segundo plano.
 *
 * O token de acesso e a URL base ficam apenas em memória neste processo e são
 * limpos imediatamente ao encerrar o serviço. Nenhuma coordenada ou token é
 * gravado em disco ou em logs (ADR-012).
 */
class ShiftLeaseService : Service() {

    private var scheduler: ScheduledExecutorService? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel(applicationContext)
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startScheduler()
        return START_STICKY
    }

    override fun onDestroy() {
        scheduler?.shutdownNow()
        scheduler = null
        clearCredentials()
        super.onDestroy()
    }

    private fun startScheduler() {
        if (scheduler != null && !scheduler!!.isShutdown) return
        val exec = Executors.newSingleThreadScheduledExecutor()
        scheduler = exec
        exec.scheduleWithFixedDelay(
            { sendShiftSignal() },
            SIGNAL_INTERVAL_SECONDS,
            SIGNAL_INTERVAL_SECONDS,
            TimeUnit.SECONDS,
        )
    }

    private fun sendShiftSignal() {
        val baseUrl = currentBaseUrl ?: return
        val token = currentAccessToken ?: return

        val location = readBestLastKnownLocation()
        val endpoint = if (location != null) {
            "$baseUrl/api/v1/operations/shifts/current/position"
        } else {
            "$baseUrl/api/v1/operations/shifts/current/heartbeat"
        }

        var conn: HttpURLConnection? = null
        try {
            val url = URI.create(endpoint).toURL()
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = location != null
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
                if (location != null) {
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (location != null) {
                val payload = buildString {
                    append("{\"latitude\":")
                    append(location.latitude)
                    append(",\"longitude\":")
                    append(location.longitude)
                    if (location.hasAccuracy() && location.accuracy > 0f) {
                        append(",\"accuracyMeters\":")
                        append(location.accuracy)
                    }
                    append('}')
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload)
                }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND ||
                code == HttpURLConnection.HTTP_UNAUTHORIZED
            ) {
                // Plantão encerrado no servidor ou sessão expirada: encerra o serviço.
                stopSelf()
            }
        } catch (_: Exception) {
            // Falha momentânea de rede: tenta novamente no próximo ciclo.
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBestLastKnownLocation(): Location? {
        val hasFine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        val nowMs = System.currentTimeMillis()
        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                manager.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            } ?: continue
            if (nowMs - loc.time > MAX_LOCATION_AGE_MS) continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent ?: Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Plantão MarAberto ativo")
            .setContentText("Mantendo posição e escuta de chamados SOS em segundo plano.")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "maraberto_shift_lease"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_STOP = "org.maraberto.app.STOP_SHIFT_LEASE"
        private const val SIGNAL_INTERVAL_SECONDS = 60L
        private const val MAX_LOCATION_AGE_MS = 3 * 60 * 1000L

        @Volatile
        private var currentBaseUrl: String? = null

        @Volatile
        private var currentAccessToken: String? = null

        fun start(context: Context, baseUrl: String, accessToken: String) {
            currentBaseUrl = baseUrl.trimEnd('/')
            currentAccessToken = accessToken
            val intent = Intent(context, ShiftLeaseService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun updateToken(accessToken: String?) {
            currentAccessToken = accessToken?.takeIf { it.isNotBlank() }
        }

        fun stop(context: Context) {
            clearCredentials()
            val intent = Intent(context, ShiftLeaseService::class.java).apply {
                action = ACTION_STOP
            }
            context.stopService(intent)
        }

        private fun clearCredentials() {
            currentBaseUrl = null
            currentAccessToken = null
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Plantão ativo",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Mantém o plantão do guarda-vidas elegível para SOS com a tela apagada."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
