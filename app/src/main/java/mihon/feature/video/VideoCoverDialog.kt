package mihon.feature.video

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import coil3.asDrawable
import coil3.imageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.Save
import mihon.icons.materialsymbols.rounded.Share

@Composable
internal fun VideoCoverDialog(title: VideoTitle, dismiss: () -> Unit, updated: (VideoTitle) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var drawable by remember(title.id, title.customCoverVersion) { mutableStateOf<Drawable?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editMenu by remember { mutableStateOf(false) }
    suspend fun performAction(block: suspend () -> Unit) {
        busy = true
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            snackbar.showSnackbar(e.message ?: "Unable to load cover")
        } finally {
            busy = false
        }
    }
    fun action(block: suspend () -> Unit) {
        scope.launchUiAction(context) { performAction(block) }
    }
    suspend fun coverChanged() {
        val current = context.appGraph.videoStore.title(title.id) ?: return
        updated(context.appGraph.videoStore.save(current.copy(customCoverVersion = System.currentTimeMillis())))
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            action {
                withContext(Dispatchers.IO) {
                    val result = context.imageLoader.execute(
                        ImageRequest.Builder(context).data(uri).size(Size.ORIGINAL).allowHardware(false).build(),
                    ) as? SuccessResult ?: error("Unable to read selected image")
                    val file = videoCustomCover(context, title)
                    file.parentFile?.mkdirs()
                    val staged = java.io.File(file.parentFile, "${file.name}.part")
                    try {
                        staged.outputStream().use {
                            check(
                                result.image.asDrawable(
                                    context.resources,
                                ).toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it),
                            )
                        }
                        check(staged.renameTo(file)) { "Unable to replace cover" }
                    } finally {
                        staged.delete()
                    }
                }
                coverChanged()
            }
        }
    }
    LaunchedEffect(title.id, title.customCoverVersion) {
        performAction {
            if (context.appGraph.videoExtensions.installed.value.isEmpty()) {
                context.appGraph.videoExtensions.loadInstalled()
            }
            val source = context.appGraph.videoExtensions.installed.value.flatMap { it.sources }
                .firstOrNull { it.id == title.sourceId } as? AnimeHttpSource
            val headers = NetworkHeaders.Builder().apply {
                source?.headers?.forEach { (name, value) -> set(name, value) }
            }.build()
            val custom = videoCustomCover(context, title).takeIf { it.isFile }
            val candidates = listOfNotNull(custom, title.cover, title.catalogCover).distinct()
            for (data in candidates) {
                val result = context.imageLoader.execute(
                    ImageRequest.Builder(context).data(data).httpHeaders(headers).size(Size.ORIGINAL)
                        .memoryCacheKey("video-cover-full:${title.id}:$data:${title.customCoverVersion}")
                        .allowHardware(false).build(),
                )
                if (result is SuccessResult) {
                    drawable = result.image.asDrawable(context.resources)
                    return@performAction
                }
            }
            error("Unable to load cover")
        }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        tachiyomi.presentation.core.components.material.Scaffold(
            containerColor = Color.Black.copy(alpha = 0.95f),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Row(Modifier.fillMaxWidth().padding(4.dp).navigationBarsPadding()) {
                    CoverActionsPill {
                        IconButton(onClick = dismiss) { Icon(MaterialSymbols.Rounded.Close, "Close") }
                    }
                    Spacer(Modifier.weight(1f))
                    CoverActionsPill {
                        IconButton(enabled = !busy && drawable != null, onClick = {
                            action {
                                val uri = withContext(Dispatchers.IO) {
                                    ImageSaver(
                                        context,
                                    ).save(Image.Cover(drawable!!.toBitmap(), title.title, Location.Cache))
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "image/jpeg"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            clipData = android.content.ClipData.newRawUri("Cover", uri)
                                        },
                                        "Share cover",
                                    ),
                                )
                            }
                        }) { Icon(MaterialSymbols.Rounded.Share, "Share") }
                        IconButton(enabled = !busy && drawable != null, onClick = {
                            action {
                                withContext(Dispatchers.IO) {
                                    ImageSaver(
                                        context,
                                    ).save(
                                        Image.Cover(
                                            drawable!!.toBitmap(),
                                            title.title,
                                            Location.Pictures.create("Covers"),
                                        ),
                                    )
                                }
                                snackbar.showSnackbar("Cover saved")
                            }
                        }) { Icon(MaterialSymbols.Rounded.Save, "Save cover") }
                        Box {
                            IconButton(enabled = !busy, onClick = {
                                if (videoCustomCover(
                                        context,
                                        title,
                                    ).isFile
                                ) {
                                    editMenu = true
                                } else {
                                    picker.launch("image/*")
                                }
                            }) { Icon(MaterialSymbols.Rounded.Edit, "Edit custom cover") }
                            DropdownMenu(expanded = editMenu, onDismissRequest = { editMenu = false }) {
                                DropdownMenuItem(text = { Text("Edit") }, onClick = {
                                    editMenu = false
                                    picker.launch("image/*")
                                })
                                DropdownMenuItem(text = { Text("Delete custom cover") }, onClick = {
                                    editMenu = false
                                    action {
                                        withContext(Dispatchers.IO) {
                                            check(videoCustomCover(context, title).delete()) {
                                                "Unable to delete cover"
                                            }
                                        }
                                        coverChanged()
                                    }
                                })
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                drawable?.let { image ->
                    androidx.compose.runtime.key(image) {
                        AndroidView(
                            factory = {
                                ReaderPageImageView(it).apply {
                                    onViewClicked = dismiss
                                    val copy = (image as? BitmapDrawable)?.bitmap
                                        ?.copy(Bitmap.Config.ARGB_8888, false)?.toDrawable(resources) ?: image
                                    setImage(copy, ReaderPageImageView.Config(zoomDuration = 500))
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (busy) CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun CoverActionsPill(content: @Composable () -> Unit) {
    Row(
        Modifier.clip(
            MaterialTheme.shapes.extraLarge,
        ).background(MaterialTheme.colorScheme.background.copy(alpha = 0.95f)),
    ) {
        content()
    }
}
