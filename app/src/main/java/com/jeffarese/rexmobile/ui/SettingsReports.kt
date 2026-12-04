package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the app is built from, with each one's license. */
private val NOTICES = listOf(
    "D2Coding" to "Copyright 2015 NAVER Corporation. SIL Open Font License 1.1, below.",
    "Jetendard" to "Copyright 2026 Jung Woong Park, from JetBrains Mono, Nerd Fonts and Pretendard. SIL Open Font License 1.1, below.",
    "JetBrains Mono, as JetBrainsMono Nerd Font Mono" to "SIL Open Font License 1.1, below. Nerd Fonts' patching is MIT licensed.",
    "Noto Sans Symbols, Symbols 2 and Math" to "SIL Open Font License 1.1. Copyright The Noto Project Authors.",
    "libghostty-vt, from Ghostty" to "MIT License, below, with what is built into it.",
    "Termux terminal-emulator and terminal-view" to "Apache License 2.0. Its view, gestures, soft keyboard input and text selection, changed to draw a Rex server's terminal through libghostty-vt.",
    "OkHttp" to "Apache License 2.0.",
    "Supertonic reference code" to "Copyright Supertone Inc. MIT License, below. Model terms are separate, under Read aloud.",
    "ONNX Runtime" to "Copyright Microsoft Corporation. MIT License and third-party notices, below.",
    "Kotlin, kotlinx.coroutines and kotlinx.serialization" to "Apache License 2.0.",
    "AndroidX, Jetpack Compose and Material icons" to "Apache License 2.0.",
    "Program logos in tabs" to "Simple Icons and Iconify's logos (CC0), Lobe Icons (MIT), Lucide (ISC), and some projects' own logos under their licenses, below. Each logo belongs to its owner.",
    "Jujutsu's logo" to "Copyright 2025 J. Jennings, SVG by Lucas Garron. CC BY 4.0.",
)

@Composable
internal fun LicensesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val texts = remember {
        listOf(
            "licenses/ENGINE-LICENSES.txt", "licenses/GLYPH-LICENSES.txt", "licenses/FONT-LICENSE-OFL.txt",
            "licenses/D2CODING-OFL.txt", "licenses/JETENDARD-OFL.txt", "licenses/PRETENDARD-OFL.txt",
        ).mapNotNull { name ->
            runCatching { context.assets.open(name).bufferedReader().use { it.readText() } }.getOrNull()?.let(::reflow)
        }
    }
    var speechNotices by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(context) {
        speechNotices = withContext(Dispatchers.IO) {
            listOf("SUPERTONIC-MIT.txt", "ONNXRUNTIME-MIT.txt", "ONNXRUNTIME-THIRD-PARTY.txt").flatMap { name ->
                val raw = runCatching { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } }.getOrNull().orEmpty()
                if (name.endsWith("THIRD-PARTY.txt")) raw.lineSequence().chunked(80).map { it.joinToString("\n") }.toList()
                else listOfNotNull(raw.takeIf { it.isNotEmpty() }?.let(::reflow))
            }
        }
    }
    SubPage("Open-source licenses", onBack) {
        LazyColumn(contentPadding = readableListPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card {
                    NOTICES.forEachIndexed { i, (name, license) ->
                        SettingRow(name, license)
                        if (i < NOTICES.lastIndex) Divider()
                    }
                }
            }
            item {
                Text(
                    "The Apache License 2.0 is at apache.org/licenses/LICENSE-2.0.",
                    color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            items(texts + speechNotices) { text ->
                Text(
                    text, color = Rex.textDim, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Rex.surface).padding(12.dp),
                )
            }
        }
    }
}

/**
 * Join a text file's hard-wrapped lines so it wraps to the screen. Blank lines between paragraphs
 * stay, and so do the breaks around headings and rules, lines with no lowercase letters.
 */
internal fun reflow(text: String): String =
    text.replace("\r\n", "\n").trim().split(Regex("\n\\s*\n")).joinToString("\n\n") { para ->
        val lines = para.lines().map { it.trim() }
        fun heading(line: String) = line.none { it.isLowerCase() }
        buildString {
            lines.forEachIndexed { i, line ->
                if (i > 0) append(if (heading(line) || heading(lines[i - 1])) "\n" else " ")
                append(line)
            }
        }
    }

@Composable
internal fun ReportPage(title: String, report: String, clipLabel: String, copyLabel: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    SubPage(title, onBack) {
        Column(Modifier.weight(1f).readableWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Long lines wrap inside the card: scrolled sideways, they ran past its edge and padding.
            Text(
                report, color = Rex.text, fontFamily = Rex.mono, fontSize = 11.sp,
                modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Rex.surface)
                    .verticalScroll(rememberScrollState()).padding(12.dp),
            )
            Button(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(clipLabel, report))
                    copied = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = Rex.accent),
            ) {
                AnimatedContent(copied, transitionSpec = { Motion.crossFade() }, label = "Copy status") {
                    Text(if (it) "Copied" else copyLabel)
                }
            }
        }
    }
}
