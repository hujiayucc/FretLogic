package com.hujiayucc.fretlogic.ui.workbench

import androidx.compose.ui.platform.LocalLayoutDirection
import com.hujiayucc.fretlogic.core.audio.engine.PlaybackSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import android.app.ActivityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputMode
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.StorageHealth
import com.hujiayucc.fretlogic.data.StoragePart
import com.hujiayucc.fretlogic.workbench.scoreEditor
import com.hujiayucc.fretlogic.data.currentPrivacyNoticeVersion
import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.onboarding.*
import com.hujiayucc.fretlogic.ui.onboarding.IntroductionReference
import com.hujiayucc.fretlogic.ui.pages.*
import com.hujiayucc.fretlogic.ui.settings.*
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.theme.*
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun shouldRetainInactiveWorkbenchPages(isLowRamDevice: Boolean, totalMemoryBytes: Long): Boolean =
    !isLowRamDevice && totalMemoryBytes >= 8L * 1024 * 1024 * 1024

@Composable
internal fun FretWorkbench(
    debug: DebugLaunchConfig?,
    container: AppContainer,
    applyLanguage: (String) -> Unit,
    systemBars: @Composable (Boolean) -> Unit
) {
    val prefs = container.preferences
    val navigationStyle = prefs.bottomNavigationStyle
    val navigationAppearance = prefs.bottomNavigationAppearance
    val density = LocalDensity.current
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val railWidth = when {
        windowWidth >= 840.dp -> 100.dp
        windowWidth >= 600.dp -> 84.dp
        else -> 0.dp
    }
    val session = container.session
    val scoreFocus = rememberSaveable { mutableStateOf(false) }
    val chrome = remember(scoreFocus) { WorkbenchChrome(scoreFocus) }
    val immersive = session.page == WorkbenchPage.SCORES && scoreFocus.value
    val useRail = !immersive && railWidth > 0.dp
    val startInset = if (useRail) railWidth else 0.dp
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val usableWidth = (windowWidth - startInset - safePadding.calculateStartPadding(layoutDirection) -
        safePadding.calculateEndPadding(layoutDirection)).coerceAtLeast(0.dp)
    val floatingNavigation = !immersive && !useRail && navigationStyle == BottomNavigationStyle.FLOATING
    val pillNavigation = floatingNavigation
    val systemNavigationInset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val audio = container.audio
    val playing by audio.isPlaying.collectAsState()
    val transport by audio.transport.collectAsState()
    val source = if (session.dualTrackPlaying) WorkbenchPage.SCORES else session.playbackPage
    val localFile = transport?.source == PlaybackSource.FILE
    val sourceTitle = when {
        localFile -> R.string.hifi_local
        transport?.source == PlaybackSource.PRACTICE -> R.string.practice_title
        else -> (source ?: WorkbenchPage.SCORES).titleRes
    }
    val ownControls = session.page == WorkbenchPage.SCORES &&
        (session.dualTrackPlaying || transport?.source == PlaybackSource.PRACTICE)
    val showPlayer = !immersive && !ownControls && ((playing && transport != null) || session.dualTrackPlaying)
    var compactPlayer by rememberSaveable { mutableStateOf(false) }
    var localPlayer by rememberSaveable { mutableStateOf(false) }
    val playerHeight = if (compactPlayer) 48.dp else 64.dp
    val bottomInset = systemNavigationInset + if (useRail || immersive) 0.dp else navigationClearance(navigationStyle)
    val contentBottomPadding = bottomInset + if (showPlayer) playerHeight + 8.dp else 0.dp
    val editor = scoreEditor(container)
    val editorState by editor.state.collectAsState()
    val document = editorState.document
    val navigationScope = rememberCoroutineScope()
    val systemStatusInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val showTip = debug == null && !immersive && prefs.completedIntroduction &&
        session.page.name !in prefs.dismissedHints && LocalWindowInfo.current.containerSize.height > with(density) { 480.dp.roundToPx() }
    val toolbarHeight = systemStatusInset + if (immersive) 0.dp else 48.dp
    val tipHeight = (44.dp * density.fontScale).coerceIn(48.dp, 84.dp)
    val contentTopPadding = toolbarHeight + if (showTip) tipHeight else 0.dp
    val pageVerticalPadding = PaddingValues(
        top = if (immersive) contentTopPadding else contentTopPadding + 6.dp,
        bottom = contentBottomPadding + 6.dp
    )
    val navigationTravel = with(LocalDensity.current) { navigationClearance(navigationStyle).roundToPx() }
    val navigationScroll = remember(floatingNavigation, session.page, session.explorerView, session.debugGeneration, navigationTravel) {
        if (floatingNavigation) FloatingNavigationScroll(navigationTravel, navigationScope) else null
    }
    val navigationHidden by remember(navigationScroll) { derivedStateOf { navigationScroll?.hidden == true } }
    val retainInactivePages = remember(container.application) {
        val manager = container.application.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        shouldRetainInactiveWorkbenchPages(manager.isLowRamDevice, memory.totalMem)
    }
    val showLaunchScreen = debug == null && !session.launchPreloadDone
    val readyPages = remember(session.debugGeneration) { mutableStateMapOf<WorkbenchPage, Boolean>() }
    val retainedPages = remember(session.debugGeneration) { mutableStateListOf(session.page) }
    LaunchedEffect(debug) {
        if (debug != null) session.launchPreloadDone = true
    }
    LaunchedEffect(session.page, retainInactivePages) {
        if (retainInactivePages && session.page !in retainedPages) retainedPages.add(session.page)
    }
    // Wait for AudioTrack.play() before publishing; a rejected format never starts music.
    val output by audio.hiFi.status.collectAsState()
    fun stopPlayback() {
        editor.stopPractice?.invoke()
        if (session.dualTrackPlaying) editor.onStopSync?.invoke()
        if (audio.isPlaying.value) audio.stop()
    }
    if (output.mode == AudioOutputMode.SYSTEM && (session.dualTrackPlaying ||
            (playing && transport != null && output.systemRoutes != null))) {
        val background = prefs.backgroundMusic && !session.dualTrackPlaying && audio.backgroundEligible
        SystemMusicSession(sourceTitle, background, ::stopPlayback)
    }
    val stopCurrentPagePlayback = playing && !localFile &&
        (session.playbackPage == session.page || session.playbackPage == null)
    val pageState = rememberSaveableStateHolder()
    var settings by rememberSaveable { mutableStateOf(false) }
    var customTuning by rememberSaveable { mutableStateOf(false) }
    var backup by rememberSaveable { mutableStateOf(false) }
    var manageLibrary by rememberSaveable { mutableStateOf(false) }
    var reference by rememberSaveable { mutableStateOf<IntroductionReference?>(null) }
    val tuning = remember(prefs.tuningId, container.library) {
        TuningCatalog.findById(prefs.tuningId) ?: TuningCatalog.get(TuningPresetId.STANDARD)
    }

    LaunchedEffect(container.ready, debug) {
        if (!container.ready || debug == null || debug == container.appliedDebugConfig) return@LaunchedEffect
        container.appliedDebugConfig = debug
        audio.stop()
        session.debugGeneration++
        editor.resetControls()
        session.page = when (debug.tab) {
            "harmony" -> WorkbenchPage.HARMONY
            "transpose" -> WorkbenchPage.TRANSPOSE
            "scores" -> WorkbenchPage.SCORES
            "lab" -> WorkbenchPage.LAB
            else -> if (debug.view == "circle") WorkbenchPage.HARMONY else WorkbenchPage.EXPLORER
        }
        session.explorerView = debug.view?.takeIf { it in listOf("diagram", "fretboard", "tab") } ?: "diagram"
        val debugCapo = debug.capo?.coerceIn(0, 11) ?: prefs.capo
        val debugChord = ChordParser.parse(debug.chord.orEmpty())
        debugChord?.let { session.showSoundingChord(it, debugCapo) }
        session.debugFret = debug.fret
        debug.key?.substringBefore('_')?.let { ChordParser.parseNote(it)?.first }?.let { session.keyRoot = it }
        ScaleMode.entries.firstOrNull { it.name == debug.key?.substringAfter('_') }?.let { session.mode = it }
        if (session.page == WorkbenchPage.LAB && debugChord != null) {
            val bars = ChordParser.buildPresetProgression(ProgressionPresetId.POP_AXIS, session.keyRoot, session.mode)
            session.replaceProgression(bars.copy(bars = bars.bars.mapIndexed { i, bar ->
                if (i == 0) bar.copy(chord = debugChord, romanHint = null) else bar
            }))
        }
        container.applyPreviewPreferences {
            it.copy(
                theme = debug.theme?.let(AppThemeStyle::fromDebug) ?: it.theme,
                darkMode = when (debug.darkMode) {
                    "dark" -> DarkModePreference.DARK
                    "light" -> DarkModePreference.LIGHT
                    "system" -> DarkModePreference.FOLLOW_SYSTEM
                    else -> it.darkMode
                },
                capo = debug.capo?.coerceIn(0, 11) ?: it.capo,
                tuningId = when (debug.tuning) { "eb" -> "half_step_down"; null -> it.tuningId; else -> debug.tuning },
                leftHanded = debug.leftHanded ?: it.leftHanded,
                voiceLeading = when (debug.voiceLeading) {
                    true -> VoiceLeadingProfile.STRICT_HARMONY
                    false -> VoiceLeadingProfile.GUITAR_ERGONOMICS
                    null -> it.voiceLeading
                }
            )
        }
        debug.lang?.let(applyLanguage)
    }
    val showIntroduction = container.ready && debug == null &&
        (!prefs.completedIntroduction || prefs.acceptedPrivacyVersion < currentPrivacyNoticeVersion)
    LaunchedEffect(container.ready, showIntroduction, prefs.language, debug?.lang) {
        if (container.ready && !showIntroduction && debug?.lang == null && android.os.Build.VERSION.SDK_INT < 33) {
            applyLanguage(prefs.language.tag)
        }
    }
    AudioProblemNotice(audio)
    LaunchedEffect(container.ready, prefs.audioOutput) {
        if (container.ready) audio.hiFi.restoreMode(prefs.audioOutput)
    }
    LaunchedEffect(prefs.audioQuality, prefs.audioBitDepth, prefs.soundBank, prefs.metronome, prefs.countIn) {
        if (audio.soundBank != prefs.soundBank) audio.soundBank = prefs.soundBank
        audio.qualityMode = prefs.audioQuality
        audio.bitDepth = prefs.audioBitDepth
        audio.metronomeEnabled = prefs.metronome
        audio.countInEnabled = prefs.countIn
    }
    if (container.ready && container.settingsHealth != StorageHealth.OK) {
        FretLogicTheme(prefs.theme, prefs.darkMode, prefs.performance, prefs.glassMotion) {
            systemBars(it.isDarkChrome)
            StorageRecoveryDialog(container, StoragePart.SETTINGS, null)
        }
        return
    }
    if (showIntroduction) {
        FirstRunIntroduction(container, applyLanguage, systemBars)
        return
    }
    // Warm other tabs only after the first interactive frame. Low-memory hosts mount on demand.
    LaunchedEffect(container.ready, showLaunchScreen, retainInactivePages, debug) {
        if (!container.ready || showLaunchScreen || !retainInactivePages || debug != null) return@LaunchedEffect
        WorkbenchPage.entries.forEach { page ->
            if (page !in retainedPages) {
                delay(140L)
                if (page !in retainedPages) retainedPages.add(page)
            }
        }
    }
    BackHandler(session.page != WorkbenchPage.EXPLORER) { session.page = WorkbenchPage.EXPLORER }

    val explorer = session.page == WorkbenchPage.EXPLORER
    val soundingChord = session.soundingChord(prefs.capo)
    val capoShape = session.capoShape(prefs.capo)
    val fret = session.debugFret
    val mountWorkbench = container.ready
    val explorerPageIsWarm = mountWorkbench && (explorer ||
        retainInactivePages && WorkbenchPage.EXPLORER in retainedPages)
    val voicings = if (explorerPageIsWarm) key(soundingChord, tuning, prefs.capo, fret) {
        val result by produceState<List<ChordVoicing>?>(null) {
            value = calculate {
                val found = VoicingGenerator.generateForShape(
                    soundingChord, tuning, prefs.capo, if (fret == null) 20 else Int.MAX_VALUE
                )
                if (fret == null) found else found.sortedBy { kotlin.math.abs(it.baseDisplayFret - fret) }.take(20)
            }
        }
        result
    } else null
    val selectedVoicing = voicings?.let(session::selectedVoicing)

    val scoreHasPlaybackContent =
        (document.tab?.events?.any { it.notes.isNotEmpty() } == true && (document.tuning ?: tuning).stringCount == 6) ||
        !document.chords?.bars.isNullOrEmpty()
    val audioButtonEnabled = stopCurrentPagePlayback || when (session.page) {
        WorkbenchPage.SCORES -> scoreHasPlaybackContent
        WorkbenchPage.LAB -> session.labAvailableVoicings.isNotEmpty()
        WorkbenchPage.EXPLORER -> selectedVoicing != null
        WorkbenchPage.HARMONY, WorkbenchPage.TRANSPOSE -> true
    }

    LaunchedEffect(playing, localFile, session.playbackPage, session.page) {
        if (playing && !localFile && session.page == WorkbenchPage.SCORES && session.playbackPage == WorkbenchPage.SCORES) {
            audio.playbackPosition.collect { position ->
                if (position != null && !position.isCountIn && editor.doc.startBar != position.barIndex)
                    editor.selectBar(position.barIndex)
            }
        }
    }

    fun playScoreFromCurrentPosition() {
        val playbackPosition = audio.playbackPosition.value
        val scoreTuning = document.tuning ?: tuning
        val scoreCapo = document.capo ?: prefs.capo
        val scoreBpm = document.bpm(prefs.bpm)
        val startBar = (document.startBar ?: playbackPosition?.barIndex ?: 0).coerceAtLeast(0)
        val resumePosition = playbackPosition?.takeIf { position ->
            session.playbackPage == WorkbenchPage.SCORES && !position.isCountIn && position.barIndex == startBar
        }
        val startTickInBar = resumePosition?.stepIndex ?: 0
        val tabScore = document.tab
        if (tabScore != null) {
            if (scoreTuning.stringCount != 6 || tabScore.events.none { it.notes.isNotEmpty() }) return
            session.playbackPage = WorkbenchPage.SCORES
            audio.startTablature(
                document.playable(tabScore, container.library.customChordQualities),
                scoreTuning,
                scoreCapo,
                scoreBpm,
                prefs.loop,
                startBar.coerceAtMost(tabScore.measureCount - 1),
                prefs.countIn,
                startTickInBar.coerceIn(0, tabScore.measureTicks - 1)
            )
            return
        }

        if (document.chords == null) return
        val rhythm = PresetCatalog.getRhythmPattern(prefs.rhythm)
        val loop = prefs.loop
        val countIn = prefs.countIn
        navigationScope.launch {
            val scoreVoicings = calculate { document.voicings(scoreTuning, scoreCapo) }
            if (scoreVoicings.isEmpty() || editor.doc != document) return@launch
            session.playbackPage = WorkbenchPage.SCORES
            audio.startScoreProgression(
                scoreVoicings,
                rhythm,
                scoreBpm,
                loop,
                startBar.coerceAtMost(scoreVoicings.lastIndex),
                countIn,
                startTickInBar.coerceIn(0, rhythm.stepsPerBar - 1),
                instruments = document.chords?.bars.orEmpty().map { it.instruments }
            )
        }
    }

    FretLogicTheme(prefs.theme, prefs.darkMode, prefs.performance, prefs.glassMotion && !playing && !session.dualTrackPlaying) { tokens ->
        systemBars(tokens.isDarkChrome)
        var launchTimedOut by remember(showLaunchScreen) { mutableStateOf(false) }
        LaunchedEffect(showLaunchScreen, container.ready) {
            if (showLaunchScreen && container.ready) {
                delay(1800L)
                launchTimedOut = true
            }
        }
        val launchReadyToDismiss = container.ready && (readyPages[session.page] == true || launchTimedOut)
        val touching = remember { mutableStateOf(false) }
        val liveBackdrop = navigationAppearance.hasLiveBackdrop() && !showLaunchScreen
        val navigationBackdrop = if (liveBackdrop) rememberNavigationBackdropSource() else null
        val navigationPage = if (liveBackdrop && !navigationHidden) rememberNavigationBackdropSource() else null
        CompositionLocalProvider(
            LocalWorkbenchHaptics provides prefs.hapticFeedback,
            LocalWorkbenchWidth provides usableWidth,
            LocalWorkbenchChrome provides chrome
        ) {
            Box(Modifier.fillMaxSize()) {
                if (mountWorkbench) {
                    LiquidGlassBackdrop(Modifier.matchParentSize().recordNavigationBackdrop(navigationBackdrop)) { touching.value }
                }
                if (!mountWorkbench) {
                    if (!showLaunchScreen) {
                        LiquidGlassBackdrop(Modifier.matchParentSize())
                        Text(stringResource(R.string.label_loading), Modifier.align(Alignment.Center))
                    }
                } else {
                    val settingsLabel = stringResource(R.string.label_settings)
                    val audioLabel = stringResource(
                        when {
                            stopCurrentPagePlayback -> R.string.label_stop
                            session.page == WorkbenchPage.SCORES ||
                                session.page == WorkbenchPage.LAB ||
                                (session.page == WorkbenchPage.EXPLORER && session.explorerView == "tab") -> R.string.label_play
                            else -> R.string.label_strum
                        }
                    )
                    if (useRail) {
                        WorkbenchRail(session.page, Modifier.align(Alignment.CenterStart).fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)).width(railWidth)) {
                            session.page = it
                        }
                    }
                    Column(
                        Modifier.fillMaxSize().padding(start = startInset).windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                        )
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                            LaunchedEffect(session.debugGeneration) {
                                if (session.debugGeneration > 0) {
                                    WorkbenchPage.entries.forEach { page -> pageState.removeState(page.name) }
                                }
                            }
                            key(session.debugGeneration) {
                                WorkbenchPage.entries
                                    .filter { page -> page == session.page || retainInactivePages && page in retainedPages }
                                    .forEach { page ->
                                        val activePage = page == session.page
                                        key(page) {
                                            pageState.SaveableStateProvider(page.name) {
                                                val reduced = LocalReducedGraphicsEffects.current
                                                val opacity = remember { Animatable(if (activePage && showLaunchScreen) 1f else 0f) }
                                                LaunchedEffect(activePage, reduced) {
                                                    if (!activePage || reduced) opacity.snapTo(if (activePage) 1f else 0f)
                                                    else opacity.animateTo(1f, tween(180))
                                                }
                                                val pageModifier = Modifier.fillMaxSize()
                                                    .zIndex(if (activePage) 1f else 0f)
                                                    .graphicsLayer { alpha = if (activePage) opacity.value else 0f }
                                                    .then(
                                                        if (activePage) Modifier.pointerInput(Unit) {
                                                            try {
                                                                awaitPointerEventScope {
                                                                    while (true) {
                                                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                                                        touching.value = event.changes.any { it.pressed }
                                                                    }
                                                                }
                                                            } finally {
                                                                touching.value = false
                                                            }
                                                        }
                                                        else Modifier
                                                            .clearAndSetSemantics {}
                                                            .focusProperties { canFocus = false }
                                                            .pointerInput(Unit) {
                                                                awaitPointerEventScope {
                                                                    while (true) {
                                                                        awaitPointerEvent(PointerEventPass.Initial)
                                                                            .changes.forEach { it.consume() }
                                                                    }
                                                                }
                                                            }
                                                    )
                                                CompositionLocalProvider(LocalWorkbenchPageActive provides activePage) {
                                                    Box(pageModifier.recordNavigationBackdrop(navigationPage.takeIf { activePage })) {
                                                        if (page == WorkbenchPage.EXPLORER) {
                                                            ExplorerPage(
                                                                container, tuning, debug?.labelMode, contentBottomPadding,
                                                                navigationScroll.takeIf { activePage }, soundingChord, capoShape,
                                                                voicings, selectedVoicing, contentTopPadding,
                                                                onReady = { readyPages[WorkbenchPage.EXPLORER] = true }
                                                            )
                                                        } else {
                                                            // The owner of vertical scrolling applies the toolbar and navigation insets.
                                                            val scoresOwnVerticalScroll = page == WorkbenchPage.SCORES &&
                                                                (document.tab != null || document.chords == null)
                                                            val pageScroll = if (scoresOwnVerticalScroll) {
                                                                Modifier
                                                            } else Modifier.workbenchVerticalScroll(rememberScrollState(), navigationScroll.takeIf { activePage })
                                                                .padding(pageVerticalPadding)
                                                            Column(
                                                                Modifier.fillMaxSize().then(pageScroll)
                                                                    .padding(horizontal = if (immersive && scoresOwnVerticalScroll) 0.dp else 16.dp),
                                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                if (container.storageError && page != WorkbenchPage.SCORES) {
                                                                    Text(stringResource(R.string.label_storage_failed),
                                                                        color = MaterialTheme.colorScheme.error)
                                                                }
                                                                when (page) {
                                                                    WorkbenchPage.EXPLORER -> Unit
                                                                    WorkbenchPage.HARMONY -> HarmonyPage(
                                                                        container, tuning,
                                                                        onReady = { readyPages[WorkbenchPage.HARMONY] = true }
                                                                    )
                                                                    WorkbenchPage.TRANSPOSE -> TransposePage(
                                                                        container, tuning,
                                                                        onReady = { readyPages[WorkbenchPage.TRANSPOSE] = true }
                                                                    )
                                                                    WorkbenchPage.SCORES -> ScoresPage(
                                                                        container, tuning, navigationScroll.takeIf { activePage },
                                                                        pageVerticalPadding,
                                                                        onReady = { readyPages[WorkbenchPage.SCORES] = true }
                                                                    )
                                                                    WorkbenchPage.LAB -> LabPage(
                                                                        container, tuning,
                                                                        onReady = { readyPages[WorkbenchPage.LAB] = true }
                                                                    ) { backup = true }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                            }
                            if (showPlayer) {
                                val active = transport
                                WorkbenchPlayer(audio, active, sourceTitle, compactPlayer, { compactPlayer = !compactPlayer }, {
                                    if (localFile) localPlayer = true else session.page = source ?: WorkbenchPage.SCORES
                                }, {
                                    if (active?.id == audio.transport.value?.id) stopPlayback()
                                }, Modifier.align(Alignment.BottomCenter).zIndex(2f).offset {
                                    IntOffset(0, navigationScroll?.offset?.roundToInt() ?: 0)
                                }.padding(start = 8.dp, end = 8.dp, bottom = bottomInset + 4.dp)
                                    .widthIn(max = 680.dp).fillMaxWidth().height(playerHeight))
                            }
                            if (!immersive && !useRail && !navigationHidden) {
                                val aligned = Modifier.align(Alignment.BottomCenter).offset {
                                    IntOffset(0, navigationScroll?.offset?.roundToInt() ?: 0)
                                }
                                val navigationPosition = if (pillNavigation) aligned.navigationBarsPadding() else aligned
                                WorkbenchNavigation(
                                    navigationStyle, navigationAppearance, session.page, navigationPosition.zIndex(2f),
                                    navigationBackdrop, navigationPage,
                                    bottomInset = if (pillNavigation) 0.dp else systemNavigationInset
                                ) {
                                    session.page = it
                                }
                            }
                        }
                    }
                    if (showTip) {
                        val tipPage = session.page
                        WorkbenchHint(tipPage, Modifier.align(Alignment.TopCenter).padding(start = startInset, top = toolbarHeight)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().height(tipHeight)) {
                            container.updatePreferences { it.copy(dismissedHints = it.dismissedHints + tipPage.name) }
                        }
                    }
                    if (!immersive) NavigationAppearanceSurface(
                        appearance = navigationAppearance,
                        modifier = Modifier.align(Alignment.TopCenter).padding(start = startInset).fillMaxWidth().height(toolbarHeight),
                        shape = RectangleShape,
                        backdrop = navigationBackdrop,
                        page = navigationPage,
                        defaultBackgroundAlpha = 0.76f,
                        clearGlassSurface = true
                    ) {
                        Row(
                            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            key(session.page) {
                                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                    val scorePage = session.page == WorkbenchPage.SCORES
                                    val displayCapo = if (scorePage) document.capo ?: prefs.capo else prefs.capo
                                    val displayTuning = if (scorePage) document.tuning ?: tuning else tuning
                                    if (explorer) {
                                        val symbol = session.chord.displayName()
                                        val title = when {
                                            displayCapo == 0 -> symbol
                                            session.keepCapoShape -> stringResource(R.string.label_same_pitch, symbol)
                                            else -> stringResource(R.string.label_sounding_chord, symbol)
                                        }
                                        val control = stringResource(R.string.label_type_chord)
                                        OptionMenu(title, keyRoots.map { it.displayName() },
                                            Modifier.semantics { contentDescription = "$control $title" }) { index ->
                                            if (!localFile && session.playbackPage == WorkbenchPage.EXPLORER && playing) audio.stop()
                                            session.selectChordRoot(keyRoots[index])
                                        }
                                    } else {
                                        PageActionHost(session.page)
                                    }
                                    val tools: @Composable () -> Unit = {
                                        CapoMenu(displayCapo, session.keepCapoShape.takeIf { explorer },
                                            { session.changeCapoMode(it, displayCapo) }) { capo ->
                                            if (capo != displayCapo) {
                                                if (!localFile) audio.stop()
                                                if (!explorer || !session.keepCapoShape) session.selectedVoicingFrets = null
                                                if (scorePage) {
                                                    editor.onStopSync?.invoke()
                                                    editor.instrument(capo = capo)
                                                } else container.updatePreferences { it.copy(capo = capo) }
                                            }
                                        }
                                        TuningMenu(container, displayTuning) {
                                            if (it == null) customTuning = true else {
                                                if (!localFile) audio.stop()
                                                session.selectedVoicingFrets = null
                                                if (scorePage) {
                                                    editor.onStopSync?.invoke()
                                                    editor.instrument(tuning = it)
                                                } else container.updatePreferences { p -> p.copy(tuningId = it.id) }
                                            }
                                        }
                                    }
                                    if (explorer) tools() else if (!scorePage || usableWidth >= 352.dp) {
                                        var instrument by remember { mutableStateOf(false) }
                                        Box {
                                            WorkbenchIconButton(WorkbenchIcon.Chords, stringResource(R.string.ui_perform)) { instrument = true }
                                            DropdownMenu(instrument, { instrument = false }) {
                                                Column(Modifier.padding(horizontal = 12.dp)) { tools() }
                                            }
                                        }
                                    }
                                }
                            }
                            PageActionHost(session.page, pinned = true)
                            IconButton(
                                onClick = {
                                    if (session.page == WorkbenchPage.SCORES) {
                                        editor.stopPractice?.let { it(); return@IconButton }
                                        editor.onStopSync?.invoke()
                                        audio.setScoreVolume(1f)
                                    }
                                    if (stopCurrentPagePlayback) {
                                        audio.stop()
                                        return@IconButton
                                    }
                                    when (session.page) {
                                        WorkbenchPage.SCORES -> playScoreFromCurrentPosition()
                                        WorkbenchPage.LAB -> {
                                            val labVoicings = session.labAvailableVoicings
                                            if (labVoicings.isNotEmpty()) {
                                                session.playingVoicings = labVoicings
                                                session.playbackPage = WorkbenchPage.LAB
                                                val rhythm = PresetCatalog.getRhythmPattern(prefs.rhythm)
                                                val parts = session.progression.bars.map { it.instruments }
                                                if (parts.size == labVoicings.size && parts.any { it.isNotEmpty() }) {
                                                    audio.startScoreProgression(labVoicings, rhythm, prefs.bpm, prefs.loop, instruments = parts)
                                                } else {
                                                    audio.startProgression(labVoicings, rhythm, prefs.bpm, prefs.loop)
                                                }
                                            }
                                        }
                                        WorkbenchPage.EXPLORER -> {
                                            selectedVoicing?.let { voicing ->
                                                if (session.explorerView == "tab") {
                                                    session.playingVoicings = listOf(voicing)
                                                    session.playbackPage = WorkbenchPage.EXPLORER
                                                    audio.startProgression(
                                                        listOf(voicing),
                                                        PresetCatalog.getRhythmPattern(prefs.rhythm),
                                                        prefs.bpm,
                                                        false
                                                    )
                                                } else {
                                                    if (playing) audio.stop()
                                                    audio.playVoicing(voicing, StrumMode.DOWN)
                                                }
                                            }
                                        }
                                        WorkbenchPage.HARMONY, WorkbenchPage.TRANSPOSE -> {
                                            val targetChord = when (session.page) {
                                                WorkbenchPage.HARMONY -> session.harmonyFocusedChord ?: soundingChord
                                                else -> session.transposeAuditionChord ?: soundingChord
                                            }
                                            val capo = prefs.capo
                                            navigationScope.launch {
                                                val voicing = calculate {
                                                    VoicingGenerator.generate(targetChord, tuning, capo, limit = 1).firstOrNull()
                                                }
                                                voicing?.let {
                                                    if (audio.isPlaying.value) audio.stop()
                                                    audio.playVoicing(it, StrumMode.DOWN)
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.semantics { contentDescription = audioLabel },
                                enabled = audioButtonEnabled
                            ) { WorkbenchGlyph(if (stopCurrentPagePlayback) WorkbenchIcon.Stop else WorkbenchIcon.Play, active = true) }
                            IconButton(onClick = { settings = true }, modifier = Modifier.semantics { contentDescription = settingsLabel }) {
                                WorkbenchGlyph(WorkbenchIcon.Settings)
                            }
                        }
                    }
                }
                if (showLaunchScreen) {
                    WorkbenchLaunchScreen(
                        readyToDismiss = launchReadyToDismiss,
                        onDismissed = { session.launchPreloadDone = true },
                        modifier = Modifier.zIndex(10f)
                    )
                }
            }
        }
        if (localPlayer) HiFiPlayerDialog(container) { localPlayer = false }
        if (settings) SettingsSheet(container, tuning, applyLanguage,
            { customTuning = true }, { backup = true }, { manageLibrary = true }, { reference = it }, { settings = false })
        if (customTuning) CustomTuningDialog(container, tuning) { customTuning = false }
        val protected = container.ready && !container.canWriteLibrary
        var recovery by rememberSaveable(protected) { mutableStateOf(protected) }
        if (protected && (backup || recovery)) {
            StorageRecoveryDialog(container, StoragePart.LIBRARY) {
                backup = false
                recovery = false
            }
        } else if (backup) BackupDialog(container) { backup = false }
        if (manageLibrary) CustomLibraryDialog(container) { manageLibrary = false }
        reference?.let { IntroductionDocument(it, container) { reference = null } }
    }
}

@Composable
private fun CapoMenu(capo: Int, keepShape: Boolean?, onModeChange: (Boolean) -> Unit, onFretChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
            Text(stringResource(R.string.label_capo) + " " + capo)
        }
        DropdownMenu(open, { open = false }) {
            if (keepShape != null) {
                listOf(true to R.string.capo_keep_shape, false to R.string.capo_keep_sounding).forEach { (mode, label) ->
                    val active = mode == keepShape
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = { onModeChange(mode) },
                        modifier = Modifier.semantics { selected = active },
                        trailingIcon = { if (active) WorkbenchGlyph(WorkbenchIcon.Check) }
                    )
                }
                HorizontalDivider()
            }
            for (fret in 0..11) {
                DropdownMenuItem(
                    text = { Text(fret.toString()) },
                    onClick = {
                        open = false
                        onFretChange(fret)
                    },
                    modifier = Modifier.semantics { selected = fret == capo },
                    trailingIcon = { if (fret == capo) WorkbenchGlyph(WorkbenchIcon.Check) }
                )
            }
        }
    }
}
