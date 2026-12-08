package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object CustomPhotoStorage {
    private const val PHOTOS_DIR = "sapna_custom_photos"

    suspend fun savePhotoFromUri(
        context: Context,
        uri: Uri,
        prefix: String,
        maxDimensionPx: Int,
        previousPath: String,
    ): String? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, PHOTOS_DIR).apply { mkdirs() }
        val bitmap = decodeScaledBitmap(context, uri, maxDimensionPx) ?: return@withContext null
        val targetFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        try {
            FileOutputStream(targetFile).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                    targetFile.delete()
                    return@withContext null
                }
            }
        } finally {
            bitmap.recycle()
        }

        if (previousPath.isNotBlank() && previousPath != targetFile.absolutePath) {
            deletePhotoFileInternal(context, previousPath)
        }
        targetFile.absolutePath
    }

    suspend fun deletePhotoFile(context: Context, path: String) = withContext(Dispatchers.IO) {
        deletePhotoFileInternal(context, path)
    }

    suspend fun loadImageBitmap(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext null
        val file = File(path)
        if (!file.exists() || !file.isFile) return@withContext null
        runCatching {
            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        }.getOrNull()
    }

    private fun deletePhotoFileInternal(context: Context, path: String) {
        if (path.isBlank()) return
        runCatching {
            val baseDir = File(context.filesDir, PHOTOS_DIR).canonicalPath
            val file = File(path)
            if (file.canonicalPath.startsWith(baseDir) && file.exists()) {
                file.delete()
            }
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimensionPx: Int): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val width = info.size.width
                    val height = info.size.height
                    val largest = max(width, height)
                    if (largest > maxDimensionPx && largest > 0) {
                        val scale = maxDimensionPx.toFloat() / largest.toFloat()
                        decoder.setTargetSize(
                            (width * scale).roundToInt().coerceAtLeast(1),
                            (height * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val largest = max(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (largest / sampleSize > maxDimensionPx * 2) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            }
        }.getOrNull()
    }
}
