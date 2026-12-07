package com.momanufaktur.mocam

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaStoreUtil {

    const val FOLDER = "MoCam"

    /** Projektordner unterhalb von MoCam (leer = direkt in MoCam). Wird vor jeder Aufnahme gesetzt. */
    @Volatile var subFolder: String = ""

    private fun folderPath() = if (subFolder.isBlank()) FOLDER else "$FOLDER/$subFolder"

    /** Erlaubte Ordnernamen: keine Pfadzeichen. */
    fun sanitizeFolder(name: String): String =
        name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "").take(40)

    fun fileName(prefix: String): String =
        prefix + "_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())

    fun imageValues(name: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folderPath())
        }
    }

    fun videoValues(name: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + folderPath())
        }
    }

    /**
     * Wendet Filter und Logo auf ein aufgenommenes JPEG an und speichert es in der Galerie.
     * Logo-Position: Mittelpunkt (cx, cy) und Breite w als Anteil des aufrechten Bildes.
     */
    fun processAndSavePhoto(
        ctx: Context,
        src: File,
        filter: Filter,
        logo: Bitmap?,
        cx: Float, cy: Float, w: Float, alpha: Float,
        mirror: Boolean = false,
        fix: Int = 0,
        /** z. B. Hintergrund ersetzen – am aufrechten, gefilterten Bild, vor dem Logo */
        post: ((Bitmap) -> Bitmap)? = null,
        /** Bauchbinde statisch ins Foto (Fotomodus) */
        lower: Bitmap? = null,
        lowerStyle: LowerThirdStyle? = null,
        /** Filter auch auf Logo und Bauchbinde anwenden */
        overlayFilter: Filter? = null
    ): Uri? {
        val decoded = BitmapFactory.decodeFile(src.path) ?: return null

        // EXIF-Orientierung direkt beim Zeichnen anwenden (spart eine Bitmap-Kopie)
        val orientation = ExifInterface(src.path)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        // Grundeinstellung (Drehen/Spiegeln) und Frontkamera-Spiegel – am aufrecht gedrehten Bild
        if (fix >= 4) m.postScale(-1f, 1f)
        if (fix % 4 != 0) m.postRotate((fix % 4) * 90f)
        if (mirror) m.postScale(-1f, 1f)
        val bounds = RectF(0f, 0f, decoded.width.toFloat(), decoded.height.toFloat())
        m.mapRect(bounds)
        m.postTranslate(-bounds.left, -bounds.top)

        var out = Bitmap.createBitmap(
            Math.round(bounds.width()), Math.round(bounds.height()), Bitmap.Config.ARGB_8888
        )
        var canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (!filter.isIdentity) paint.colorFilter = ColorMatrixColorFilter(filter.toColorMatrix())
        canvas.drawBitmap(decoded, m, paint)
        decoded.recycle()
        if (post != null) {
            out = post(out)
            canvas = Canvas(out)
        }

        if (logo != null) {
            val lw = w * out.width
            val lh = lw * logo.height / logo.width
            val left = cx * out.width - lw / 2f
            val top = cy * out.height - lh / 2f
            val lp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            lp.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            if (overlayFilter != null) lp.colorFilter = ColorMatrixColorFilter(overlayFilter.toColorMatrix())
            canvas.drawBitmap(logo, null, RectF(left, top, left + lw, top + lh), lp)
        }

        if (lower != null && lowerStyle != null) {
            val bw = lowerStyle.width * out.width
            val bh = bw * lower.height / lower.width
            val left = lowerStyle.x * out.width
            val bottom = lowerStyle.y * out.height
            canvas.drawBitmap(lower, null, RectF(left, bottom - bh, left + bw, bottom),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                    if (overlayFilter != null) colorFilter = ColorMatrixColorFilter(overlayFilter.toColorMatrix())
                })
        }

        val uri = saveJpeg(ctx, out, fileName("MoCam"))
        out.recycle()
        return uri
    }

    private fun saveJpeg(ctx: Context, bmp: Bitmap, name: String): Uri? {
        val resolver = ctx.contentResolver
        val values = imageValues(name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), folderPath())
            dir.mkdirs()
            val file = File(dir, "$name.jpg")
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            @Suppress("DEPRECATION")
            values.put(MediaStore.MediaColumns.DATA, file.absolutePath)
            return resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }
    }

    /** Textdatei (z. B. Marker) unter Download/MoCam/<Ordner> speichern; vor Android 10 im Filme-Ordner. */
    fun saveTextToDownloads(ctx: Context, name: String, folder: String, text: String): Boolean = try {
        val sub = if (folder.isBlank()) FOLDER else "$FOLDER/$folder"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            uri?.let { u -> ctx.contentResolver.openOutputStream(u)?.use { it.write(text.toByteArray()) } } != null
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), sub)
            dir.mkdirs()
            File(dir, name).writeText(text)
            true
        }
    } catch (e: Exception) {
        false
    }

    /** #15 Autor und Copyright in die EXIF-Daten eines gespeicherten Fotos schreiben. */
    fun writeCopyright(ctx: Context, uri: Uri, author: String, copyright: String) {
        try {
            ctx.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                if (author.isNotBlank()) exif.setAttribute(ExifInterface.TAG_ARTIST, author)
                if (copyright.isNotBlank()) exif.setAttribute(ExifInterface.TAG_COPYRIGHT, copyright)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "MoCam")
                exif.saveAttributes()
            }
        } catch (e: Exception) {
            android.util.Log.w("MoCam", "EXIF-Copyright", e)
        }
    }

    fun loadThumbnail(ctx: Context, uri: Uri, isVideo: Boolean): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ctx.contentResolver.loadThumbnail(uri, Size(256, 256), null)
        } else if (isVideo) {
            MediaMetadataRetriever().run {
                setDataSource(ctx, uri)
                val b = frameAtTime
                release()
                b
            }
        } else {
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 8 })
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Farbfilter auf ein fertiges Bild anwenden (neues Bitmap). */
    fun applyFilter(src: Bitmap, f: Filter): Bitmap {
        if (f.isIdentity) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(f.toColorMatrix()) })
        return out
    }
}
