package com.personal.lingdong.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 爱车本地图片管理工具：
 * 通过系统 Photo Picker（无需全盘存储权限）选取照片，按最大宽度 900px 等比缩放压缩为 PNG，
 * 保存至应用私有目录 filesDir/car_model_tailg.png，并支持一键恢复默认剪影。
 */
object VehiclePhotoManager {

    private const val FILE_NAME = "car_model_tailg.png"
    private const val MAX_WIDTH_PX = 900

    fun getPhotoFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun loadSavedBitmap(context: Context): Bitmap? {
        val file = getPhotoFile(context)
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    suspend fun savePickedPhoto(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        try {
            // 第一遍仅读取尺寸，防止大图 OOM
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return@withContext null

            var sampleSize = 1
            while (srcW / (sampleSize * 2) >= MAX_WIDTH_PX) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext null

            val finalBitmap = if (decoded.width > MAX_WIDTH_PX) {
                val ratio = MAX_WIDTH_PX.toFloat() / decoded.width.toFloat()
                val targetH = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, MAX_WIDTH_PX, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val targetFile = getPhotoFile(context)
            FileOutputStream(targetFile).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            finalBitmap
        } catch (_: Exception) {
            null
        }
    }

    fun deleteSavedPhoto(context: Context): Boolean {
        val file = getPhotoFile(context)
        return !file.exists() || file.delete()
    }
}
