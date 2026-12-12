package com.example.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.engine.CapturedMedia
import com.example.engine.MediaType
import com.example.ui.theme.AmberGold
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseRec
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ExportPreviewModal(
    media: CapturedMedia?,
    galleryItems: List<CapturedMedia>,
    showGalleryGrid: Boolean,
    exportMessage: String?,
    onClose: () -> Unit,
    onToggleGalleryGrid: () -> Unit,
    onSelectGalleryItem: (CapturedMedia) -> Unit,
    onDeleteCapture: (CapturedMedia) -> Unit,
    onExport: () -> Unit,
    onOpenSystemGallery: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            .padding(16.dp)
            .testTag("export_modal"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GlassSurfaceElevated,
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (showGalleryGrid) {
                                stringResource(R.string.gallery_title)
                            } else {
                                stringResource(R.string.export_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        val subtitle = if (showGalleryGrid) {
                            "${galleryItems.size} PHOTOS & VIDEOS"
                        } else if (media != null) {
                            val savedTag = if (media.savedToGallery) " • SAVED IN GALLERY" else ""
                            "${media.modeLabel} • ${media.zoomLabel} • ${media.extension.uppercase()}$savedTag"
                        } else {
                            ""
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (media?.savedToGallery == true && !showGalleryGrid) EmeraldLive else AmberGold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (galleryItems.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = ObsidianBg.copy(alpha = 0.7f),
                                border = BorderStroke(
                                    1.dp,
                                    if (showGalleryGrid) AmberGold else GlassBorder
                                )
                            ) {
                                IconButton(
                                    onClick = onToggleGalleryGrid,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("btn_toggle_gallery_grid")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.GridView,
                                        contentDescription = stringResource(R.string.gallery_title),
                                        tint = if (showGalleryGrid) AmberGold else TextPrimary
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = ObsidianBg.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, GlassBorder)
                        ) {
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("btn_close_modal")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_close_modal),
                                    tint = TextPrimary
                                )
                            }
                        }
                    }
                }

                if (showGalleryGrid) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .testTag("studio_gallery_grid")
                    ) {
                        items(galleryItems, key = { it.file.absolutePath }) { item ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ObsidianBg)
                                    .clickable { onSelectGalleryItem(item) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.type == MediaType.IMAGE) {
                                    val thumb = remember(item.file.absolutePath) {
                                        BitmapFactory.decodeFile(item.file.absolutePath)
                                    }
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = AmberGold,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        text = item.extension.uppercase(),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                } else if (media != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 5f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(ObsidianBg),
                        contentAlignment = Alignment.Center
                    ) {
                        if (media.type == MediaType.IMAGE) {
                            val previewBitmap = remember(media.file.absolutePath) {
                                BitmapFactory.decodeFile(media.file.absolutePath)
                            }
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_captured_preview),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("modal_img")
                                )
                            }
                        } else {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        tag = media.file.absolutePath
                                        setVideoURI(Uri.fromFile(media.file))
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                update = { view ->
                                    val path = media.file.absolutePath
                                    if (view.tag != path) {
                                        view.tag = path
                                        view.setVideoURI(Uri.fromFile(media.file))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("modal_vid")
                            )
                        }
                    }

                    if (exportMessage != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldSurface,
                            border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = exportMessage,
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldLive,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onDeleteCapture(media) },
                            border = BorderStroke(1.dp, RoseRec.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("btn_modal_delete")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.btn_delete),
                                tint = RoseRec,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = onShare,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("btn_modal_share")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = stringResource(R.string.btn_share),
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Button(
                            onClick = if (media.savedToGallery) onOpenSystemGallery else onExport,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberGold,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_modal_export")
                        ) {
                            Icon(
                                imageVector = if (media.savedToGallery) Icons.Filled.PhotoLibrary else Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (media.savedToGallery) R.string.btn_export else R.string.btn_save_copy
                                ),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
