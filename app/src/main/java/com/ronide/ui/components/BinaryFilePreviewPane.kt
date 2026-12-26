package com.ronide.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import com.ronide.data.model.BinaryFileType
import com.ronide.data.model.OpenTab
import com.ronide.ui.theme.LocalSyntaxPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ApkMetadata(
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val iconBitmap: Bitmap?
)

private data class DecodedImagePreview(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int
)

@Composable
fun BinaryFilePreviewPane(
    tab: OpenTab,
    onExtractZip: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current
    val file = remember(tab.absolutePath) { File(tab.absolutePath) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.editorBg)
    ) {
        // Header strip with file type, size, and external action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceChrome)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = binaryIconFor(tab.binaryType),
                    contentDescription = tab.binaryType.label,
                    tint = binaryTintFor(tab.binaryType, palette.accent, palette.runGreen),
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tab.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${tab.binaryType.label} • ${formatBinarySize(if (file.exists()) file.length() else tab.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.gutterText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = { openFileExternally(context, file, tab.binaryType) },
                modifier = Modifier.testTag("binary_open_external_btn")
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text("Open", style = MaterialTheme.typography.labelSmall)
            }
        }
        HorizontalDivider(color = palette.borderSubtle)

        if (!file.exists()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "File no longer exists on disk:\n${tab.relativePath}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.gutterText,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (tab.binaryType) {
                BinaryFileType.IMAGE -> ImagePreviewContent(file = file)
                BinaryFileType.VIDEO -> VideoPreviewContent(file = file)
                BinaryFileType.AUDIO -> AudioPreviewContent(file = file, fileName = tab.name)
                BinaryFileType.APK -> ApkPreviewContent(
                    file = file,
                    onInstallClick = { openFileExternally(context, file, BinaryFileType.APK) }
                )
                BinaryFileType.ARCHIVE -> GenericBinaryCard(
                    file = file,
                    tab = tab,
                    onOpenExternally = { openFileExternally(context, file, tab.binaryType) },
                    onExtractZip = if (tab.name.endsWith(".zip", ignoreCase = true) && onExtractZip != null) {
                        { onExtractZip(tab.relativePath) }
                    } else null
                )
                else -> GenericBinaryCard(
                    file = file,
                    tab = tab,
                    onOpenExternally = { openFileExternally(context, file, tab.binaryType) },
                    onExtractZip = null
                )
            }
        }
    }
}

@Composable
private fun ImagePreviewContent(file: File) {
    val palette = LocalSyntaxPalette.current
    var preview by remember(file.absolutePath, file.lastModified()) { mutableStateOf<DecodedImagePreview?>(null) }
    var failed by remember(file.absolutePath, file.lastModified()) { mutableStateOf(false) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(file.absolutePath, file.lastModified()) {
        val loaded = withContext(Dispatchers.IO) { decodeImageSafely(file, maxDimension = 2048) }
        if (loaded != null) {
            preview = loaded
            failed = false
        } else {
            failed = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(file.absolutePath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 6f)
                    scale = nextScale
                    offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            failed -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = palette.gutterText, modifier = Modifier.size(48.dp))
                    Text("Unable to decode image preview", color = palette.gutterText, style = MaterialTheme.typography.bodyMedium)
                }
            }
            preview == null -> {
                CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(32.dp))
            }
            else -> {
                val img = preview!!
                Image(
                    bitmap = img.bitmap.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                        .testTag("binary_image_preview")
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surfaceChrome.copy(alpha = 0.90f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${img.width} × ${img.height} px • ${"%.1f".format(scale)}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textPrimary
                        )
                        if (scale > 1.01f) {
                            IconButton(
                                onClick = {
                                    scale = 1f
                                    offset = Offset.Zero
                                },
                                modifier = Modifier.testTag("binary_image_reset_zoom_btn")
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset zoom", tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewContent(file: File) {
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (errorMsg != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.VideoFile, contentDescription = null, tint = palette.gutterText, modifier = Modifier.size(48.dp))
                Text(errorMsg!!, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        val uri = safeFileUri(context, file)
                        setVideoURI(uri)
                        setOnPreparedListener { mp ->
                            mp.isLooping = false
                            start()
                        }
                        setOnErrorListener { _, _, _ ->
                            errorMsg = "Video codec not supported inline. Tap Open to play externally."
                            true
                        }
                        videoViewRef = this
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("binary_video_preview")
            )
        }
    }
}

@Composable
private fun AudioPreviewContent(file: File, fileName: String) {
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var positionMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var mediaPlayer by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(file.absolutePath) {
        val player = runCatching {
            MediaPlayer().apply {
                setDataSource(context, safeFileUri(context, file))
                prepareAsync()
                setOnPreparedListener { mp ->
                    durationMs = mp.duration.coerceAtLeast(0)
                }
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = 0
                }
                setOnErrorListener { _, _, _ ->
                    errorMsg = "Cannot play this audio format inline."
                    isPlaying = false
                    true
                }
            }
        }.onFailure {
            errorMsg = it.message ?: "Failed to load audio file."
        }.getOrNull()
        mediaPlayer = player

        onDispose {
            runCatching {
                player?.stop()
                player?.release()
            }
            mediaPlayer = null
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying) {
            val mp = mediaPlayer ?: break
            positionMs = runCatching { mp.currentPosition }.getOrDefault(positionMs)
            delay(250L)
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceElevated,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(24.dp)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = palette.accent, modifier = Modifier.size(38.dp))
                }
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = palette.diffRemoveText, textAlign = TextAlign.Center)
                } else {
                    Slider(
                        value = positionMs.toFloat(),
                        onValueChange = { pos ->
                            positionMs = pos.toInt()
                            runCatching { mediaPlayer?.seekTo(positionMs) }
                        },
                        valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("binary_audio_seek_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatDurationMs(positionMs), style = MaterialTheme.typography.labelSmall, color = palette.gutterText, fontFamily = FontFamily.Monospace)
                        Text(formatDurationMs(durationMs), style = MaterialTheme.typography.labelSmall, color = palette.gutterText, fontFamily = FontFamily.Monospace)
                    }
                    FilledIconButton(
                        onClick = {
                            val mp = mediaPlayer ?: return@FilledIconButton
                            if (isPlaying) {
                                runCatching { mp.pause() }
                                isPlaying = false
                            } else {
                                runCatching { mp.start() }
                                isPlaying = true
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = palette.accent,
                            contentColor = Color(0xFF062033)
                        ),
                        modifier = Modifier.size(56.dp).testTag("binary_audio_play_pause_btn")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause audio" else "Play audio",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkPreviewContent(
    file: File,
    onInstallClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current
    var metadata by remember(file.absolutePath, file.lastModified()) { mutableStateOf<ApkMetadata?>(null) }
    var loading by remember(file.absolutePath, file.lastModified()) { mutableStateOf(true) }

    LaunchedEffect(file.absolutePath, file.lastModified()) {
        loading = true
        metadata = withContext(Dispatchers.IO) { readApkMetadata(context, file) }
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceElevated,
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (loading) {
                    CircularProgressIndicator(color = palette.runGreen, modifier = Modifier.size(32.dp))
                } else {
                    val iconBmp = metadata?.iconBitmap
                    if (iconBmp != null) {
                        Image(
                            bitmap = iconBmp.asImageBitmap(),
                            contentDescription = metadata?.appLabel ?: file.name,
                            modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.runGreen.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Android, contentDescription = null, tint = palette.runGreen, modifier = Modifier.size(40.dp))
                        }
                    }

                    Text(
                        text = metadata?.appLabel ?: file.nameWithoutExtension,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.runGreen.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "Android Package (.apk)",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.runGreen,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    HorizontalDivider(color = palette.borderSubtle)

                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetadataRow("File", file.name)
                        if (metadata != null) {
                            MetadataRow("Package", metadata!!.packageName)
                            MetadataRow("Version", "${metadata!!.versionName} (${metadata!!.versionCode})")
                            if (metadata!!.minSdk != null) {
                                MetadataRow("Min / Target SDK", "API ${metadata!!.minSdk} / API ${metadata!!.targetSdk ?: "?"}")
                            }
                        }
                        MetadataRow("Size", formatBinarySize(file.length()))
                        MetadataRow("Modified", formatBinaryTimestamp(file.lastModified()))
                    }

                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onInstallClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.runGreen,
                            contentColor = Color(0xFF042F1E)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("binary_apk_install_btn")
                    ) {
                        Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Install / Open APK", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GenericBinaryCard(
    file: File,
    tab: OpenTab,
    onOpenExternally: () -> Unit,
    onExtractZip: (() -> Unit)?
) {
    val palette = LocalSyntaxPalette.current
    val tint = binaryTintFor(tab.binaryType, palette.accent, palette.runGreen)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceElevated,
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = binaryIconFor(tab.binaryType),
                        contentDescription = tab.binaryType.label,
                        tint = tint,
                        modifier = Modifier.size(42.dp)
                    )
                }

                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = tint.copy(alpha = 0.15f)
                ) {
                    val ext = file.extension.uppercase().ifBlank { "BIN" }
                    Text(
                        text = "$ext • ${tab.binaryType.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                HorizontalDivider(color = palette.borderSubtle)

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetadataRow("Path", tab.relativePath)
                    MetadataRow("Size", formatBinarySize(file.length()))
                    MetadataRow("Modified", formatBinaryTimestamp(file.lastModified()))
                }

                Text(
                    text = "Binary files cannot be edited as plain text. Use the button below to open this file with an external app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.gutterText,
                    textAlign = TextAlign.Center
                )

                if (onExtractZip != null) {
                    Button(
                        onClick = onExtractZip,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = Color(0xFF062033)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("binary_extract_zip_btn")
                    ) {
                        Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Extract Archive", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onOpenExternally,
                    modifier = Modifier.fillMaxWidth().testTag("binary_card_open_external_btn")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open with External App")
                }
            }
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.gutterText,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textPrimary,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun binaryIconFor(type: BinaryFileType): ImageVector = when (type) {
    BinaryFileType.IMAGE -> Icons.Rounded.Image
    BinaryFileType.VIDEO -> Icons.Rounded.VideoFile
    BinaryFileType.AUDIO -> Icons.Rounded.AudioFile
    BinaryFileType.APK -> Icons.Rounded.Android
    BinaryFileType.ARCHIVE -> Icons.Rounded.FolderZip
    BinaryFileType.PDF -> Icons.Rounded.PictureAsPdf
    BinaryFileType.FONT -> Icons.Rounded.FontDownload
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

private fun binaryTintFor(type: BinaryFileType, accent: Color, green: Color): Color = when (type) {
    BinaryFileType.APK -> green
    BinaryFileType.IMAGE -> Color(0xFF38BDF8)
    BinaryFileType.VIDEO -> Color(0xFFA78BFA)
    BinaryFileType.AUDIO -> Color(0xFFF472B6)
    BinaryFileType.ARCHIVE -> Color(0xFFFBBF24)
    BinaryFileType.PDF -> Color(0xFFF87171)
    BinaryFileType.FONT -> Color(0xFF34D399)
    else -> accent
}

private fun readApkMetadata(context: Context, file: File): ApkMetadata? {
    return runCatching {
        val pm = context.packageManager
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, 0)
        } ?: return null

        val appInfo = pkgInfo.applicationInfo
        if (appInfo != null) {
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
        }
        val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            ?: file.nameWithoutExtension
        val iconBmp = appInfo?.let { runCatching { pm.getApplicationIcon(it).toBitmap(144, 144) }.getOrNull() }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo?.minSdkVersion else null
        val targetSdk = appInfo?.targetSdkVersion

        ApkMetadata(
            appLabel = label,
            packageName = pkgInfo.packageName,
            versionName = pkgInfo.versionName ?: "?",
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            iconBitmap = iconBmp
        )
    }.getOrNull()
}

private fun decodeImageSafely(file: File, maxDimension: Int): DecodedImagePreview? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / sample) > maxDimension || (bounds.outHeight / sample) > maxDimension) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        DecodedImagePreview(bitmap = bmp, width = bounds.outWidth, height = bounds.outHeight)
    }.getOrNull()
}

private fun safeFileUri(context: Context, file: File): Uri {
    return runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrElse { Uri.fromFile(file) }
}

private fun openFileExternally(context: Context, file: File, binaryType: BinaryFileType) {
    runCatching {
        val uri = safeFileUri(context, file)
        val ext = file.extension.lowercase()
        val mime = when (binaryType) {
            BinaryFileType.APK -> "application/vnd.android.package-archive"
            BinaryFileType.PDF -> "application/pdf"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
    }.onFailure { err ->
        Toast.makeText(context, "No app available to open ${file.name}: ${err.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun formatBinarySize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.2f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}

private fun formatBinaryTimestamp(ms: Long): String {
    if (ms <= 0L) return "Unknown"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}
