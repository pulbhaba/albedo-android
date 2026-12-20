package org.akbo.albedo.novels.platform

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.domain.writer.CoverResize
import org.akbo.albedo.novels.domain.writer.CoverRules
import org.akbo.albedo.novels.domain.writer.PickedImage
import org.akbo.albedo.novels.domain.writer.PixelSize
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Reads an image the photo picker returned: its media type, size and dimensions (decoding only the
 * bounds). Everything runs off the main thread.
 *
 * A JPEG, PNG or WebP over the 2 MiB or 4000 px limits, such as a phone photo, is downscaled to
 * 1600 px on the long edge and re-encoded as JPEG under 2 MiB (see [CoverResize]). It is decoded
 * straight from the picked file with `inSampleSize`, so the full file is never held in memory, and
 * its EXIF orientation is applied to the pixels (the re-encoded JPEG carries no EXIF), so portrait
 * photos stay upright. If memory runs out the image is refused as too large instead of crashing.
 * Images within the limits are uploaded as picked, at most 2 MiB read.
 */
object CoverImageReader {
    private const val BUFFER = 64 * 1024

    suspend fun read(
        context: Context,
        uri: Uri,
    ): PickedImage =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val declaredSize =
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                    }
                }.getOrNull()
            val bounds = bounds(resolver, uri) ?: return@withContext PickedImage.Unreadable
            // The decoder knows the real format; it wins over a name-based type.
            val type = bounds.outMimeType ?: resolver.getType(uri)
            val size = PixelSize(bounds.outWidth, bounds.outHeight)
            val supported = CoverRules.mediaType(type) != null
            if (declaredSize != null && supported && CoverResize.needed(declaredSize, size)) {
                return@withContext downscale(resolver, uri, size, type, declaredSize)
            }
            if (declaredSize != null && declaredSize > CoverRules.MAX_BYTES) {
                return@withContext PickedImage.TooLarge(declaredSize, type)
            }
            val bytes =
                when (val read = readAtMost(resolver, uri, declaredSize)) {
                    Read.Failed -> return@withContext PickedImage.Unreadable
                    Read.Over -> {
                        // The size was not known up front: past the limit, it is downscaled or refused.
                        val over = CoverRules.MAX_BYTES + 1
                        return@withContext if (supported && CoverResize.needed(over, size)) {
                            downscale(resolver, uri, size, type, over)
                        } else {
                            PickedImage.TooLarge(over, type)
                        }
                    }
                    is Read.Bytes -> read.bytes
                }
            if (supported && CoverResize.needed(bytes.size.toLong(), size)) {
                // Within 2 MiB but over 4000 px on a side.
                return@withContext downscale(resolver, uri, size, type, bytes.size.toLong())
            }
            PickedImage.Ready(bytes, type, size.width, size.height)
        }

    private sealed interface Read {
        class Bytes(
            val bytes: ByteArray,
        ) : Read

        /** Past the 2 MiB limit; it was not read further. */
        data object Over : Read

        data object Failed : Read
    }

    /** The image's dimensions and type, decoding only its header; null when it is not an image. */
    private fun bounds(
        resolver: ContentResolver,
        uri: Uri,
    ): BitmapFactory.Options? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            val stream = resolver.openInputStream(uri) ?: return null
            stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        return bounds.takeIf { it.outWidth > 0 && it.outHeight > 0 }
    }

    /** The file's bytes, [Read.Over] once more than 2 MiB arrived, or [Read.Failed]. */
    private fun readAtMost(
        resolver: ContentResolver,
        uri: Uri,
        declaredSize: Long?,
    ): Read =
        try {
            resolver.openInputStream(uri)?.use { input ->
                // Sized from the declared size, so the buffer does not grow by copying.
                val initial = (declaredSize ?: BUFFER.toLong()).coerceIn(1, CoverRules.MAX_BYTES + 1).toInt()
                val output = ByteArrayOutputStream(initial)
                val buffer = ByteArray(BUFFER)
                var over = false
                while (!over) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    over = output.size() > CoverRules.MAX_BYTES
                }
                if (over) Read.Over else Read.Bytes(output.toByteArray())
            } ?: Read.Failed
        } catch (_: IOException) {
            Read.Failed
        } catch (_: SecurityException) {
            Read.Failed
        }

    /** The EXIF orientation tag, or 1 (upright) when there is none or it cannot be read. */
    private fun orientation(
        resolver: ContentResolver,
        uri: Uri,
    ): Int =
        try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        } catch (_: RuntimeException) {
            ExifInterface.ORIENTATION_NORMAL
        }

    /**
     * Decodes near the target with `inSampleSize` from the file, scales and turns it upright in one
     * step, paints transparency white and re-encodes as JPEG under the limit. Running out of memory
     * anywhere on the way refuses the image as too large ([sourceBytes]).
     */
    private fun downscale(
        resolver: ContentResolver,
        uri: Uri,
        source: PixelSize,
        type: String?,
        sourceBytes: Long,
    ): PickedImage {
        val tooLarge = PickedImage.TooLarge(sourceBytes, type)
        val bitmaps = mutableListOf<Bitmap>()
        return try {
            val upright = CoverResize.upright(orientation(resolver, uri))
            val target = CoverResize.target(source)
            val options = BitmapFactory.Options().apply { inSampleSize = CoverResize.sampleSize(source, target) }
            val decoded =
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: return PickedImage.Unreadable
            bitmaps += decoded
            val matrix =
                Matrix().apply {
                    postScale(target.width.toFloat() / decoded.width, target.height.toFloat() / decoded.height)
                    postRotate(upright.degrees.toFloat())
                    if (upright.mirror) postScale(-1f, 1f)
                }
            val turned = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            bitmaps += turned
            // JPEG has no transparency: transparent areas are painted white rather than black.
            val opaque =
                if (turned.hasAlpha()) {
                    Bitmap.createBitmap(turned.width, turned.height, Bitmap.Config.ARGB_8888).also { white ->
                        bitmaps += white
                        Canvas(white).apply {
                            drawColor(Color.WHITE)
                            drawBitmap(turned, 0f, 0f, null)
                        }
                    }
                } else {
                    turned
                }
            val jpeg =
                CoverResize.encodeUnderLimit { quality ->
                    ByteArrayOutputStream().use { output ->
                        opaque.compress(Bitmap.CompressFormat.JPEG, quality, output)
                        output.toByteArray()
                    }
                } ?: return tooLarge
            PickedImage.Ready(jpeg, "image/jpeg", opaque.width, opaque.height)
        } catch (_: OutOfMemoryError) {
            tooLarge
        } catch (_: IOException) {
            PickedImage.Unreadable
        } catch (_: SecurityException) {
            PickedImage.Unreadable
        } finally {
            bitmaps.distinct().forEach { it.recycle() }
        }
    }
}
