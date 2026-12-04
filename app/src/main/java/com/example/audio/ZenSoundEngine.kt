package com.example.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Dual-channel audio engine supporting simultaneous ambient/guided meditation tracks
 * and transient bell/chime strikes, plus single-tap previewing in the Audio Studio.
 */
class ZenSoundEngine {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var ambientPlayer: MediaPlayer? = null
    private var fadeOutJob: Job? = null
    private val activeBellPlayers = mutableListOf<MediaPlayer>()

    private var previewPlayer: MediaPlayer? = null
    private val _previewingSoundId = MutableStateFlow<String?>(null)
    val previewingSoundId: StateFlow<String?> = _previewingSoundId.asStateFlow()

    private var currentAmbientVolume: Float = 0.65f
    private var currentBellVolume: Float = 0.85f

    private val mediaAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    fun setVolumes(bellVolume: Float, ambientVolume: Float) {
        currentBellVolume = bellVolume.coerceIn(0f, 1f)
        currentAmbientVolume = ambientVolume.coerceIn(0f, 1f)
        runCatching {
            ambientPlayer?.setVolume(currentAmbientVolume, currentAmbientVolume)
        }
    }

    fun playBellStrike(filePath: String?, volumeOverride: Float? = null) {
        if (filePath.isNullOrBlank()) return
        val file = File(filePath)
        if (!file.exists()) return

        val vol = (volumeOverride ?: currentBellVolume).coerceIn(0f, 1f)
        if (vol <= 0.01f) return

        runCatching {
            // Limit overlapping bell instances cleanly
            if (activeBellPlayers.size >= 3) {
                val oldest = activeBellPlayers.removeAt(0)
                oldest.safeRelease()
            }

            val mp = MediaPlayer().apply {
                setAudioAttributes(mediaAttributes)
                setDataSource(file.absolutePath)
                isLooping = false
                setVolume(vol, vol)
                setOnCompletionListener { player ->
                    activeBellPlayers.remove(player)
                    player.safeRelease()
                }
                setOnErrorListener { player, _, _ ->
                    activeBellPlayers.remove(player)
                    player.safeRelease()
                    true
                }
                prepare()
                start()
            }
            activeBellPlayers.add(mp)
        }
    }

    fun startAmbient(filePath: String?, loop: Boolean, volume: Float = currentAmbientVolume) {
        stopAmbientImmediate()
        if (filePath.isNullOrBlank()) return
        val file = File(filePath)
        if (!file.exists()) return

        currentAmbientVolume = volume.coerceIn(0f, 1f)
        runCatching {
            ambientPlayer = MediaPlayer().apply {
                setAudioAttributes(mediaAttributes)
                setDataSource(file.absolutePath)
                isLooping = loop
                // Gentle fade-in start
                setVolume(0.05f, 0.05f)
                setOnErrorListener { player, _, _ ->
                    player.safeRelease()
                    if (ambientPlayer === player) ambientPlayer = null
                    true
                }
                prepare()
                start()
            }
            engineScope.launch {
                val steps = 10
                for (step in 1..steps) {
                    delay(80L)
                    val target = currentAmbientVolume * (step.toFloat() / steps)
                    runCatching { ambientPlayer?.setVolume(target, target) }
                }
            }
        }
    }

    fun pauseAmbient() {
        fadeOutJob?.cancel()
        runCatching {
            if (ambientPlayer?.isPlaying == true) {
                ambientPlayer?.pause()
            }
        }
    }

    fun resumeAmbient() {
        fadeOutJob?.cancel()
        runCatching {
            ambientPlayer?.let { player ->
                player.setVolume(currentAmbientVolume, currentAmbientVolume)
                if (!player.isPlaying) {
                    player.start()
                }
            }
        }
    }

    fun fadeOutAndStopAmbient(durationMs: Long = 2200L) {
        fadeOutJob?.cancel()
        val playerToFade = ambientPlayer ?: return
        ambientPlayer = null

        fadeOutJob = engineScope.launch {
            val startVol = currentAmbientVolume
            val steps = 16
            val stepDelay = (durationMs / steps).coerceAtLeast(30L)
            for (i in (steps - 1) downTo 0) {
                val v = startVol * (i.toFloat() / steps)
                runCatching {
                    if (playerToFade.isPlaying) {
                        playerToFade.setVolume(v, v)
                    }
                }
                delay(stepDelay)
            }
            playerToFade.safeRelease()
        }
    }

    fun stopAmbientImmediate() {
        fadeOutJob?.cancel()
        ambientPlayer?.safeRelease()
        ambientPlayer = null
    }

    fun togglePreview(soundId: String, filePath: String?) {
        if (_previewingSoundId.value == soundId) {
            stopPreview()
            return
        }
        stopPreview()
        if (filePath.isNullOrBlank()) return
        val file = File(filePath)
        if (!file.exists()) return

        runCatching {
            previewPlayer = MediaPlayer().apply {
                setAudioAttributes(mediaAttributes)
                setDataSource(file.absolutePath)
                isLooping = false
                setVolume(0.85f, 0.85f)
                setOnCompletionListener {
                    if (_previewingSoundId.value == soundId) {
                        _previewingSoundId.value = null
                    }
                    it.safeRelease()
                    if (previewPlayer === it) previewPlayer = null
                }
                setOnErrorListener { player, _, _ ->
                    _previewingSoundId.value = null
                    player.safeRelease()
                    if (previewPlayer === player) previewPlayer = null
                    true
                }
                prepare()
                start()
            }
            _previewingSoundId.value = soundId
        }
    }

    fun stopPreview() {
        _previewingSoundId.value = null
        previewPlayer?.safeRelease()
        previewPlayer = null
    }

    fun releaseAll() {
        stopPreview()
        stopAmbientImmediate()
        activeBellPlayers.forEach { it.safeRelease() }
        activeBellPlayers.clear()
    }

    private fun MediaPlayer.safeRelease() {
        runCatching {
            if (isPlaying) stop()
        }
        runCatching { release() }
    }
}
