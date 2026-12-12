package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

object MediaExporter {

    private fun capturesDir(context: Context): File {
        return File(context.cacheDir, "captures").apply { mkdirs() }
    }

    fun createCaptureFile(context: Context, extension: String): File {
        return File(capturesDir(context), "LightVision_100x_${System.currentTimeMillis()}.$extension")
    }

    fun saveBitmapToCache(
        context: Context,
        bitmap: Bitmap,
        modeLabel: String = "PHOTO",
        zoomLabel: String = "1x"
    ): CapturedMedia {
        val now = System.currentTimeMillis()
        val file = createCaptureFile(context, "png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return CapturedMedia(
            file = file,
            type = MediaType.IMAGE,
            extension = "png",
            timestampMs = now,
            modeLabel = modeLabel,
            zoomLabel = zoomLabel
        )
    }

    fun loadSavedCaptures(context: Context): List<CapturedMedia> {
        val dir = capturesDir(context)
        val files = dir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && it.length() > 0L && (it.extension == "png" || it.extension == "mp4") }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val isImg = file.extension.equals("png", ignoreCase = true)
                CapturedMedia(
                    file = file,
                    type = if (isImg) MediaType.IMAGE else MediaType.VIDEO,
                    extension = file.extension.lowercase(),
                    timestampMs = file.lastModified()
                )
            }
    }

    fun deleteCapture(media: CapturedMedia): Boolean {
        return runCatching { media.file.delete() }.getOrDefault(false)
    }

    fun saveToGallery(context: Context, media: CapturedMedia): Result<String> = runCatching {
        val filename = "LightVision_100x_${media.timestampMs}.${media.extension}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val isImage = media.type == MediaType.IMAGE
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val mimeType = if (isImage) "image/png" else "video/mp4"
            val relativePath = if (isImage) {
                "${Environment.DIRECTORY_PICTURES}/LightVision"
            } else {
                "${Environment.DIRECTORY_MOVIES}/LightVision"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = resolver.insert(collection, values)
                ?: error("Unable to create MediaStore entry")

            resolver.openOutputStream(uri)?.use { out ->
                media.file.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Unable to write to MediaStore output stream")

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            filename
        } else {
            shareMedia(context, media)
            filename
        }
    }

    fun shareMedia(context: Context, media: CapturedMedia) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            media.file
        )
        val mimeType = if (media.type == MediaType.IMAGE) "image/png" else "video/mp4"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share LightVision Capture")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
