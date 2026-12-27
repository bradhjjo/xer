package com.jeffarese.rexmobile.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jeffarese.rexmobile.BuildConfig
import com.jeffarese.rexmobile.R
import com.jeffarese.rexmobile.model.Release
import com.jeffarese.rexmobile.model.UpdateState
import com.jeffarese.rexmobile.model.Updater
import com.jeffarese.rexmobile.model.releaseNoteLines

/** Install the downloaded update, first sending the user to let xer install apps if Android doesn't yet. */
fun startInstall(updater: Updater, context: Context) {
    if (updater.canInstall()) updater.install()
    else runCatching { context.startActivity(updater.permissionIntent()) }
}

/** Whether Home has something to say about updates, for the dot on its Settings button. */
@Composable
fun updatePending(updater: Updater): Boolean {
    val state by updater.state.collectOnMain()
    return state is UpdateState.Ready || state is UpdateState.Available
}

/**
 * Home's card for a new version on its way, ready to install or installing, or for the version
 * just installed. It is laid out like an agent's card under its group's name: xer's mark with a
 * dot in the colour of where the update is, the version, its first note, and the version you have.
 * Tapping it opens [UpdateSheet] through [onOpen]; it takes no room when there is nothing to say,
 * or the user put the version off.
 */
@Composable
fun UpdateCard(updater: Updater, onOpen: () -> Unit) {
    val state by updater.state.collectOnMain()
    val justUpdated by updater.justUpdated.collectOnMain()
    val snoozed by updater.snoozed.collectOnMain()
    val pending = (state as? UpdateState.WithRelease)?.takeIf { it.release.version != snoozed }
    val live = updatePayload(pending, justUpdated)
    val retained = retainUpdate(live)
    AnimatedVisibility(
        live != null,
        enter = expandVertically(Motion.size()) + fadeIn(tween(Motion.ENTER_MS)),
        exit = shrinkVertically(Motion.size()) + fadeOut(Motion.fade()),
    ) {
        if (retained != null) {
            Column {
                val color by animateColorAsState(retained.color, Motion.fade())
                AnimatedContent(
                    retained.pending == null,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
                    transitionSpec = { Motion.crossFade() }, label = "Update heading",
                ) { installed ->
                    Text(if (installed) "Updated" else "Update", color = color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                AnimatedContent(
                    retained,
                    modifier = Modifier.padding(start = HOME_SIDE, end = HOME_SIDE, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(Rex.surface).clickable(enabled = live != null, onClick = onOpen)
                        .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                    contentKey = { it.step }, transitionSpec = { Motion.crossFade() }, label = "Update card",
                ) { shown ->
                    UpdateCardBody(updater, shown, active = live?.step == shown.step)
                }
            }
        }
    }
}

private data class UpdatePayload(val release: Release, val pending: UpdateState.WithRelease?) {
    val error get() = (pending as? UpdateState.Ready)?.error ?: (pending as? UpdateState.Available)?.error
    val step get() = pending?.let { it::class } to (error != null)
    val color get() = when {
        error != null -> Rex.error
        pending == null -> Rex.done
        pending is UpdateState.Downloading || pending is UpdateState.Installing -> Rex.working
        else -> Rex.accent
    }
}

private fun updatePayload(pending: UpdateState.WithRelease?, installed: Release?): UpdatePayload? =
    (pending?.release ?: installed)?.let { UpdatePayload(it, pending) }

@Composable
private fun retainUpdate(live: UpdatePayload?): UpdatePayload? {
    // Keep the last frame until the card or sheet is done leaving.
    var last by remember { mutableStateOf(live) }
    SideEffect { if (live != null) last = live }
    return live ?: last
}

@Composable
private fun UpdateCardBody(updater: Updater, shown: UpdatePayload, active: Boolean) {
    val (release, s) = shown
    val error = shown.error
    val color = shown.color
    val context = LocalContext.current
    Column(if (active) Modifier else Modifier.semantics { invisibleToUser() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // xer's own tile, as a program has its own, with the dot an agent's card has.
            Box {
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(Rex.surfaceHigh),
                    contentAlignment = Alignment.Center,
                ) { Image(painterResource(R.drawable.xer_mark), contentDescription = null, modifier = Modifier.size(21.dp)) }
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(11.dp)
                        .background(Rex.surface, CircleShape).padding(2.dp).background(color, CircleShape),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val firstNote = remember(release) { releaseNoteLines(release.notes).firstOrNull()?.text }
                val title = when (s) {
                    null -> "Updated to ${release.version}"
                    is UpdateState.Available, is UpdateState.Ready -> "xer ${release.version}"
                    is UpdateState.Downloading -> "Downloading xer ${release.version}"
                    is UpdateState.Installing -> "Updating to ${release.version}"
                }
                Text(title, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s is UpdateState.Downloading) {
                    Row {
                        RollingNumber((s.progress * 100).toInt(), Rex.textDim, 13.sp)
                        Text("% of ${size(context, release) ?: "the update"}", color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val detail = when (s) {
                        is UpdateState.Installing -> "xer closes and is back in a moment"
                        else -> error ?: firstNote ?: "See what's new"
                    }
                    Text(detail, color = if (error != null) Rex.error else Rex.textDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val source = if (s == null) "Tap to see what's new"
                else listOfNotNull("You have ${updater.currentVersion}", size(context, release).takeIf { s !is UpdateState.Downloading })
                    .joinToString(" · ")
                Text(source, color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            when (s) {
                null -> Icon(
                    Icons.Outlined.Close, "Dismiss", tint = Rex.textFaint,
                    modifier = Modifier.clip(CircleShape).clickable(enabled = active, onClick = updater::dismissWhatsNew).padding(4.dp).size(18.dp),
                )
                is UpdateState.Available -> Pill(if (error != null) "Retry" else "Download", color, active) { updater.download(release) }
                is UpdateState.Ready -> Pill(if (error != null) "Retry" else "Update", color, active) { startInstall(updater, context) }
                is UpdateState.Downloading, is UpdateState.Installing -> WorkingDots(color = color)
            }
        }
        if (s is UpdateState.Downloading) {
            LinearProgressIndicator(
                progress = { s.progress }, color = color, trackColor = Rex.surfaceHigh, strokeCap = StrokeCap.Round,
                modifier = Modifier.padding(start = 38.dp, top = 8.dp).fillMaxWidth().height(3.dp),
            )
        }
    }
}

/** The card's action, tinted like the board's "Needs you" badge rather than a button of its own. */
@Composable
private fun Pill(text: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) { Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

/**
 * A new version's notes, with what to do about it: download, install, or wait. For the version
 * just installed, its notes alone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(updater: Updater, onDismiss: () -> Unit) {
    val state by updater.state.collectOnMain()
    val justUpdated by updater.justUpdated.collectOnMain()
    // Read again on each return, as from Android's settings, where the user may have just allowed it.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val canInstall = remember(resumed, state::class) { updater.canInstall() }
    val byItself = remember(resumed, state::class) { updater.installsByItself }
    val live = updatePayload(state as? UpdateState.WithRelease, justUpdated)
    var closing by remember { mutableStateOf(live == null) }
    SideEffect { if (live == null) closing = true }
    val retained = retainUpdate(live.takeUnless { closing })
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(closing) {
        if (closing) {
            if (retained != null) sheetState.hide()
            dismiss()
        }
    }
    if (retained == null) return
    ModalBottomSheet(
        onDismissRequest = { closing = true },
        sheetState = sheetState,
        containerColor = Rex.surface, contentColor = Rex.text,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            AnimatedContent(
                retained.release to (retained.pending == null), contentKey = { (release, installed) -> release.version to installed },
                transitionSpec = { Motion.crossFade() }, label = "Release notes",
            ) { (release, installed) -> UpdateNotes(release, installed) }
            Spacer(Modifier.height(18.dp))

            val actions = SheetActions(retained, canInstall, byItself)
            AnimatedContent(actions, contentKey = { it.key }, transitionSpec = { Motion.crossFade() }, label = "Update actions") { shown ->
                UpdateActions(updater, shown, enabled = !closing && shown.key == actions.key, onClose = { closing = true })
            }
        }
    }
}

@Composable
private fun UpdateNotes(release: Release, installed: Boolean) {
    val context = LocalContext.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.xer_mark), contentDescription = null, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (installed) "Updated to ${release.version}" else "xer ${release.version}",
                    style = MaterialTheme.typography.titleLarge, color = Rex.text,
                )
                val sub = if (installed) "What this version brings"
                else listOfNotNull("You have ${BuildConfig.VERSION_NAME}", size(context, release)).joinToString(" · ")
                Text(sub, color = Rex.textDim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        val lines = remember(release) { releaseNoteLines(release.notes) }
        Column(
            Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).background(Rex.bg)
                .verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (lines.isEmpty()) Text("No notes for this version.", color = Rex.textDim, fontSize = 14.sp)
            lines.forEach { line ->
                Row {
                    if (line.item) Text("•", color = Rex.accent, fontSize = 14.sp, modifier = Modifier.width(16.dp))
                    Text(
                        line.text, color = if (line.item) Rex.text else Rex.textDim, fontSize = 14.sp,
                        fontWeight = if (line.item) FontWeight.Normal else FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private data class SheetActions(val payload: UpdatePayload, val canInstall: Boolean, val byItself: Boolean) {
    val key get() = payload.step to (payload.pending is UpdateState.Ready && canInstall)
}

@Composable
private fun UpdateActions(updater: Updater, actions: SheetActions, enabled: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val (payload, canInstall, byItself) = actions
    val (release, pending) = payload
    val accent = ButtonDefaults.buttonColors(
        containerColor = Rex.accent, contentColor = Rex.onAccent,
        disabledContainerColor = Rex.accent, disabledContentColor = Rex.onAccent,
    )
    val wide = Modifier.fillMaxWidth().height(48.dp)
    Column(if (enabled) Modifier else Modifier.semantics { invisibleToUser() }) {
        when (pending) {
            null -> Button(onClick = { onClose(); updater.dismissWhatsNew() }, enabled = enabled, colors = accent, modifier = wide) { Text("Got it") }
            is UpdateState.Available -> {
                pending.error?.let { Problem(it) }
                Button(onClick = { updater.download(release) }, enabled = enabled, colors = accent, modifier = wide) {
                    Text(listOfNotNull("Download", size(context, release)).joinToString(" · "))
                }
            }
            is UpdateState.Downloading -> Progress("Downloading… ", pending.progress, percent = (pending.progress * 100).toInt())
            is UpdateState.Ready -> {
                pending.error?.let { Problem(it) }
                if (!canInstall) Hint("Android asks once to let xer install its own updates.")
                Button(onClick = { startInstall(updater, context) }, enabled = enabled, colors = accent, modifier = wide) {
                    Text(if (canInstall) "Update now" else "Allow and update")
                }
                Spacer(Modifier.height(8.dp))
                Hint(
                    "xer closes to update and is back in a few seconds" +
                        (if (byItself) ", or updates itself once you've been away a little while" else "") +
                        ". Your sessions keep running on the server.",
                )
            }
            is UpdateState.Installing -> Progress("Installing… Android may ask you to confirm.", null)
        }
        if (pending != null && pending !is UpdateState.Installing) {
            TextButton(
                onClick = { onClose(); updater.snooze(release) }, enabled = enabled,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Later", color = Rex.textDim) }
        }
    }
}

@Composable
private fun Progress(label: String, progress: Float?, percent: Int? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
        Row {
            Text(label, color = Rex.textDim, fontSize = 13.sp)
            if (percent != null) {
                RollingNumber(percent, Rex.textDim, 13.sp)
                Text("%", color = Rex.textDim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        val modifier = Modifier.fillMaxWidth().height(4.dp)
        if (progress != null) LinearProgressIndicator(progress = { progress }, color = Rex.accent, trackColor = Rex.surfaceHigh, strokeCap = StrokeCap.Round, modifier = modifier)
        else LinearProgressIndicator(color = Rex.accent, trackColor = Rex.surfaceHigh, strokeCap = StrokeCap.Round, modifier = modifier)
    }
}

/**
 * A number whose digits roll up as it counts, like an odometer: a digit that changes slides out of its window above
 * as the next slides in from below, and the others stay still. A digit the number gains, as 99 becomes 100, rolls in
 * from an empty place too, rather than showing up before the others have turned. Its figures are all one width, so
 * the number keeps its place as it counts.
 */
@Composable
private fun RollingNumber(value: Int, color: Color, fontSize: TextUnit, places: Int = 3) {
    val digits = value.toString()
    Row {
        // From the left: the places the number doesn't fill yet are empty, so its next digit has somewhere to roll in.
        for (place in maxOf(places, digits.length) downTo 1) {
            AnimatedContent(
                digits.getOrNull(digits.length - place),
                transitionSpec = {
                    (slideInVertically(tween(220)) { it } + fadeIn(tween(220))) togetherWith
                        (slideOutVertically(tween(220)) { -it } + fadeOut(tween(160))) using SizeTransform(clip = true)
                },
                label = "digit",
            ) { d -> if (d != null) Text("$d", color = color, fontSize = fontSize, style = TextStyle(fontFeatureSettings = "tnum")) }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
}

@Composable
private fun Problem(text: String) {
    Text(text, color = Rex.error, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
}

private fun size(context: Context, release: Release): String? =
    release.size.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
