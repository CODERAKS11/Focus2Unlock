package com.example.sensor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class FeedbackManager(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var savedInterruptionFilter: Int? = null

    fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun hasDndAccess(): Boolean =
        runCatching { notificationManager.isNotificationPolicyAccessGranted }.getOrDefault(false)

    fun createDndSettingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun enterFocusDnd() {
        if (!hasDndAccess()) return
        runCatching {
            if (savedInterruptionFilter == null) {
                savedInterruptionFilter = notificationManager.currentInterruptionFilter
            }
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        }
    }

    fun exitFocusDnd() {
        if (!hasDndAccess()) {
            savedInterruptionFilter = null
            return
        }
        runCatching {
            savedInterruptionFilter?.let { prev ->
                notificationManager.setInterruptionFilter(prev)
            }
        }
        savedInterruptionFilter = null
    }

    fun vibrateStart() {
        vibratePattern(longArrayOf(0, 45, 70, 80), intArrayOf(0, 140, 0, 210))
    }

    fun vibrateComplete() {
        vibratePattern(longArrayOf(0, 90, 90, 90, 100, 160), intArrayOf(0, 170, 0, 190, 0, 255))
    }

    fun vibrateWarning() {
        vibratePattern(longArrayOf(0, 60), intArrayOf(0, 160))
    }

    @Suppress("DEPRECATION")
    private fun vibratePattern(timings: LongArray, amplitudes: IntArray) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() != true) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                vibrator.vibrate(timings, -1)
            }
        }
    }

    suspend fun playChime(isCompletion: Boolean) = withContext(Dispatchers.Default) {
        // Respect silent/vibrate ringer mode so the app stays polite.
        val ringer = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringer != AudioManager.RINGER_MODE_NORMAL) return@withContext

        runCatching {
            val sampleRate = 24_000
            val durationSec = if (isCompletion) 1.55 else 0.72
            val totalSamples = (sampleRate * durationSec).toInt()
            val samples = ShortArray(totalSamples)

            val baseFreq = if (isCompletion) 528.0 else 396.0
            val overtoneFreq = baseFreq * 2.003

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val attack = (t / 0.018).coerceIn(0.0, 1.0)
                val decayRate = if (isCompletion) 2.4 else 4.2
                val envelope = attack * exp(-decayRate * t)
                val wave = 0.72 * sin(2.0 * PI * baseFreq * t) +
                    0.28 * sin(2.0 * PI * overtoneFreq * t)
                val secondNote = if (isCompletion && t > 0.24) {
                    val t2 = t - 0.24
                    val env2 = (t2 / 0.02).coerceIn(0.0, 1.0) * exp(-2.1 * t2)
                    0.48 * env2 * sin(2.0 * PI * 660.0 * t2)
                } else 0.0
                val sample = ((wave * envelope * 0.48) + secondNote * 0.45).coerceIn(-1.0, 1.0)
                samples[i] = (sample * Short.MAX_VALUE).toInt().toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()

            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep((durationSec * 1000).toLong() + 80L)
            track.stop()
            track.release()
        }
    }

    fun showCompletionNotification(durationMinutes: Int, tagLabel: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setContentTitle(context.getString(R.string.notification_complete_title))
            .setContentText(context.getString(R.string.notification_complete_body, durationMinutes, tagLabel))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_COMPLETE, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "facedown_focus_alerts"
        private const val NOTIFICATION_ID_COMPLETE = 1001
    }
}
