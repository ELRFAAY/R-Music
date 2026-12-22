package code.name.monkey.retromusic.service

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * Writes what happens to the phone's audio into [ServiceLog]: recording starting / stopping (camera),
 * other sounds playing, output devices, audio focus, and the player's own dropouts and errors.
 * Only listens: it never records sound and needs no permission.
 */
object AudioMonitor {
    private const val UNDERRUN_EVERY_MS = 5_000L

    private var app: Context? = null
    private var lastRecording = 0
    private var lastPlayback = ""
    private var underruns = 0
    private var lastUnderrunLine = 0L

    @Volatile private var lastPlaybackLogAt = 0L

    fun start(context: Context) {
        if (app != null) return
        val c = context.applicationContext
        app = c
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // Own thread: these callbacks fire for every sound of every app, they must not use the UI thread.
            val main = Handler(android.os.HandlerThread("r-audio-monitor").apply { start() }.looper)

            am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = devices("added", added)
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = devices("removed", removed)
            }, main)

            am.registerAudioRecordingCallback(object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    if (configs.size == lastRecording) return
                    lastRecording = configs.size
                    log("recording ${if (configs.isEmpty()) "STOPPED" else "ACTIVE (${configs.size}, source ${configs.joinToString { it.clientAudioSource.toString() }})"} | mode ${am.mode} | music ${if (am.isMusicActive) "playing" else "silent"}")
                }
            }, main)

            if (Build.VERSION.SDK_INT >= 26) {
                am.registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() {
                    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                        // usage numbers: 1 media, 2 call, 4 alarm, 5 notification, 13 system sound
                        val now = configs.map { it.audioAttributes.usage }.sorted().joinToString()
                        if (now == lastPlayback) return
                        lastPlayback = now
                        // at most one line per 20 s: system sounds flap [] / [1] every few seconds
                        val t = android.os.SystemClock.elapsedRealtime()
                        if (t - lastPlaybackLogAt < 20_000) return
                        lastPlaybackLogAt = t
                        log("sounds on the phone: [$now] | mode ${am.mode}")
                    }
                }, main)
            }
        } catch (e: Exception) {
            log("monitor failed: ${e.javaClass.simpleName}")
        }
    }

    private fun devices(what: String, list: Array<out AudioDeviceInfo>) {
        val outputs = list.filter { it.isSink }
        if (outputs.isNotEmpty()) log("output $what: ${outputs.joinToString { "type ${it.type} ${it.productName}" }}")
    }

    fun log(message: String) {
        app?.let { ServiceLog.add(it, "AUDIO $message") }
    }

    /** Dropouts (heard as crackling) and audio errors of an ExoPlayer. */
    @OptIn(UnstableApi::class)
    fun watch(player: ExoPlayer) {
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioUnderrun(
                eventTime: AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedSinceLastFeedMs: Long,
            ) {
                underruns++
                val now = SystemClock.uptimeMillis()
                if (now - lastUnderrunLine < UNDERRUN_EVERY_MS) return
                lastUnderrunLine = now
                log("DROPOUT x$underruns | buffer $bufferSizeMs ms, not fed for $elapsedSinceLastFeedMs ms")
                underruns = 0
            }

            override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) =
                log("OUTPUT ERROR ${audioSinkError.javaClass.simpleName}: ${audioSinkError.message}")

            override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
                log("DECODER ERROR ${audioCodecError.javaClass.simpleName}: ${audioCodecError.message}")
        })
    }
}
