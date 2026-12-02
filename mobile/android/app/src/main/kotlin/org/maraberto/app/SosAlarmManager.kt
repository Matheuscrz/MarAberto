package org.maraberto.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat

/**
 * Alarme local dos chamados de SOS.
 *
 * Usa o canal de alarme do Android para tocar/vibrar mesmo quando o aparelho
 * está em modo silencioso (se a política de DND do usuário permitir alarmes) e
 * publica uma notificação de alta prioridade com full-screen intent.
 */
object SosAlarmManager {

    private const val CHANNEL_ID = "sos_alerts"
    private const val NOTIFICATION_ID = 9001
    private const val EXTRA_CALL_ID = "sosCallId"

    private val defaultVibrationPattern =
        longArrayOf(0, 900, 400, 900, 400, 1200)

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    private fun alarmUri(context: Context): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sound = alarmUri(context)
            ?: android.provider.Settings.System.DEFAULT_NOTIFICATION_URI

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Alertas de SOS",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Chamados de emergência aguardando atendimento"
            enableVibration(true)
            vibrationPattern = defaultVibrationPattern
            setSound(sound, attributes)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        // Sem acesso à política de notificações o Android ignora o pedido.
        if (manager.isNotificationPolicyAccessGranted) {
            channel.setBypassDnd(true)
        }
        manager.createNotificationChannel(channel)
    }

    private fun startSound(context: Context) {
        stopSound()
        val uri = alarmUri(context) ?: return
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(context, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            player = null
        }
    }

    private fun stopSound() {
        try {
            player?.stop()
        } catch (_: Exception) {
            // Ignora: o player pode já ter sido liberado.
        }
        player?.release()
        player = null
    }

    private fun startVibration(context: Context) {
        stopVibration()
        val service = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        } ?: return
        vibrator = service
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                service.vibrate(VibrationEffect.createWaveform(defaultVibrationPattern, 0))
            } else {
                @Suppress("DEPRECATION")
                service.vibrate(defaultVibrationPattern, 0)
            }
        } catch (_: Exception) {
            vibrator = null
        }
    }

    private fun stopVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
            // Ignora.
        }
        vibrator = null
    }

    fun alert(context: Context, callId: String?, distance: String?) {
        ensureChannel(context)

        val application = context.applicationContext
        startSound(application)
        startVibration(application)

        val intent = Intent(application, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CALL_ID, callId)
        }
        val pendingIntent = PendingIntent.getActivity(
            application,
            42,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val body = if (distance.isNullOrBlank()) {
            "Novo chamado de emergência aguardando atendimento. Toque para abrir o SOS."
        } else {
            "Novo chamado a $distance de você. Toque para abrir o SOS."
        }

        val builder = NotificationCompat.Builder(application, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle("SOS MarAberto")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, true)
            .setVibrate(defaultVibrationPattern)

        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Notificação bloqueada pelo usuário; som/vibração continuam.
        }
    }

    fun stop(context: Context) {
        stopSound()
        stopVibration()
        try {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.cancel(NOTIFICATION_ID)
            manager?.cancel(CHANNEL_ID, 0)
        } catch (_: Exception) {
            // Ignora.
        }
    }
}
