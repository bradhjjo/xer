package com.jeffarese.rexmobile.ui

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

@Composable
internal fun ComposerImageAttachment(
    attachment: ChatAttachment,
    enabled: Boolean,
    onRemove: (() -> Unit)?,
    loadThumbnail: suspend (ContentResolver, Uri) -> ImageBitmap?,
) {
    val resolver = LocalContext.current.contentResolver
    val thumbnail by produceState<ImageBitmap?>(null, attachment) { value = loadThumbnail(resolver, attachment.uri) }
    Box(Modifier.size(80.dp).clip(RoundedCornerShape(16.dp)).background(ChatLook.chip), contentAlignment = Alignment.Center) {
        val image = thumbnail
        if (image == null) Icon(Icons.Outlined.Image, attachment.name, Modifier.size(24.dp), tint = ChatLook.muted)
        else Image(image, attachment.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (onRemove != null) {
            val label = "Remove ${attachment.name}"
            Box(Modifier.align(Alignment.TopEnd).size(48.dp)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onRemove)
                .padding(4.dp), contentAlignment = Alignment.TopEnd) {
                Box(Modifier.size(24.dp).background(Color.Black.copy(alpha = 0.72f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, label, Modifier.size(16.dp),
                        tint = Color.White.copy(alpha = if (enabled) 1f else 0.5f))
                }
            }
        }
    }
}

private const val COMPOSER_THUMBNAIL_PX = 320

internal suspend fun attachmentThumbnail(resolver: ContentResolver, uri: Uri): ImageBitmap? =
    runInterruptible(Dispatchers.IO) {
        val size = Size(COMPOSER_THUMBNAIL_PX, COMPOSER_THUMBNAIL_PX)
        val preview = if (Build.VERSION.SDK_INT >= 29) {
            runCatching { resolver.loadThumbnail(uri, size, null) }.getOrNull()
        } else null
        if (preview != null) return@runInterruptible preview.asImageBitmap()
        runCatching {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return@runCatching null
            val short = minOf(options.outWidth, options.outHeight)
            val long = maxOf(options.outWidth, options.outHeight)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (short / options.inSampleSize >= 2 * COMPOSER_THUMBNAIL_PX ||
                long / options.inSampleSize > 4 * COMPOSER_THUMBNAIL_PX
            ) options.inSampleSize *= 2
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
        }.getOrNull()
    }
