package com.makingiants.android.banjotuner

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.firebase.analytics.FirebaseAnalytics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

private const val KEY_INSTRUMENT_INDEX = "instrument_index"
private const val KEY_TUNING_INDEX = "tuning_index"
private const val KEY_MIC_CHECK = "mic_check"
private const val KEY_MIC_ACCESS = "mic_access"
private const val MIC_OFF_NOTICE_MS = 6000L
private const val SESSION_STEP_MS = 100L

/** Nobody reads and answers the system's question in this time: it was not shown. */
private const val UNSEEN_MS = 500.0

/** The ad comes back this long after the screen went idle, so it is never under a finger that just tapped. */
private const val AD_AFTER_TAP_MS = 1500L

class EarActivity : ComponentActivity() {
    companion object {
        const val EXTRA_STRING_INDEX = "string_index"
        private const val MAX_STRING_INDEX = 4 // 5-string banjo has 5 strings (0..4)

        fun parseStringIndex(intent: Intent?): Int {
            val index = intent?.getIntExtra(EXTRA_STRING_INDEX, -1) ?: -1
            return validateStringIndex(index)
        }

        fun validateStringIndex(index: Int): Int = if (index in 0..MAX_STRING_INDEX) index else -1
    }

    @VisibleForTesting
    internal val toneGenerator by lazy { ToneGenerator(CrashlyticsReporter) }

    @VisibleForTesting
    internal val tuner: TunerController by lazy {
        TunerController(
            toneGenerator,
            lifecycleScope,
            headphones::isConnected,
            PhoneMicSource(MicCapture.SAMPLE_RATE, { audioManager.isMicrophoneMute }),
            CrashlyticsReporter,
            ::onStringInTune,
        )
    }

    private val headphones: HeadphoneMonitor by lazy {
        HeadphoneMonitor(audioManager) { tuner.setHeadphones(it) }
    }

    private var micAccess by mutableStateOf(MicAccess())

    /** Counts the times the "mic check is off" line is due, so each one shows for its full time. */
    private var micOffNotices by mutableIntStateOf(0)

    @VisibleForTesting
    internal var micPermission: MicPermission =
        SystemMicPermission(this) { answer -> onMicAnswer(answer) }

    private var micAskedAt = Double.NEGATIVE_INFINITY

    private val micSpeech = MicSpeech()

    /** What a screen reader says, and the string it is about. */
    private var micSaid by mutableStateOf(MicMessage.NOTHING to -1)

    private var sessionWait by mutableStateOf(MicSessionWait())

    /** The player asked for the session's next string. */
    private var sessionSkips = false

    private val screenAwake = MicScreenAwake()

    private var reducedMotion by mutableStateOf(false)

    private val onFrame =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                tuner.tick(reducedMotion)
                followMic(frameTimeNanos / 1e6)
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val audioManager: AudioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    private val analytics: FirebaseAnalytics by lazy { FirebaseAnalytics.getInstance(this) }

    private var savedPitch: Int = DEFAULT_PITCH
    private var autoPlayed = false

    private var sessionModeActive = mutableStateOf(false)

    /** A phone or tablet without one never sees the way in. */
    private val hasMicrophone by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }

    private fun wantsMic() = prefs.getBoolean(KEY_MIC_CHECK, false)

    @VisibleForTesting
    internal fun onMicAnswer(answer: MicAnswer) =
        onMicEvent(MicEvent.Answered(answer, micPermission.mayAskAgain(), unseen = uptimeMs() - micAskedAt < UNSEEN_MS))

    private fun onMicEvent(event: MicEvent) {
        val step = micStep(micAccess, event)
        micAccess = step.access
        step.effects.forEach(::doMicEffect)
    }

    private fun doMicEffect(effect: MicEffect) {
        when (effect) {
            MicEffect.ASK -> {
                micAskedAt = uptimeMs()
                micPermission.ask()
            }

            MicEffect.OPEN_SETTINGS -> {
                openAppSettings()
            }

            MicEffect.LISTEN -> {
                micOffNotices = 0
                screenAwake.used(uptimeMs())
                tuner.turnOnMic()
            }

            MicEffect.STOP -> {
                tuner.turnOffMic()
            }

            MicEffect.SAVE -> {
                prefs.edit().putBoolean(KEY_MIC_CHECK, true).apply()
                logEvent("mic_check_on", mapOf("headphones" to headphones.isConnected()))
            }

            MicEffect.FORGET -> {
                if (wantsMic()) logEvent("mic_check_off")
                prefs.edit().putBoolean(KEY_MIC_CHECK, false).apply()
            }

            MicEffect.SAY_OFF -> {
                micOffNotices++
            }
        }
    }

    private fun askForMicCheck() = onMicEvent(MicEvent.Tapped(wantsMic(), micPermission.isGranted(), micPermission.mayAskAgain()))

    /** The clock of the frame callback. */
    private fun uptimeMs() = System.nanoTime() / 1e6

    /** What goes along with the check on every frame: what is said aloud, and whether the screen may go dark. */
    private fun followMic(now: Double) {
        val mic = tuner.state
        micSpeech.update(micMessage(mic, sessionWait.heardNothing), mic.active, now)
        if (micSpeech.said != micSaid.first) micSaid = micSpeech.said to mic.active
        if (mic.hz > 0) screenAwake.used(now)
        keepScreenOn(screenAwake.isOn(mic.listening, now))
    }

    private fun keepScreenOn(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val isOn = window.attributes.flags and flag != 0
        if (on == isOn) return
        if (on) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        screenAwake.used(uptimeMs())
    }

    private fun onStringInTune(
        string: Int,
        allDone: Boolean,
    ) {
        window.decorView.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.LONG_PRESS
            },
        )
        logEvent("string_in_tune", mapOf("index" to string, "all_done" to allDone))
    }

    private fun openAppSettings() {
        val pages =
            listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                // Some phones have no page for a single app.
                Intent(Settings.ACTION_SETTINGS),
            )
        for (page in pages) {
            try {
                startActivity(page)
                return
            } catch (e: ActivityNotFoundException) {
                Timber.w(e, "no settings page for %s", page.action)
            }
        }
        micOffNotices++
    }

    private fun exitSessionMode() {
        Timber.d("session: exit")
        sessionModeActive.value = false
        tuner.deselect()
    }

    private fun shareTuning(tuning: Tuning) {
        val encoded = encodeTuning(tuning)
        val shareIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Banjen Tuning: ${tuning.name}")
                putExtra(Intent.EXTRA_TEXT, "Banjen Tuning: $encoded")
            }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_tuning)))
    }

    private fun isVolumeLow(): Boolean {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return isVolumeLow(current, max)
    }

    private fun logEvent(
        name: String,
        params: Map<String, Any?> = emptyMap(),
    ) {
        val bundle = Bundle()
        params.forEach { (key, value) ->
            when (value) {
                is String -> {
                    bundle.putString(key, value)
                }

                is Int -> {
                    bundle.putInt(key, value)
                }

                is Long -> {
                    bundle.putLong(key, value)
                }

                is Double -> {
                    bundle.putDouble(key, value)
                }

                is Boolean -> {
                    bundle.putBoolean(key, value)
                }

                null -> {}

                else -> {
                    bundle.putString(key, value.toString())
                }
            }
        }
        analytics.logEvent(name, bundle)
        Timber.d("Analytics: $name $params")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))

        // Animate splash exit using the SplashScreen SDK (custom fade + subtle shrink for smooth handoff)
        splashScreen.setOnExitAnimationListener { splashScreenViewProvider ->
            val splashScreenView = splashScreenViewProvider.view
            splashScreenView
                .animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(280)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction {
                    splashScreenViewProvider.remove()
                }.start()
        }
        volumeControlStream = AudioManager.STREAM_MUSIC

        savedPitch = prefs.getInt(KEY_REFERENCE_PITCH, DEFAULT_PITCH)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (sessionModeActive.value) {
                        exitSessionMode()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )

        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        MobileAds.initialize(this)
        // A screen that is built again keeps its intent, but nobody has tapped the widget again.
        val autoPlayIndex = if (savedInstanceState == null) parseStringIndex(intent) else -1
        if (autoPlayIndex >= 0) {
            logEvent("widget_string_tapped", mapOf("index" to autoPlayIndex))
        }
        micAccess = MicAccess.unpack(savedInstanceState?.getIntArray(KEY_MIC_ACCESS))
        onMicEvent(MicEvent.Opened(wantsMic(), micPermission.isGranted()))
        setContent { Contents(autoPlayIndex) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntArray(KEY_MIC_ACCESS, micAccess.pack())
    }

    override fun onPause() {
        Timber.d("onPause: sessionWasActive=%b", sessionModeActive.value)
        // The system's question for the microphone also pauses the screen: the session waits for the answer.
        if (sessionModeActive.value && !micAccess.asking) {
            exitSessionMode()
        }
        Choreographer.getInstance().removeFrameCallback(onFrame)
        headphones.stop()
        tuner.pause(keepString = micAccess.asking)
        keepScreenOn(false)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        reducedMotion = isReducedMotion()
        Choreographer.getInstance().postFrameCallback(onFrame)
        headphones.start()
        screenAwake.used(uptimeMs())
        // The permission may have been given or taken away in the phone's settings meanwhile.
        onMicEvent(MicEvent.Returned(wantsMic(), micPermission.isGranted(), tuner.state.listening))
        tuner.resume()
    }

    override fun onDestroy() {
        toneGenerator.release()
        super.onDestroy()
    }

    @Composable
    fun Contents(autoPlayIndex: Int = -1) {
        MaterialTheme(
            colorScheme =
                lightColorScheme(
                    primary = colorResource(id = R.color.banjen_accent),
                    onPrimary = colorResource(id = R.color.banjen_background),
                    secondary = colorResource(id = R.color.banjen_gray),
                    onSecondary = colorResource(id = R.color.banjen_accent),
                    background = colorResource(id = R.color.banjen_background),
                    onBackground = colorResource(id = R.color.banjen_accent),
                    surface = colorResource(id = R.color.banjen_gray_light),
                    onSurface = colorResource(id = R.color.banjen_accent),
                    error = Color(0xFFF44336),
                    onError = Color.White,
                ),
        ) {
            MainLayout(autoPlayIndex)
        }
    }

    @Composable
    fun MainLayout(autoPlayIndex: Int = -1) {
        val snackbarHostState = remember { SnackbarHostState() }
        val referencePitch = remember { mutableIntStateOf(savedPitch) }

        NormalLayout(snackbarHostState, referencePitch, autoPlayIndex)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun NormalLayout(
        snackbarHostState: SnackbarHostState,
        referencePitch: MutableIntState,
        autoPlayIndex: Int = -1,
    ) {
        val scope = rememberCoroutineScope()
        var showSettings by remember { mutableStateOf(false) }
        var micJustTurnedOff by remember { mutableStateOf(false) }
        val mic = tuner.state
        val message = micMessage(mic, sessionWait.heardNothing)
        val strip = rememberMicStripSize()
        val selected = mic.selected

        val savedInstrumentIndex =
            prefs
                .getInt(KEY_INSTRUMENT_INDEX, 0)
                .coerceIn(0, ALL_INSTRUMENTS.size - 1)
        val savedTuningModelIndex = prefs.getInt(KEY_TUNING_INDEX, 0)

        var instrumentIndex by remember { mutableIntStateOf(savedInstrumentIndex) }
        var tuningModelIndex by remember {
            mutableIntStateOf(
                savedTuningModelIndex.coerceIn(0, ALL_INSTRUMENTS[savedInstrumentIndex].tunings.size - 1),
            )
        }

        val currentInstrument = ALL_INSTRUMENTS[instrumentIndex]
        val currentTuningModel = currentInstrument.tunings[tuningModelIndex]

        fun effectiveHz(index: Int): Float =
            currentTuningModel.notes.getOrNull(index)?.let { it.frequency * calculatePitchRatio(referencePitch.intValue) } ?: 0f

        fun targetsHz() = currentTuningModel.notes.indices.map(::effectiveHz)

        val isVolumeLow = remember { mutableStateOf(false) }
        val volumeLowMessage = stringResource(id = R.string.volume_low_message)
        var volumeWarning by remember { mutableStateOf<Job?>(null) }
        // Full volume is wrong advice for headphones, and the warning must never cover the match.
        val hidesVolumeWarning = tuner.state.run { listening && (headphones || phase != MicCheckPhase.TONE) }

        fun warnIfVolumeLow() {
            isVolumeLow.value = isVolumeLow()
            volumeWarning?.cancel()
            if (!isVolumeLow.value || tuner.state.run { listening && headphones }) return
            volumeWarning = scope.launch { snackbarHostState.showSnackbar(volumeLowMessage) }
        }

        LaunchedEffect(hidesVolumeWarning) {
            if (hidesVolumeWarning) volumeWarning?.cancel()
        }

        // Debug state for ads (and future): surfaced only in DEBUG builds via settings sheet.
        val adDebugStatus = remember { mutableStateOf("idle") }
        val forceDebugAd = remember { mutableStateOf(false) }

        LaunchedEffect(micOffNotices) {
            micJustTurnedOff = micOffNotices > 0
            delay(MIC_OFF_NOTICE_MS)
            micJustTurnedOff = false
        }

        // No ad while the microphone is on or the line about it shows, and none under a finger that just tapped.
        val sheetIsOpen = showSettings || micAccess.sheet != MicSheet.NONE
        val screenIsIdle = selected == -1 && !mic.enabled && !micJustTurnedOff && !sheetIsOpen
        var adIsDue by remember { mutableStateOf(false) }
        LaunchedEffect(screenIsIdle) {
            adIsDue = false
            if (!screenIsIdle) return@LaunchedEffect
            delay(AD_AFTER_TAP_MS)
            adIsDue = true
        }

        LaunchedEffect(currentTuningModel) {
            tuner.retarget(targetsHz(), -1)
            if (autoPlayIndex in currentTuningModel.notes.indices && !autoPlayed) {
                autoPlayed = true
                isVolumeLow.value = isVolumeLow()
                tuner.select(autoPlayIndex, effectiveHz(autoPlayIndex))
            }
        }

        // Session mode: goes through each string while keeping the main UI visible.
        // With the microphone check on, a string is left only once it is in tune.
        LaunchedEffect(sessionModeActive.value) {
            sessionWait = MicSessionWait()
            sessionSkips = false
            if (!sessionModeActive.value) return@LaunchedEffect
            warnIfVolumeLow()
            for (index in currentTuningModel.notes.indices) {
                Timber.d("session: string index=%d note=%s", index, currentTuningModel.notes[index].name)
                tuner.select(index, effectiveHz(index))
                sessionWait = MicSessionWait()
                while (!sessionWait.over && !sessionSkips) {
                    delay(SESSION_STEP_MS)
                    if (micAccess.asking) continue
                    val heard = tuner.state
                    sessionWait =
                        sessionWait.after(SESSION_STEP_MS, heard.hearing, heard.phase == MicCheckPhase.IN_TUNE, note = heard.hz > 0)
                }
                sessionSkips = false
            }
            // Leave the last "in tune" on screen instead of clearing it. Anything else ends with the tone.
            if (tuner.state.phase == MicCheckPhase.IN_TUNE) sessionModeActive.value = false else exitSessionMode()
        }

        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier =
                        Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = if (mic.enabled) strip.height else 0.dp),
                )
            },
            containerColor = colorResource(id = R.color.banjen_background),
            contentWindowInsets = WindowInsets(0),
        ) { paddingValues ->
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(paddingValues),
            ) {
                val isShort = isShortScreen(maxHeight.value)
                BanjoStringCanvas(
                    notes = currentTuningModel.notes,
                    selectedString = selected,
                    tuner = tuner,
                    micWords = micWords(message),
                    stripHeight = strip.height,
                    reducedMotion = reducedMotion,
                    onStringSelected = { index ->
                        if (sessionModeActive.value) return@BanjoStringCanvas
                        if (index == -1) {
                            Timber.d("tap: stop prevIndex=%d", selected)
                            logEvent(
                                "string_stopped",
                                mapOf(
                                    "index" to selected,
                                    "instrument" to currentInstrument.name,
                                    "tuning" to currentTuningModel.name,
                                ),
                            )
                            tuner.deselect()
                            isVolumeLow.value = false
                        } else {
                            val note = currentTuningModel.notes.getOrNull(index) ?: return@BanjoStringCanvas
                            Timber.d(
                                "tap: play index=%d note=%s freq=%.2fHz instrument=%s tuning=%s refPitch=%d",
                                index,
                                note.name,
                                effectiveHz(index),
                                currentInstrument.name,
                                currentTuningModel.name,
                                referencePitch.intValue,
                            )
                            logEvent(
                                "string_played",
                                mapOf(
                                    "index" to index,
                                    "note" to note.name,
                                    "instrument" to currentInstrument.name,
                                    "tuning" to currentTuningModel.name,
                                    "ref_pitch" to referencePitch.intValue,
                                ),
                            )
                            tuner.select(index, effectiveHz(index))
                            warnIfVolumeLow()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                // Show ad banner only on the idle screen (or force in debug for testing).
                val showAd = (screenIsIdle && adIsDue) || (BuildConfig.DEBUG && forceDebugAd.value)
                var adIsBuilt by remember { mutableStateOf(false) }
                if (showAd && !adIsBuilt) adIsBuilt = true
                if (adIsBuilt) {
                    AdBanner(
                        visible = showAd,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    ) { status -> adDebugStatus.value = status }
                }

                if (mic.enabled) {
                    MicCheckStrip(
                        state = mic,
                        size = strip,
                        onTurnOff = { onMicEvent(MicEvent.TurnedOff) },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                } else if (hasMicrophone) {
                    if (micJustTurnedOff) {
                        MicOffNotice(Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                    }
                    // Sits above the banner's place whether or not the banner shows, so it never moves.
                    MicCheckButton(
                        onClick = ::askForMicCheck,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 78.dp),
                    )
                }
                MicSaid(
                    text =
                        if (micJustTurnedOff && !mic.enabled) {
                            stringResource(R.string.mic_is_off)
                        } else {
                            micSaidText(micSaid.first, currentTuningModel.notes.getOrNull(micSaid.second)?.name)
                        },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = strip.height),
                )

                // Debug indicator (always visible in DEBUG) + status from ad loads.
                if (BuildConfig.DEBUG) {
                    Text(
                        "DBG:${adDebugStatus.value}",
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFF6B6B),
                    )
                }

                val offersNext = sessionModeActive.value && sessionWait.offersNext

                // Overlay: BANJEN wordmark + pill buttons float over the canvas
                CanvasOverlay(
                    showsName = !(offersNext && isShort),
                    isSessionActive = sessionModeActive.value,
                    isStringActive = selected >= 0,
                    onSessionClick = {
                        Timber.d("session: start tuning=%s strings=%d", currentTuningModel.name, currentTuningModel.notes.size)
                        logEvent(
                            "session_started",
                            mapOf(
                                "instrument" to currentInstrument.name,
                                "tuning" to currentTuningModel.name,
                                "strings" to currentTuningModel.notes.size,
                            ),
                        )
                        sessionModeActive.value = true
                    },
                    onSettingsClick = {
                        logEvent(
                            "settings_opened",
                            mapOf(
                                "instrument" to currentInstrument.name,
                                "tuning" to currentTuningModel.name,
                            ),
                        )
                        showSettings = true
                    },
                    onStopClick = {
                        logEvent(
                            "session_stopped",
                            mapOf(
                                "instrument" to currentInstrument.name,
                                "tuning" to currentTuningModel.name,
                            ),
                        )
                        exitSessionMode()
                    },
                )

                // Under the top row, where nothing else is, so that no text makes room for it. A short screen has the
                // labels there: the button takes the place of the app's name.
                if (offersNext) {
                    MicNextStringButton(
                        isLast = selected == currentTuningModel.notes.lastIndex,
                        onClick = { sessionSkips = true },
                        modifier =
                            Modifier
                                .align(Alignment.TopCenter)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(horizontal = if (isShort) 64.dp else 0.dp)
                                .padding(top = if (isShort) 4.dp else 64.dp),
                    )
                }
            }
        }

        if (showSettings) {
            ModalBottomSheet(
                onDismissRequest = { showSettings = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = colorResource(id = R.color.banjen_background),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                ) {
                    SelectorRow(
                        instrumentName = currentInstrument.name,
                        tuningName = currentTuningModel.name,
                        instruments = ALL_INSTRUMENTS,
                        onInstrumentSelected = { newIndex ->
                            val name = ALL_INSTRUMENTS[newIndex].name
                            Timber.d("instrumentChange: newIndex=%d name=%s", newIndex, name)
                            logEvent("instrument_selected", mapOf("name" to name, "index" to newIndex))
                            // The session goes over the strings of the old tuning.
                            if (sessionModeActive.value) exitSessionMode()
                            showSettings = false
                            isVolumeLow.value = false
                            instrumentIndex = newIndex
                            tuningModelIndex = 0
                            prefs
                                .edit()
                                .putInt(KEY_INSTRUMENT_INDEX, newIndex)
                                .putInt(KEY_TUNING_INDEX, 0)
                                .apply()
                        },
                        tunings = currentInstrument.tunings,
                        onTuningSelected = { newIndex ->
                            val name = currentInstrument.tunings[newIndex].name
                            Timber.d("tuningChange: newIndex=%d name=%s", newIndex, name)
                            logEvent("tuning_selected", mapOf("name" to name, "index" to newIndex))
                            if (sessionModeActive.value) exitSessionMode()
                            showSettings = false
                            isVolumeLow.value = false
                            tuningModelIndex = newIndex
                            prefs
                                .edit()
                                .putInt(KEY_TUNING_INDEX, newIndex)
                                .apply()
                        },
                        onShareTuning = {
                            logEvent(
                                "tuning_shared",
                                mapOf(
                                    "instrument" to currentInstrument.name,
                                    "tuning" to currentTuningModel.name,
                                ),
                            )
                            shareTuning(currentTuningModel)
                        },
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color(0xFF49251E)),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    PitchControl(referencePitch) { newPitch ->
                        prefs.edit().putInt(KEY_REFERENCE_PITCH, newPitch).apply()
                        Timber.d("pitchAdjust: newA=%d", newPitch)
                        tuner.retarget(targetsHz(), selected)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (hasMicrophone) {
                        MicCheckSettingRow(mic) { on ->
                            if (on) {
                                showSettings = false
                                askForMicCheck()
                            } else {
                                onMicEvent(MicEvent.TurnedOff)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))

                    // Debug page (DEBUG builds only). Shows ad config + live status from AdListener.
                    // Allows forcing the banner for ad testing independent of string selection.
                    // Use to verify init, unit IDs, load success/fail codes after R8 changes.
                    if (BuildConfig.DEBUG) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Color(0xFF49251E)),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "DEBUG",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFF6B6B),
                            fontWeight = FontWeight.Bold,
                        )
                        Text("ad status: ${adDebugStatus.value}", style = MaterialTheme.typography.bodySmall)
                        val maskedUnit =
                            stringResource(id = R.string.ads_unit_id_banner).let { u ->
                                if (u.length > 8) u.take(8) + "..." + u.takeLast(4) else u
                            }
                        Text("banner unit: $maskedUnit", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val newVal = !forceDebugAd.value
                                    logEvent("debug_force_ad_toggled", mapOf("enabled" to newVal))
                                    forceDebugAd.value = newVal
                                },
                                contentPadding =
                                    androidx.compose.foundation.layout
                                        .PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (forceDebugAd.value) "hide debug ad" else "force show ad",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            TextButton(
                                onClick = {
                                    logEvent("debug_ad_re_request")
                                    forceDebugAd.value = true
                                    adDebugStatus.value = "re-request"
                                },
                                contentPadding =
                                    androidx.compose.foundation.layout
                                        .PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text("re-request", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        when (micAccess.sheet) {
            MicSheet.NONE -> {}

            MicSheet.EXPLAIN -> {
                MicIntroSheet(
                    onContinue = { onMicEvent(MicEvent.Continued(micPermission.mayAskAgain())) },
                    onDismiss = { onMicEvent(MicEvent.Dismissed) },
                )
            }

            MicSheet.HELP -> {
                MicHelpSheet(
                    onOpenSettings = { onMicEvent(MicEvent.OpenedSettings) },
                    onDismiss = { onMicEvent(MicEvent.Dismissed) },
                )
            }
        }
    }

    private fun isReducedMotion() = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    @Composable
    private fun SelectorRow(
        instrumentName: String,
        tuningName: String,
        instruments: List<Instrument>,
        onInstrumentSelected: (Int) -> Unit,
        tunings: List<Tuning>,
        onTuningSelected: (Int) -> Unit,
        onShareTuning: () -> Unit,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DropdownSelector(
                modifier = Modifier.fillMaxWidth(),
                label = instrumentName,
                items = instruments.map { it.name },
                onSelected = onInstrumentSelected,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DropdownSelector(
                    modifier = Modifier.weight(1f),
                    label = tuningName,
                    items = tunings.map { it.name },
                    onSelected = onTuningSelected,
                )
                IconButton(onClick = onShareTuning, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(id = R.string.share_tuning),
                        tint = colorResource(id = R.color.banjen_accent),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    @Composable
    private fun DropdownSelector(
        label: String,
        items: List<String>,
        onSelected: (Int) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        var expanded by remember { mutableStateOf(false) }

        Box(modifier) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF49251E))
                        .border(1.dp, Color(0xFF6B4035), RoundedCornerShape(24.dp))
                        .clickable { expanded = true }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFFFFBE9),
                        ),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = Color(0xFFFFFBE9),
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                items.forEachIndexed { index, item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            expanded = false
                            onSelected(index)
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun PitchControl(
        referencePitch: MutableState<Int>,
        onPitchChanged: (Int) -> Unit,
    ) {
        val pitchLabel = stringResource(id = R.string.reference_pitch_label)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp),
        ) {
            IconButton(
                onClick = {
                    val oldPitch = referencePitch.value
                    val newPitch = clampPitch(oldPitch - 1)
                    referencePitch.value = newPitch
                    logEvent("pitch_decreased", mapOf("from" to oldPitch, "to" to newPitch))
                    onPitchChanged(newPitch)
                },
                enabled = canDecreasePitch(referencePitch.value),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Remove,
                    contentDescription = "$pitchLabel -1",
                    tint = colorResource(id = R.color.banjen_accent),
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "A=${referencePitch.value}",
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = colorResource(id = R.color.banjen_accent),
                        textAlign = TextAlign.Center,
                    ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val oldPitch = referencePitch.value
                    val newPitch = clampPitch(oldPitch + 1)
                    referencePitch.value = newPitch
                    logEvent("pitch_increased", mapOf("from" to oldPitch, "to" to newPitch))
                    onPitchChanged(newPitch)
                },
                enabled = canIncreasePitch(referencePitch.value),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "$pitchLabel +1",
                    tint = colorResource(id = R.color.banjen_accent),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }

    /** Built once and then only shown or hidden: a new ad must not load where a control was just tapped. */
    @Composable
    private fun AdBanner(
        visible: Boolean,
        modifier: Modifier = Modifier,
        onStatusUpdate: (String) -> Unit = {},
    ) {
        val adsUnitId = stringResource(id = R.string.ads_unit_id_banner)

        AndroidView(
            factory = { context ->
                AdView(context).apply {
                    adUnitId = adsUnitId
                    setAdSize(AdSize.BANNER)
                    adListener =
                        object : AdListener() {
                            override fun onAdLoaded() {
                                Timber.i("Ad: loaded unit=%s", adsUnitId.take(12) + "...")
                                onStatusUpdate("loaded")
                            }

                            override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                                Timber.w("Ad: failed code=%d msg=%s domain=%s", loadAdError.code, loadAdError.message, loadAdError.domain)
                                onStatusUpdate("failed:${loadAdError.code}")
                            }

                            override fun onAdOpened() {
                                Timber.d("Ad: opened")
                            }

                            override fun onAdClosed() {
                                Timber.d("Ad: closed")
                            }
                        }
                    loadAd(AdRequest.Builder().build())
                    onStatusUpdate("requested")
                }
            },
            update = { ad ->
                if (visible) ad.resume() else ad.pause()
                ad.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            },
            onRelease = { it.destroy() },
            // Hidden, it is not placed at all: it would still take the taps meant for the strings under it.
            modifier =
                modifier.wrapContentSize().layout { measurable, constraints ->
                    val ad = measurable.measure(constraints)
                    layout(ad.width, ad.height) { if (visible) ad.place(0, 0) }
                },
        )
    }

    @Composable
    private fun CanvasOverlay(
        showsName: Boolean,
        isSessionActive: Boolean,
        isStringActive: Boolean,
        onSessionClick: () -> Unit,
        onSettingsClick: () -> Unit,
        onStopClick: () -> Unit,
    ) {
        val overlayAlpha by animateFloatAsState(
            // Keep chrome fully visible during a session so the Stop button stays clear;
            // only dim when a single string is manually being played.
            targetValue = if (isStringActive && !isSessionActive) 0.35f else 1f,
            animationSpec = tween(300),
            label = "overlay-alpha",
        )

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .graphicsLayer(alpha = overlayAlpha),
        ) {
            // Main row: play (or space), title, settings. Title stays aligned to play level.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Single toggle: Play when idle, Stop while a session is running.
                Box(modifier = Modifier.size(48.dp)) {
                    SessionTogglePill(
                        isSessionActive = isSessionActive,
                        onSessionClick = onSessionClick,
                        onStopClick = onStopClick,
                    )
                }

                Text(
                    text = "BANJEN",
                    modifier = Modifier.alpha(if (showsName) 1f else 0f),
                    style =
                        androidx.compose.ui.text.TextStyle(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF5C4A3E),
                            letterSpacing = 4.sp,
                        ),
                )

                PillIconButton(
                    icon = painterResource(id = R.drawable.ic_gear),
                    contentDescription = stringResource(id = R.string.settings_label),
                    onClick = onSettingsClick,
                    size = 48.dp,
                    iconSize = 24.dp,
                )
            }
        }
    }

    // Play/Stop toggle pill. Cross-fades + scales between the two icons (micro-interaction)
    // as the session starts/stops, and routes taps to the matching handler.
    @Composable
    private fun SessionTogglePill(
        isSessionActive: Boolean,
        onSessionClick: () -> Unit,
        onStopClick: () -> Unit,
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.92f else 1f,
            animationSpec = tween(100),
            label = "session-toggle-scale",
        )

        Box(
            modifier =
                Modifier
                    .graphicsLayer(scaleX = scale, scaleY = scale)
                    .size(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF49251E))
                    .border(1.dp, Color(0xFF6B4035), RoundedCornerShape(50))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = { if (isSessionActive) onStopClick() else onSessionClick() },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = isSessionActive,
                transitionSpec = {
                    (scaleIn(initialScale = 0.5f) + fadeIn(tween(200))) togetherWith
                        (scaleOut(targetScale = 0.5f) + fadeOut(tween(200)))
                },
                label = "session-toggle-icon",
            ) { active ->
                Icon(
                    painter = painterResource(id = if (active) R.drawable.ic_stop else R.drawable.ic_play),
                    contentDescription =
                        if (active) {
                            stringResource(id = R.string.session_stop)
                        } else {
                            stringResource(id = R.string.session_mode_label)
                        },
                    tint = Color(0xFFFFFBE9),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }

    @Composable
    private fun PillIconButton(
        icon: androidx.compose.ui.graphics.painter.Painter,
        contentDescription: String,
        onClick: () -> Unit,
        size: Dp = 40.dp,
        iconSize: Dp = 20.dp,
        modifier: Modifier = Modifier,
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.92f else 1f,
            animationSpec = tween(100),
            label = "pill-scale",
        )

        Box(
            modifier =
                modifier
                    .graphicsLayer(scaleX = scale, scaleY = scale)
                    .size(size)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF49251E))
                    .border(1.dp, Color(0xFF6B4035), RoundedCornerShape(50))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = onClick,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = Color(0xFFFFFBE9),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
