package com.example.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.ZenAudioSynthesizer
import com.example.audio.ZenSoundEngine
import com.example.data.AudioCategory
import com.example.data.BellRole
import com.example.data.BuiltInSounds
import com.example.data.JournalStats
import com.example.data.MeditationSessionEntity
import com.example.data.SoundOption
import com.example.data.TimerMode
import com.example.data.ZenDatabase
import com.example.data.ZenPreferences
import com.example.data.ZenPreferencesRepository
import com.example.data.ZenRepository
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

sealed interface SessionPhase {
    data object Idle : SessionPhase

    data class Preparing(
        val remainingSeconds: Int,
        val totalSeconds: Int,
        val startRealtimeMs: Long
    ) : SessionPhase

    data class Running(
        val elapsedSeconds: Int,
        val remainingSeconds: Int?,
        val targetSeconds: Int?,
        val isPaused: Boolean,
        val accumulatedMsBeforeSegment: Long,
        val segmentStartRealtimeMs: Long
    ) : SessionPhase

    data class Completed(
        val actualDurationSeconds: Int,
        val timerMode: TimerMode,
        val ambientTitle: String
    ) : SessionPhase
}

data class ZenUiState(
    val preferences: ZenPreferences = ZenPreferences(),
    val phase: SessionPhase = SessionPhase.Idle,
    val bellOptions: List<SoundOption> = emptyList(),
    val ambientOptions: List<SoundOption> = emptyList(),
    val sessions: List<MeditationSessionEntity> = emptyList(),
    val stats: JournalStats = JournalStats(),
    val previewingSoundId: String? = null,
    val snackbarMessage: String? = null
) {
    val selectedStartBell: SoundOption?
        get() = bellOptions.find { it.id == preferences.startBellSoundId } ?: bellOptions.firstOrNull()

    val selectedEndBell: SoundOption?
        get() = bellOptions.find { it.id == preferences.endBellSoundId }
            ?: bellOptions.find { it.id == BuiltInSounds.ID_YINQING }
            ?: bellOptions.firstOrNull()

    val selectedAmbient: SoundOption?
        get() = ambientOptions.find { it.id == preferences.ambientSoundId } ?: ambientOptions.firstOrNull()

    val isInActiveMeditation: Boolean
        get() = phase is SessionPhase.Preparing || phase is SessionPhase.Running
}

class ZenViewModel(
    private val repository: ZenRepository,
    private val prefsRepo: ZenPreferencesRepository,
    private val soundEngine: ZenSoundEngine
) : ViewModel() {

    private val _livePrefs = MutableStateFlow(ZenPreferences())
    private var prefsLoadedFromDisk = false
    private val _phase = MutableStateFlow<SessionPhase>(SessionPhase.Idle)
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var timerJob: Job? = null
    private var accumulatedElapsedMs: Long = 0L
    private var activeSegmentStartRealtimeMs: Long = 0L
    private var lastIntervalBellIndex: Int = 0
    private var pendingBellImportRole: BellRole = BellRole.START_SIT

    val uiState: StateFlow<ZenUiState> = combine(
        _livePrefs,
        _phase,
        repository.bellOptionsFlow,
        repository.ambientOptionsFlow,
        repository.sessionsFlow,
        repository.statsFlow,
        soundEngine.previewingSoundId,
        _snackbarMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        ZenUiState(
            preferences = values[0] as ZenPreferences,
            phase = values[1] as SessionPhase,
            bellOptions = values[2] as List<SoundOption>,
            ambientOptions = values[3] as List<SoundOption>,
            sessions = values[4] as List<MeditationSessionEntity>,
            stats = values[5] as JournalStats,
            previewingSoundId = values[6] as String?,
            snackbarMessage = values[7] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ZenUiState()
    )

    init {
        viewModelScope.launch {
            repository.initializeBuiltInBells()
        }
        viewModelScope.launch {
            repository.preferencesFlow.collect { diskPrefs ->
                if (!prefsLoadedFromDisk) {
                    prefsLoadedFromDisk = true
                    _livePrefs.value = diskPrefs
                }
                soundEngine.setVolumes(_livePrefs.value.bellVolume, _livePrefs.value.ambientVolume)
            }
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun setPendingBellImportRole(role: BellRole) {
        pendingBellImportRole = role
    }

    fun setTimerMode(mode: TimerMode) {
        _livePrefs.value = _livePrefs.value.copy(timerMode = mode)
        viewModelScope.launch { prefsRepo.updateTimerConfig(timerMode = mode) }
    }

    fun setTargetMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 180)
        _livePrefs.value = _livePrefs.value.copy(targetMinutes = clamped)
        viewModelScope.launch { prefsRepo.updateTimerConfig(targetMinutes = clamped) }
    }

    fun setPrepSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 60)
        _livePrefs.value = _livePrefs.value.copy(prepSeconds = clamped)
        viewModelScope.launch { prefsRepo.updateTimerConfig(prepSeconds = clamped) }
    }

    fun setIntervalMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 120)
        _livePrefs.value = _livePrefs.value.copy(intervalMinutes = clamped)
        viewModelScope.launch { prefsRepo.updateTimerConfig(intervalMinutes = clamped) }
    }

    fun selectBellSoundForRole(role: BellRole, soundId: String) {
        if (role == BellRole.START_SIT) {
            _livePrefs.value = _livePrefs.value.copy(startBellSoundId = soundId)
            viewModelScope.launch { prefsRepo.updateTimerConfig(startBellSoundId = soundId) }
        } else {
            _livePrefs.value = _livePrefs.value.copy(endBellSoundId = soundId)
            viewModelScope.launch { prefsRepo.updateTimerConfig(endBellSoundId = soundId) }
        }
        viewModelScope.launch {
            val option = uiState.value.bellOptions.find { it.id == soundId }
            if (option != null && option.id != BuiltInSounds.ID_MUTE) {
                soundEngine.playBellStrike(option.filePath)
            }
        }
    }

    fun selectAmbientSound(soundId: String) {
        _livePrefs.value = _livePrefs.value.copy(ambientSoundId = soundId)
        viewModelScope.launch { prefsRepo.updateTimerConfig(ambientSoundId = soundId) }
    }

    fun setLoopAmbient(loop: Boolean) {
        _livePrefs.value = _livePrefs.value.copy(loopAmbient = loop)
        viewModelScope.launch { prefsRepo.updateTimerConfig(loopAmbient = loop) }
    }

    fun setThemeMode(mode: ThemeMode) {
        _livePrefs.value = _livePrefs.value.copy(themeMode = mode)
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setShowBuddhistCalendar(enabled: Boolean) {
        _livePrefs.value = _livePrefs.value.copy(showBuddhistCalendar = enabled)
        viewModelScope.launch { prefsRepo.setShowBuddhistCalendar(enabled) }
    }

    fun setShowBreathingGuide(enabled: Boolean) {
        _livePrefs.value = _livePrefs.value.copy(showBreathingGuide = enabled)
        viewModelScope.launch { prefsRepo.setShowBreathingGuide(enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        _livePrefs.value = _livePrefs.value.copy(keepScreenOn = enabled)
        viewModelScope.launch { prefsRepo.setKeepScreenOn(enabled) }
    }

    fun setBellVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _livePrefs.value = _livePrefs.value.copy(bellVolume = clamped)
        soundEngine.setVolumes(clamped, _livePrefs.value.ambientVolume)
        viewModelScope.launch { prefsRepo.setBellVolume(clamped) }
    }

    fun setAmbientVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _livePrefs.value = _livePrefs.value.copy(ambientVolume = clamped)
        soundEngine.setVolumes(_livePrefs.value.bellVolume, clamped)
        viewModelScope.launch { prefsRepo.setAmbientVolume(clamped) }
    }

    fun startMeditation() {
        soundEngine.stopPreview()
        timerJob?.cancel()

        val state = uiState.value
        val prefs = state.preferences
        val prepSec = prefs.prepSeconds

        accumulatedElapsedMs = 0L
        lastIntervalBellIndex = 0

        timerJob = viewModelScope.launch {
            if (prepSec > 0) {
                val prepStartMs = SystemClock.elapsedRealtime()
                val prepTotalMs = prepSec * 1000L
                while (true) {
                    val elapsedPrepMs = SystemClock.elapsedRealtime() - prepStartMs
                    val remMs = (prepTotalMs - elapsedPrepMs).coerceAtLeast(0L)
                    val remSec = ((remMs + 999L) / 1000L).toInt()
                    _phase.value = SessionPhase.Preparing(
                        remainingSeconds = remSec,
                        totalSeconds = prepSec,
                        startRealtimeMs = prepStartMs
                    )
                    if (remMs <= 0L) break
                    delay(80L)
                }
            }
            beginMainMeditationSegment()
        }
    }

    private suspend fun beginMainMeditationSegment() {
        val state = uiState.value
        val prefs = state.preferences
        // 開座止靜：默认敲响木鱼三声 (笃 · 笃 · 笃)
        val startBellPath = state.selectedStartBell?.filePath
        val ambientPath = state.selectedAmbient?.filePath

        if (prefs.startBellSoundId != BuiltInSounds.ID_MUTE) {
            soundEngine.playBellStrike(startBellPath, prefs.bellVolume)
        }
        if (prefs.ambientSoundId != BuiltInSounds.ID_MUTE && ambientPath != null) {
            soundEngine.startAmbient(ambientPath, loop = prefs.loopAmbient, volume = prefs.ambientVolume)
        }

        activeSegmentStartRealtimeMs = SystemClock.elapsedRealtime()
        runActiveTimerLoop()
    }

    private suspend fun runActiveTimerLoop() {
        val prefs = uiState.value.preferences
        val targetSec = if (prefs.timerMode == TimerMode.COUNTDOWN) prefs.targetMinutes * 60 else null
        val intervalSec = if (prefs.intervalMinutes > 0) prefs.intervalMinutes * 60 else 0

        while (true) {
            val totalElapsedMs = accumulatedElapsedMs +
                (SystemClock.elapsedRealtime() - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            val elapsedSec = (totalElapsedMs / 1000L).toInt()
            val remainingSec = targetSec?.let { (it - elapsedSec).coerceAtLeast(0) }

            _phase.value = SessionPhase.Running(
                elapsedSeconds = elapsedSec,
                remainingSeconds = remainingSec,
                targetSeconds = targetSec,
                isPaused = false,
                accumulatedMsBeforeSegment = accumulatedElapsedMs,
                segmentStartRealtimeMs = activeSegmentStartRealtimeMs
            )

            if (intervalSec > 0 && elapsedSec >= intervalSec) {
                val currentIntervalIdx = elapsedSec / intervalSec
                if (currentIntervalIdx > lastIntervalBellIndex) {
                    lastIntervalBellIndex = currentIntervalIdx
                    val farEnoughFromEnd = remainingSec == null || remainingSec >= 8
                    if (farEnoughFromEnd && uiState.value.preferences.endBellSoundId != BuiltInSounds.ID_MUTE) {
                        val intervalPath = repository.getIntervalChimePath()
                            ?: uiState.value.selectedEndBell?.filePath
                        soundEngine.playBellStrike(
                            intervalPath,
                            (uiState.value.preferences.bellVolume * 0.75f).coerceIn(0f, 1f)
                        )
                    }
                }
            }

            if (targetSec != null && totalElapsedMs >= targetSec * 1000L) {
                completeMeditation(actualSeconds = targetSec)
                break
            }
            delay(100L)
        }
    }

    fun togglePauseResume() {
        val currentPhase = _phase.value as? SessionPhase.Running ?: return
        if (!currentPhase.isPaused) {
            timerJob?.cancel()
            accumulatedElapsedMs += (SystemClock.elapsedRealtime() - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            soundEngine.pauseAmbient()
            _phase.value = currentPhase.copy(
                isPaused = true,
                accumulatedMsBeforeSegment = accumulatedElapsedMs
            )
        } else {
            activeSegmentStartRealtimeMs = SystemClock.elapsedRealtime()
            soundEngine.resumeAmbient()
            timerJob = viewModelScope.launch { runActiveTimerLoop() }
        }
    }

    fun finishEarly() {
        val currentPhase = _phase.value
        timerJob?.cancel()
        when (currentPhase) {
            is SessionPhase.Preparing -> {
                soundEngine.stopAmbientImmediate()
                _phase.value = SessionPhase.Idle
            }
            is SessionPhase.Running -> {
                val totalMs = if (currentPhase.isPaused) {
                    accumulatedElapsedMs
                } else {
                    accumulatedElapsedMs + (SystemClock.elapsedRealtime() - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
                }
                val actualSeconds = (totalMs / 1000L).toInt()
                if (actualSeconds >= 5) {
                    completeMeditation(actualSeconds)
                } else {
                    soundEngine.stopAmbientImmediate()
                    _phase.value = SessionPhase.Idle
                }
            }
            else -> {
                soundEngine.stopAmbientImmediate()
                _phase.value = SessionPhase.Idle
            }
        }
    }

    fun discardActiveSession() {
        timerJob?.cancel()
        soundEngine.stopAmbientImmediate()
        _phase.value = SessionPhase.Idle
    }

    private fun completeMeditation(actualSeconds: Int) {
        timerJob?.cancel()
        val state = uiState.value
        // 下座開靜：默认敲响清越引磬声 (叮——)
        if (state.preferences.endBellSoundId != BuiltInSounds.ID_MUTE) {
            soundEngine.playBellStrike(state.selectedEndBell?.filePath, state.preferences.bellVolume)
        }
        soundEngine.fadeOutAndStopAmbient(2400L)

        val ambientTitle = state.selectedAmbient?.title ?: "无声"
        _phase.value = SessionPhase.Completed(
            actualDurationSeconds = actualSeconds.coerceAtLeast(1),
            timerMode = state.preferences.timerMode,
            ambientTitle = ambientTitle
        )
    }

    fun saveCompletedSessionAndReset(note: String) {
        val completed = _phase.value as? SessionPhase.Completed ?: return
        viewModelScope.launch {
            repository.recordSession(
                durationSeconds = completed.actualDurationSeconds,
                timerMode = completed.timerMode,
                ambientName = completed.ambientTitle,
                note = note
            )
            _phase.value = SessionPhase.Idle
            _snackbarMessage.value = "已存入修习日历"
        }
    }

    fun dismissCompletedWithoutSaving() {
        _phase.value = SessionPhase.Idle
    }

    fun addCalendarReflection(year: Int, monthZero: Int, day: Int, note: String) {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val nowCal = Calendar.getInstance()
            val targetCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, monthZero)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, nowCal.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, nowCal.get(Calendar.MINUTE))
                set(Calendar.SECOND, nowCal.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, 0)
            }
            repository.recordCalendarNote(targetCal.timeInMillis, trimmed)
            _snackbarMessage.value = "随笔已存入日历"
        }
    }

    fun updateSessionNote(sessionId: Long, newNote: String) {
        viewModelScope.launch {
            repository.updateSessionNote(sessionId, newNote)
            _snackbarMessage.value = "随笔已更新"
        }
    }

    fun importUserAudio(uri: Uri, category: AudioCategory, successMsg: String, errorMsg: String) {
        viewModelScope.launch {
            val result = repository.importAudioFromUri(uri, category)
            result.fold(
                onSuccess = { entity ->
                    if (category == AudioCategory.AMBIENT_GUIDED) {
                        _livePrefs.value = _livePrefs.value.copy(ambientSoundId = entity.id)
                        prefsRepo.updateTimerConfig(ambientSoundId = entity.id)
                    } else {
                        if (pendingBellImportRole == BellRole.START_SIT) {
                            _livePrefs.value = _livePrefs.value.copy(startBellSoundId = entity.id)
                            prefsRepo.updateTimerConfig(startBellSoundId = entity.id)
                        } else {
                            _livePrefs.value = _livePrefs.value.copy(endBellSoundId = entity.id)
                            prefsRepo.updateTimerConfig(endBellSoundId = entity.id)
                        }
                    }
                    _snackbarMessage.value = "$successMsg：${entity.title}"
                },
                onFailure = {
                    _snackbarMessage.value = errorMsg
                }
            )
        }
    }

    fun togglePreviewSound(option: SoundOption) {
        if (option.id == BuiltInSounds.ID_MUTE || option.filePath == null) {
            soundEngine.stopPreview()
            return
        }
        soundEngine.togglePreview(option.id, option.filePath)
    }

    fun stopPreviewSound() {
        soundEngine.stopPreview()
    }

    fun renameImportedAudio(id: String, newTitle: String) {
        viewModelScope.launch { repository.renameAudioTrack(id, newTitle) }
    }

    fun deleteImportedAudio(id: String) {
        if (uiState.value.previewingSoundId == id) {
            soundEngine.stopPreview()
        }
        if (_livePrefs.value.ambientSoundId == id) {
            _livePrefs.value = _livePrefs.value.copy(ambientSoundId = BuiltInSounds.ID_MUTE)
        }
        if (_livePrefs.value.startBellSoundId == id) {
            _livePrefs.value = _livePrefs.value.copy(startBellSoundId = BuiltInSounds.ID_WOODEN_FISH_3)
        }
        if (_livePrefs.value.endBellSoundId == id) {
            _livePrefs.value = _livePrefs.value.copy(endBellSoundId = BuiltInSounds.ID_YINQING)
        }
        viewModelScope.launch { repository.deleteAudioTrack(id) }
    }

    fun deleteHistorySession(id: Long) {
        viewModelScope.launch { repository.deleteSession(id) }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        soundEngine.releaseAll()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val db = ZenDatabase.getInstance(appContext)
                    val prefsRepo = ZenPreferencesRepository(appContext)
                    val synthesizer = ZenAudioSynthesizer(appContext)
                    val repository = ZenRepository(
                        context = appContext,
                        dao = db.zenDao(),
                        prefsRepo = prefsRepo,
                        synthesizer = synthesizer
                    )
                    val soundEngine = ZenSoundEngine()
                    return ZenViewModel(repository, prefsRepo, soundEngine) as T
                }
            }
    }
}
