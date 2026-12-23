package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatImageAttachments(
    images: List<ChatImage>, source: ChatImageSource?, onOpen: ((ChatImage) -> Unit)?,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (index in 0 until minOf(images.size, 4)) {
            val image = images[index]
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(ChatLook.chip)
                    .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open image") { onOpen(image) }),
                contentAlignment = Alignment.Center,
            ) {
                AttachmentImage(source, image, original = false, label = "Image attachment ${index + 1}")
            }
        }
    }
}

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
internal fun AttachmentImage(source: ChatImageSource?, image: ChatImage, original: Boolean, label: String) {
    var bitmap by remember(source, image, original) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source, image, original) { bitmap = source?.load(image, original) }
    val loaded = remember(bitmap) { bitmap?.asImageBitmap() }
    if (loaded == null) {
        Icon(Icons.Outlined.Image, label, tint = ChatLook.muted, modifier = Modifier.size(24.dp))
    } else {
        Image(loaded, label, Modifier.fillMaxSize(), contentScale = if (original) ContentScale.Fit else ContentScale.Crop)
    }
}
