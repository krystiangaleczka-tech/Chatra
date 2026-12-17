package app.chatra.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.createSavedStateHandle
import app.chatra.ui.search.SearchScreen
import app.chatra.ui.search.SearchViewModel
import app.chatra.ui.newmessage.NewMessageScreen
import app.chatra.ui.newmessage.NewMessageViewModel
import app.chatra.ui.appearance.AppearanceScreen
import app.chatra.ui.common.TextAction
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.LocalReduceTransparency
import app.chatra.core.designsystem.component.ProvideBackdrop
import app.chatra.core.designsystem.glass.backdropSource
import app.chatra.core.designsystem.glass.rememberBackdrop
import app.chatra.core.designsystem.theme.ChatraType
import app.chatra.di.AppContainer
import app.chatra.navigation.Navigator
import app.chatra.navigation.Route
import app.chatra.navigation.Tab
import app.chatra.ui.common.LocalAvatarTones
import app.chatra.ui.common.LocalClock
import app.chatra.ui.common.MainDock
import app.chatra.ui.conversation.ConversationScreen
import app.chatra.ui.conversation.ConversationViewModel
import app.chatra.ui.extras.ExtrasSheet
import app.chatra.ui.schedule.ScheduleSheet
import app.chatra.ui.scheduled.ScheduledScreen
import app.chatra.ui.scheduled.ScheduledViewModel
import app.chatra.ui.inbox.InboxScreen
import app.chatra.ui.inbox.InboxViewModel
import app.chatra.ui.start.StartScreen
import app.chatra.ui.start.StartViewModel
import app.chatra.ui.settings.*
import app.chatra.core.model.SettingsEntry
import app.chatra.core.model.ObservableSmsRoleGate
import app.chatra.platform.ActivityPlatform
import app.chatra.ui.common.ChoiceDialog
import kotlinx.coroutines.flow.first
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

val LocalContainer = androidx.compose.runtime.staticCompositionLocalOf<AppContainer> { error("container") }

/** [forceMatte]: demo/QA — panele matowe bez rozmycia, do porównania kosztu szkła (CH003). */
@Composable
fun ChatraApp(container: AppContainer, initial: Navigator?, onExit: () -> Unit, forceMatte: Boolean = false) {
    val navigator = rememberSaveable(saver = Navigator.Saver) { initial ?: Navigator(Tab.Conversations, startStack(container)) }
    val globalAppearance by container.appearance.value.collectAsStateWithLifecycle()
    val overridesFlow = remember(container) { container.conversationAppearance?.value ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap()) }
    val overrides by overridesFlow.collectAsStateWithLifecycle()
    val pro = container.billing?.state?.collectAsStateWithLifecycle()?.value?.entitled == true
    val threadId = when (val screen = navigator.screen) {
        is Route.Conversation -> screen.id
        is Route.ConversationDetails -> screen.id
        is Route.ThreadAppearance -> screen.id
        is Route.Gallery -> screen.id
        is Route.MediaPreview -> screen.id
        else -> null
    }
    val threadAppearance = threadId?.let { overrides[it.value] }
    val appearance = app.chatra.core.model.resolveAppearance(globalAppearance, threadAppearance, proAllowed = pro)
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // Czytane w chwili cofnięcia, nie w kompozycji — inaczej korzeń przebudowuje się w każdej klatce animacji IME.
    val chrome = LocalChrome.current
    val observableRole = container.smsRole as? ObservableSmsRoleGate
    val roleState = remember(container) { observableRole?.held ?: kotlinx.coroutines.flow.MutableStateFlow(true) }
    val held by roleState.collectAsStateWithLifecycle()
    val platform = container.platform as? ActivityPlatform
    val incomingState = remember(container) { platform?.incomingDraftId ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }
    val incoming by incomingState.collectAsStateWithLifecycle()
    val conversationState = remember(container) { platform?.incomingConversationId ?: kotlinx.coroutines.flow.MutableStateFlow(null) }
    val incomingConversation by conversationState.collectAsStateWithLifecycle()
    val scheduledRouteState = remember(container) { platform?.incomingScheduled ?: kotlinx.coroutines.flow.MutableStateFlow(false) }
    val incomingScheduled by scheduledRouteState.collectAsStateWithLifecycle()
    LaunchedEffect(held, incoming, incomingConversation, incomingScheduled, navigator.screen) {
        if (!container.isDemo && !held && navigator.screen !in listOf(Route.Start, Route.Help, Route.Privacy, Route.DesignCatalog)) {
            navigator.select(Tab.Conversations)
            navigator.resetTo(Route.Start)
        } else if (held && incomingScheduled && platform != null) {
            navigator.select(Tab.Scheduled)
            platform.acknowledgeScheduled()
        } else if (held && incomingConversation != null && platform != null) {
            navigator.select(Tab.Conversations)
            navigator.resetTo(Route.Inbox, Route.Conversation(incomingConversation!!))
            platform.acknowledgeConversation(incomingConversation!!)
        } else if (held && incoming != null && platform != null && navigator.screen != Route.Start) {
            navigator.push(Route.NewMessage(externalId = incoming))
            platform.acknowledgeCompose(incoming!!)
        }
    }
    // Back: najpierw IME, potem arkusz, potem ekran (specyfikacja 5).
    BackHandler {
        val imeVisible = chrome.ime > 0.dp
        focus.clearFocus()
        keyboard?.hide()
        if (!imeVisible && !navigator.back()) onExit()
    }
    val dark = appearance.mode == app.chatra.core.model.ThemeMode.Dark ||
        (appearance.mode == app.chatra.core.model.ThemeMode.Auto && androidx.compose.foundation.isSystemInDarkTheme())
    val tokens = app.chatra.core.designsystem.theme.AppearanceTokens(
        dark = dark, contrast = appearance.increaseContrast || appearance.composition == app.chatra.core.model.Composition.Contrast,
        matte = appearance.reduceTransparency || appearance.increaseContrast || appearance.composition == app.chatra.core.model.Composition.Contrast,
        composition = appearance.composition.name, compact = appearance.density == app.chatra.core.model.Density.Compact,
        customAccent = threadAppearance?.accent?.let { androidx.compose.ui.graphics.Color(it.argb) },
    )
    val activityContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.SideEffect {
        (activityContext as? androidx.activity.ComponentActivity)?.let { activity ->
            androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val popover = remember { app.chatra.ui.common.PopoverState() }
    // Soczewka docka nad przejściami ekranów: każda karta ma własny dock, a soczewka ma przejechać płynnie.
    val dockLens = app.chatra.core.designsystem.component.rememberDockLens(navigator.tab.ordinal)
    CompositionLocalProvider(
        app.chatra.core.designsystem.component.LocalDockLens provides dockLens,
        app.chatra.ui.common.LocalPopover provides popover,
        app.chatra.core.designsystem.theme.LocalAppearanceTokens provides tokens,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
            androidx.compose.ui.platform.LocalDensity.current.density,
            if (container.referenceFrame) 1f else androidx.compose.ui.platform.LocalDensity.current.fontScale * appearance.textScale,
        ),
        app.chatra.ui.appearance.LocalConversationStyle provides threadAppearance,
        LocalContainer provides container,
        LocalClock provides container.clock,
        LocalAvatarTones provides container::avatarTone,
        LocalReduceTransparency provides (appearance.reduceTransparency || forceMatte),
        app.chatra.core.designsystem.glass.LocalLiquidGlass provides appearance.liquid.takeIf { it.enabled }?.let {
            app.chatra.core.designsystem.glass.LiquidGlass(it.opacity, it.refraction, it.blur, it.dispersion, it.simple)
        },
    ) {
        val screenBackdrop = rememberBackdrop()
        val listStates = remember { mutableMapOf<Tab, LazyListState>() }
        val savedScreens = rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().backdropSource(screenBackdrop).then(
                if (navigator.sheet != null) Modifier.clearAndSetSemantics {} else Modifier,
            )) {
                val reference = container.referenceFrame
                val key = ScreenKey(navigator.tab, navigator.screen, navigator.stack.count { it !is Route.Sheet })
                AnimatedContent(
                    key, Modifier.fillMaxSize(),
                    transitionSpec = { screenTransition(reference) },
                    contentKey = { it.tab.name + "/" + it.route },
                    label = "screen",
                ) { target ->
                    savedScreens.SaveableStateProvider(target.route.toString()) { Screen(target.route, navigator, listStates) }
                }
            }
            AnimatedVisibility(navigator.sheet != null, enter = fadeIn(tween(240)), exit = fadeOut(tween(220))) {
                Box(Modifier.fillMaxSize().background(Backgrounds.SheetScrim)
                    .clickable(interactionSource = null, indication = null) {}
                    .clearAndSetSemantics {})
            }
            AnimatedContent(
                navigator.sheet, Modifier.fillMaxSize(),
                transitionSpec = { sheetTransition(container.referenceFrame) },
                contentKey = { it?.toString() },
                label = "sheet",
            ) { sheet ->
                if (sheet != null) ProvideBackdrop(screenBackdrop) {
                    Box(Modifier.fillMaxSize().semantics { paneTitle = when (sheet) {
                        is Route.NewMessage -> "Nowa wiadomość"
                        is Route.Extras -> "Dodatki"
                        is Route.Schedule -> "Zaplanuj wysyłkę"
                    } }) { Sheet(sheet, navigator) }
                }
            }
            ProvideBackdrop(screenBackdrop) { app.chatra.ui.common.PopoverHost(popover) }
        }
    }
}

/** Start pojawia się, dopóki nie ma roli SMS (wariant full); demo zaczyna od Skrzynki (S01: `--es screen S01`). */
private fun startStack(container: AppContainer): List<Route> =
    if (container.isDemo || container.smsRole.isHeld()) listOf(Route.Inbox) else listOf(Route.Start)

@Composable
private fun Screen(route: Route, navigator: Navigator, listStates: MutableMap<Tab, LazyListState>) {
    val c = LocalContainer.current
    val dock = MainDock(navigator.tab, navigator::select) { navigator.push(Route.NewMessage()) }
    val scope = rememberCoroutineScope()
    val popover = app.chatra.ui.common.LocalPopover.current
    var confirmAllRead by remember { mutableStateOf(0) }
    when (route) {
        Route.Start -> {
            val model = viewModel { StartViewModel(c.smsRole) }
            // Po nadaniu roli Start nie zostaje pod Skrzynką.
            StartScreen(model, { navigator.resetTo(Route.Inbox) }, { navigator.push(Route.Privacy) }, { navigator.push(Route.Help) })
        }
        Route.Inbox -> {
            val model = viewModel { InboxViewModel(c.conversations) }
            val list = listStates.getOrPut(Tab.Conversations) { rememberLazyListState() }
            InboxScreen(model, list, { navigator.push(Route.Conversation(it)) }, { navigator.push(Route.Search()) }, { anchor ->
                popover.show(anchor, listOf(
                    // CH070: masowe oznaczenie powyżej progu wymaga potwierdzenia z liczbą rozmów.
                    app.chatra.ui.common.PopoverItem("Oznacz wszystkie jako przeczytane") {
                        scope.launch {
                            val unread = runCatching { c.conversations.inbox().first().count { it.isUnread && !it.trashed && !it.blocked } }.getOrDefault(0)
                            if (unread > MarkAllReadConfirmThreshold) confirmAllRead = unread else runCatching { c.conversations.markAllRead() }
                        }
                    },
                    app.chatra.ui.common.PopoverItem("Ustawienia") { navigator.select(Tab.Settings) },
                    app.chatra.ui.common.PopoverItem("Pomoc") { navigator.push(Route.Help) },
                    app.chatra.ui.common.PopoverItem("Projekty uzupełniające") { navigator.push(Route.DesignCatalog) },
                ))
            }, dock,
                onDetails = { navigator.push(Route.ConversationDetails(it)) })
        }
        is Route.Conversation -> {
            val model = conversationModel(c, route.id)
            var simPicker by remember { mutableStateOf(false) }
            val state by model.state.collectAsStateWithLifecycle()
            ConversationScreen(model, { navigator.back() }, { navigator.push(Route.ConversationDetails(route.id)) }, { navigator.push(Route.Extras(route.id)) }, { simPicker = true }, target = route.message, onMedia = { navigator.push(Route.MediaPreview(route.id, it)) })
            if (simPicker) app.chatra.ui.common.SimPicker(state.sims, (state.sim as? app.chatra.core.model.SimChoice.Ready)?.sim?.id, model::selectSim, { simPicker = false })
        }
        is Route.ConversationDetails -> app.chatra.ui.conversation.ConversationDetailsScreen(
            conversationModel(c, route.id),
            onBack = { navigator.back() },
            onSearch = { navigator.push(Route.Search(conversation = route.id)) },
            onSchedule = { navigator.push(Route.Schedule(route.id)) },
            onTrashed = { navigator.select(Tab.Conversations); navigator.resetTo(Route.Inbox) },
            onGallery = { navigator.push(Route.Gallery(route.id)) },
            onAppearance = { navigator.push(Route.ThreadAppearance(route.id)) },
        )
        is Route.ThreadAppearance -> app.chatra.ui.appearance.ThreadAppearanceScreen(route.id) { navigator.back() }
        is Route.Gallery -> {
            val gallery = c.gallery
            if (gallery == null) Placeholder("Galeria jest niedostępna.") else {
                val access = galleryAccess(c)
                val model = viewModel(key = "gallery-${route.id.value}") {
                    app.chatra.ui.gallery.GalleryViewModel(createSavedStateHandle(), route.id, gallery, access)
                }
                app.chatra.ui.gallery.GalleryScreen(model, { navigator.back() }) { navigator.push(Route.MediaPreview(route.id, it)) }
            }
        }
        is Route.MediaPreview -> c.gallery?.let { gallery ->
            app.chatra.ui.gallery.MediaPreviewScreen(route.id, route.attachment, gallery, galleryAccess(c), { navigator.back() }) {
                navigator.push(Route.Conversation(route.id, it))
            }
        }
        Route.Scheduled -> {
            val model = viewModel { ScheduledViewModel(c.schedules, c.sims, c.clock) }
            val list = listStates.getOrPut(Tab.Scheduled) { rememberLazyListState() }
            ScheduledScreen(model, c.exactAlarms, list, { navigator.push(Route.Conversation(it)) }, dock)
        }
        is Route.Search -> {
            val model = viewModel(key = "search-${route.conversation?.value.orEmpty()}") {
                SearchViewModel(createSavedStateHandle(), c.search, route.initialQuery, route.initialFilter, route.conversation,
                    conversations = c.conversations.inbox(), contacts = c.contacts.suggestions())
            }
            SearchScreen(model, { navigator.back() }, { navigator.push(Route.Conversation(it.conversationId, it.ref)) }) { person ->
                // Kontakt bez rozmowy: ta sama droga co „Nowa wiadomość” (istniejący albo nowy wątek dla numeru).
                person.conversation?.let { navigator.push(Route.Conversation(it.id)) }
                    ?: person.contact?.let { contact -> scope.launch { runCatching { c.conversations.conversationFor(listOf(contact.address)) }.onSuccess { navigator.push(Route.Conversation(it)) } } }
            }
        }
        Route.Appearance -> AppearanceScreen(c.appearance, onPro = { navigator.push(Route.SettingsDetail(Route.SettingsDetail.Kind.Pro)) }) { navigator.back() }
        Route.Settings -> SettingsScreen({ action ->
            when (action) {
                SettingsEntry.Appearance -> navigator.push(Route.Appearance)
                SettingsEntry.Privacy -> navigator.push(Route.Privacy)
                SettingsEntry.Counter -> Unit
                else -> navigator.push(Route.SettingsDetail(Route.SettingsDetail.Kind.valueOf(action.name)))
            }
        }, dock, onHelp = { navigator.push(Route.Help) })
        is Route.SettingsDetail -> SettingsDetailScreen(route.kind, { navigator.back() }, { navigator.select(Tab.Conversations) })
        Route.Privacy -> PrivacyScreen { navigator.back() }
        Route.Help -> HelpScreen({ navigator.back() }, { navigator.push(Route.Privacy) }, { navigator.push(Route.DesignCatalog) })
        Route.DesignCatalog -> DesignCatalogScreen { navigator.back() }
        else -> Placeholder(route.toString())
    }
    if (confirmAllRead > 0) ChoiceDialog("Oznaczyć $confirmAllRead rozmów jako przeczytane? Nieprzeczytane wiadomości nie zostaną otwarte.", listOf("Oznacz wszystkie"), {
        scope.launch { runCatching { c.conversations.markAllRead() } }
    }, { confirmAllRead = 0 })
}

/** Do trzech rozmów oznaczamy od razu; większa liczba to decyzja, którą łatwo podjąć przypadkiem. */
internal const val MarkAllReadConfirmThreshold = 3

@Composable
private fun Sheet(sheet: Route.Sheet, navigator: Navigator) {
    val c = LocalContainer.current
    when (sheet) {
        is Route.Extras -> {
            val model = conversationModel(c, sheet.id)
            // Zaplanuj nad Dodatkami: „Wróć” w S05 wraca do Dodatków (wzorzec), Back systemowy tak samo.
            if (c.isDemo) ExtrasSheet(model, navigator::popSheets) { navigator.push(Route.Schedule(sheet.id)) }
            else app.chatra.ui.extras.MediaExtrasSheet(model, navigator::popSheets) { navigator.push(Route.Schedule(sheet.id)) }
        }
        is Route.Schedule -> {
            val model = conversationModel(c, sheet.id)
            ScheduleSheet(model, if (sheet.preset) c.schedulePreset else null, c.exactAlarms, onBack = { navigator.back() }) {
                navigator.popSheets()
                navigator.select(Tab.Scheduled)
            }
        }
        is Route.NewMessage -> {
            val model = viewModel(key = "new-message${sheet.externalId?.let { "-$it" }.orEmpty()}") { NewMessageViewModel(createSavedStateHandle(), c, if (sheet.preset) c.newMessagePreset else emptyList(), sheet.externalId?.let(c::externalDraft)) }
            NewMessageScreen(model, navigator::popSheets) { id -> navigator.popSheets(); navigator.push(Route.Conversation(id)) }
        }
    }
}

/** Rozmowa i jej arkusze dzielą jeden ViewModel (szkic, SIM, zdjęcia). */
@Composable
private fun conversationModel(c: AppContainer, id: app.chatra.core.model.ConversationId) = viewModel(key = "conv-${id.value}") {
    ConversationViewModel(id, c.conversations, c.drafts, c.sims, c.sendQueue, c.schedules, c.sending.value, c.clock, c.smsText, c.mmsAvailable, c.sendAccess, c.draftWriteScope)
}

@Composable
private fun galleryAccess(container: AppContainer): kotlinx.coroutines.flow.Flow<Boolean> {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return remember(container, context) {
        val changes = container.platform?.changes ?: kotlinx.coroutines.flow.MutableStateFlow(0)
        changes.map {
            container.isDemo || container.smsRole.isHeld() && androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.READ_SMS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
}

@Composable
internal fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BasicText(name, style = ChatraType.Body) }
}


/** Klucz ekranu dla przejść: kierunek wynika z głębokości stosu, zmiana karty to przenikanie. */
private data class ScreenKey(val tab: Tab, val route: Route, val depth: Int)

private val PushEasing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)

/** Przejścia jak w iOS: nowy ekran wjeżdża z prawej, poprzedni cofa się o ćwierć i przygasa; powrót odwrotnie. */
private fun AnimatedContentTransitionScope<ScreenKey>.screenTransition(reference: Boolean): ContentTransform {
    if (reference) return EnterTransition.None togetherWith ExitTransition.None
    val from = initialState
    val to = targetState
    val slide = tween<IntOffset>(360, easing = PushEasing)
    val fade = tween<Float>(360, easing = PushEasing)
    return when {
        from.tab != to.tab -> fadeIn(tween(220, delayMillis = 40)) togetherWith fadeOut(tween(160))
        // Podgląd zdjęć jest jak okno modalne: otwiera się powiększeniem z przenikaniem, a po zamknięciu
        // (także gestem w dół, gdy zdjęcie już odjechało) poprzedni ekran tylko się pojawia, bez wjazdu z boku.
        to.route is Route.MediaPreview && to.depth > from.depth ->
            (fadeIn(tween(220)) + scaleIn(tween(260, easing = PushEasing), initialScale = 0.94f)) togetherWith fadeOut(tween(200))
        from.route is Route.MediaPreview && to.depth < from.depth ->
            (fadeIn(tween(180)) togetherWith fadeOut(tween(140))).apply { targetContentZIndex = -1f }
        to.depth > from.depth -> slideInHorizontally(slide) { it } togetherWith (slideOutHorizontally(slide) { -it / 4 } + fadeOut(fade, targetAlpha = 0.55f))
        to.depth < from.depth -> ((slideInHorizontally(slide) { -it / 4 } + fadeIn(fade, initialAlpha = 0.55f)) togetherWith slideOutHorizontally(slide) { it })
            .apply { targetContentZIndex = -1f }
        else -> fadeIn(tween(220)) togetherWith fadeOut(tween(160))
    }.using(SizeTransform(clip = false) { _, _ -> snap() })
}

/** Arkusze wysuwają się od dołu; zmiana arkusza (Dodatki → Zaplanuj) to krótkie przenikanie. */
private fun AnimatedContentTransitionScope<Route.Sheet?>.sheetTransition(reference: Boolean): ContentTransform {
    if (reference) return EnterTransition.None togetherWith ExitTransition.None
    val slide = tween<IntOffset>(380, easing = PushEasing)
    return when {
        initialState == null -> slideInVertically(slide) { it } togetherWith ExitTransition.None
        targetState == null -> EnterTransition.None togetherWith (slideOutVertically(tween(280, easing = FastOutLinearInEasing)) { it } + fadeOut(tween(280)))
        else -> fadeIn(tween(220)) togetherWith fadeOut(tween(160))
    }.using(SizeTransform(clip = false) { _, _ -> snap() })
}
