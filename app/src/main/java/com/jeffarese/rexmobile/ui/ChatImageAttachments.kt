package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource
import kotlin.math.floor

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatImageAttachments(
    images: List<ChatImage>, source: ChatImageSource?, onOpen: ((ChatImage) -> Unit)?,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val size = with(LocalDensity.current) { floor(userThumbnailSize(maxWidth, images.size).toPx()).toDp() }
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = 2,
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            for ((index, image) in images.take(4).withIndex()) {
                Box(
                    Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(ChatLook.chip)
                        .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open image") { onOpen(image) }),
                    contentAlignment = Alignment.Center,
                ) {
                    AttachmentImage(source, image, original = false, label = "Image attachment ${index + 1}", square = true)
                }
            }
        }
    }
}

internal fun userThumbnailSize(width: Dp, count: Int): Dp =
    minOf(140.dp, if (count < 2) width else ((width - 8.dp) / 2).coerceAtLeast(0.dp))

@Composable
internal fun ChatImageViewer(source: ChatImageSource?, image: ChatImage, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), contentAlignment = Alignment.Center) {
            AttachmentImage(source, image, original = true, label = "Full-size image")
            IconButton(onClose, Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Outlined.Close, "Close image", tint = Color.White)
            }
        }
    }
}

@Composable
internal fun AttachmentImage(source: ChatImageSource?, image: ChatImage, original: Boolean, label: String, square: Boolean = false) {
    var bitmap by remember(source, image, original, square) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source, image, original, square) { bitmap = source?.load(image, original, square) }
    val loaded = remember(bitmap) { bitmap?.asImageBitmap() }
    if (loaded == null) {
        Icon(Icons.Outlined.Image, label, tint = ChatLook.muted, modifier = Modifier.size(24.dp))
    } else {
        Image(loaded, label, Modifier.fillMaxSize(), contentScale = if (original) ContentScale.Fit else ContentScale.Crop)
    }
}
