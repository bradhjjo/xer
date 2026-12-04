package com.jeffarese.rexmobile.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.Target
import kotlin.math.abs
import kotlinx.coroutines.launch

internal data class PaletteCommand(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val keywords: List<String> = emptyList(),
    val run: () -> Unit,
)

private val QUERY_SPACE = Regex("\\s+")
private val WORD_BOUNDARY = Regex("[^\\p{L}\\p{N}]+")

internal fun rankPaletteCommands(commands: List<PaletteCommand>, query: String): List<PaletteCommand> {
    val search = query.trim().lowercase()
    if (search.isEmpty()) return commands
    val terms = search.split(QUERY_SPACE)
    return commands.mapNotNull { command ->
        val title = command.title.lowercase()
        val fields = (listOfNotNull(title, command.subtitle) + command.keywords).map { it.lowercase() }
        val words = fields.flatMap { it.split(WORD_BOUNDARY) }
        val scores = terms.map { term ->
            when {
                fields.any { it.startsWith(term) } -> 0
                words.any { it.startsWith(term) } -> 1
                fields.any { term in it } -> 2
                else -> return@mapNotNull null
            }
        }
        val tier = if (title == search) -1 else scores.max()
        command to (tier * (2 * terms.size + 1) + scores.sum())
    }.sortedBy { it.second }.map { it.first }
}

/** Claims a downward pull only after touch slop, leaving taps and normal scrolling alone. */
internal fun Modifier.pullForPalette(
    canStart: () -> Boolean = { true },
    onProgress: (Float) -> Unit = {},
    onOpen: () -> Unit,
): Modifier = composed {
    val canPull by rememberUpdatedState(canStart)
    val progress by rememberUpdatedState(onProgress)
    val open by rememberUpdatedState(onOpen)
    pointerInput(Unit) {
        val threshold = 64.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type != PointerType.Touch || !canPull()) return@awaitEachGesture
            var pulling = false
            var distance = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        if (pulling) change.consume()
                        if (pulling && distance >= threshold) open()
                        break
                    }
                    val travel = change.position - down.position
                    if (!pulling) {
                        val slop = viewConfiguration.touchSlop
                        if ((abs(travel.x) > slop && abs(travel.x) >= abs(travel.y)) || travel.y < -slop) break
                        if (travel.y <= slop) continue
                        pulling = true
                    }
                    change.consume()
                    distance = travel.y
                    progress((distance / threshold).coerceIn(0f, 1f))
                }
            } finally {
                if (pulling) progress(0f)
            }
        }
    }
}

@Composable
internal fun ScreenCommandPalette(
    shown: Boolean,
    onDismiss: () -> Unit,
    model: AppModel,
    onOpen: (Target) -> Unit,
    onSettings: () -> Unit,
    onNewTab: (HostConnection, String) -> Unit,
    current: Target? = null,
    actions: List<PaletteCommand> = emptyList(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reconnecting by remember { mutableStateOf(false) }
    var sessionHost by remember { mutableStateOf<HostConnection?>(null) }
    // A session to rename or close, kept here so either screen's palette can ask, as Home's session menu does.
    var sessionToRename by remember { mutableStateOf<Triple<HostConnection, String, String>?>(null) }
    var sessionToClose by remember { mutableStateOf<Pair<HostConnection, String>?>(null) }
    val feedback = LocalManagementFeedback.current ?: remember(scope) { ManagementFeedback(scope) }
    val visibility = remember { MutableTransitionState(false) }
    if (shown || visibility.currentState || visibility.targetState) {
        val hosts by model.hostStates.collectOnMain()
        val commands = buildList {
            addAll(actions)
            add(PaletteCommand("settings", "Settings", keywords = listOf("preferences")) { onSettings() })
            if (!reconnecting) add(PaletteCommand("reconnect-hosts", "Reconnect hosts", keywords = listOf("refresh", "retry")) {
                reconnecting = true
                scope.launch {
                    try {
                        val away = refreshHosts(model.connections.value)
                        if (away.isNotEmpty()) {
                            Toast.makeText(context, "Still away: ${away.joinToString(", ")}", Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        reconnecting = false
                    }
                }
            })
            hosts.forEach { (host, state) ->
                val hostLabel = host.config.label
                add(PaletteCommand("new-session/${host.id}", "New session", hostLabel) { sessionHost = host })
                if (state.status != ConnStatus.ONLINE) return@forEach
                for (session in state.sessions) {
                    val sid = session.sessionId
                    val sessionKey = "${host.id}/$sid"
                    val view = state.views[sid]
                    val label = (view?.label ?: session.label).ifBlank { "Session" }
                    val windows = view?.windows.orEmpty()
                    val active = windows.firstOrNull { it.windowId == view?.activeWindowId } ?: windows.firstOrNull()
                    val location = "$label · $hostLabel"
                    add(PaletteCommand("session/$sessionKey", label, "Session · $hostLabel", listOf(hostLabel)) {
                        onOpen(Target(host.id, sid, active?.windowId.orEmpty(), null))
                    })
                    for (window in windows) {
                        val meta = representativeBlock(window, state.blocks)?.let(state.blocks::get)
                        val keywords = listOfNotNull(label, hostLabel, window.label)
                        add(PaletteCommand("tab/$sessionKey/${window.windowId}", windowTitle(window, meta), location, keywords) {
                            onOpen(Target(host.id, sid, window.windowId, null))
                        })
                    }
                    add(PaletteCommand("rename-session/$sessionKey", "Rename session", location, listOf(label, hostLabel, "name")) {
                        sessionToRename = Triple(host, sid, label)
                    })
                    add(PaletteCommand("close-session/$sessionKey", "Close session", location, listOf(label, hostLabel)) {
                        sessionToClose = host to sid
                    })
                    if (host.id != current?.hostId || sid != current.sessionId) {
                        add(PaletteCommand("new-tab/$sessionKey", "New tab", location, listOf(label, hostLabel)) {
                            onNewTab(host, sid)
                        })
                    }
                }
            }
        }
        CommandPalette(commands, shown, visibility, onDismiss)
    }
    sessionHost?.let { host -> NewSessionDialog(host) { sessionHost = null } }
    sessionToRename?.let { (host, sid, label) ->
        RenameDialog("Rename session", label, onDismiss = { sessionToRename = null }) { name ->
            sessionToRename = null
            scope.launch { renameSession(context, host, sid, name) }
        }
    }
    sessionToClose?.let { (host, sid) ->
        CloseManagementDialog("session", host.config.label, onDismiss = { sessionToClose = null }) {
            sessionToClose = null
            feedback.scope.launch { closeSession(context, model, feedback, host, sid) }
        }
    }
}

@Composable
internal fun CommandPalette(
    commands: List<PaletteCommand>,
    shown: Boolean,
    visibility: MutableTransitionState<Boolean>,
    onDismiss: () -> Unit,
) {
    var action by remember { mutableStateOf<(() -> Unit)?>(null) }
    var closing by remember { mutableStateOf(false) }
    SideEffect { visibility.targetState = shown && !closing }
    fun close(run: (() -> Unit)? = null) {
        if (!shown || closing) return
        closing = true
        action = run
    }

    var query by remember { mutableStateOf("") }
    val results = remember(commands, query) { rankPaletteCommands(commands, query) }
    // Overlay and routed surface hand off only after the exit.
    val exited = closing && visibility.isIdle && !visibility.currentState
    LaunchedEffect(exited) {
        if (exited) {
            onDismiss()
            action?.invoke()
        }
    }
    if (exited) return
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
        }
        AnimatedVisibility(
            visibleState = visibility, enter = EnterTransition.None, exit = ExitTransition.None,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().animateEnterExit(
                        enter = fadeIn(tween(Motion.ENTER_MS, easing = FastOutSlowInEasing)),
                        exit = fadeOut(Motion.fade()),
                    ).background(Color.Black.copy(alpha = .32f)).clickable(
                        enabled = shown && !closing, interactionSource = null, indication = null,
                        onClickLabel = "Close command palette", onClick = { close() },
                    ),
                )
                val panelHeight = maxHeight * .8f
                val panelOffset = with(LocalDensity.current) { -10.dp.roundToPx() }
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).animateEnterExit(
                        enter = fadeIn(tween(Motion.ENTER_MS, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(Motion.ENTER_MS, easing = FastOutSlowInEasing)) { panelOffset },
                        exit = fadeOut(Motion.fade()) + slideOutVertically(Motion.fade()) { panelOffset },
                    ).padding(horizontal = 16.dp, vertical = 12.dp)
                        .widthIn(max = 560.dp).fillMaxWidth().heightIn(max = panelHeight),
                    shape = RoundedCornerShape(18.dp),
                    color = Rex.surface,
                    contentColor = Rex.text,
                ) {
                    Column {
                        val focus = remember { FocusRequester() }
                        val focusManager = LocalFocusManager.current
                        val keyboard = LocalSoftwareKeyboardController.current
                        OutlinedTextField(
                            query, { if (!closing) query = it },
                            modifier = Modifier.padding(12.dp).fillMaxWidth().focusRequester(focus),
                            placeholder = { Text("Search commands and places") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Rex.text, unfocusedTextColor = Rex.text, cursorColor = Rex.accent,
                                focusedBorderColor = Rex.accent, unfocusedBorderColor = Rex.divider,
                                focusedLeadingIconColor = Rex.textDim, unfocusedLeadingIconColor = Rex.textDim,
                                focusedPlaceholderColor = Rex.textDim, unfocusedPlaceholderColor = Rex.textDim,
                            ),
                        )
                        LaunchedEffect(closing) {
                            // This search owns a separate dialog window until the exit finishes.
                            if (closing) {
                                keyboard?.hide()
                                focusManager.clearFocus(force = true)
                            } else {
                                focus.requestFocus()
                                keyboard?.show()
                            }
                        }
                        AnimatedContent(
                            results, Modifier.weight(1f, fill = false), contentKey = { it.isEmpty() },
                            transitionSpec = { Motion.crossFade() }, label = "palette results",
                        ) { matches ->
                            if (matches.isEmpty()) {
                                Text("No matches", color = Rex.textDim, modifier = Modifier.padding(16.dp))
                            } else {
                                LazyColumn(Modifier.animateContentSize(Motion.size()).padding(bottom = 8.dp)) {
                                    items(matches, key = { it.id }) { command ->
                                        Column(
                                            Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())
                                                .fillMaxWidth().heightIn(min = 48.dp)
                                                .clickable(enabled = shown && !closing && results.isNotEmpty(), role = Role.Button) {
                                                    close(command.run)
                                                }.padding(horizontal = 16.dp, vertical = 10.dp),
                                        ) {
                                            TitleText(command.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            command.subtitle?.let {
                                                TitleText(it, color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
