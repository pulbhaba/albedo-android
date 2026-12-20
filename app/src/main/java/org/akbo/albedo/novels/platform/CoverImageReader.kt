package org.akbo.albedo.novels.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
 * bounds). A JPEG, PNG or WebP over the 2 MiB or 4000 px limits, such as a phone photo, is scaled to
 * 1600 px on the long edge and re-encoded as JPEG under 2 MiB (see [CoverResize]). Everything runs
 * off the main thread. Other types over the limit are not read in full.
 */
object CoverImageReader {
    private const val BUFFER = 64 * 1024

    suspend fun read(
        context: Context,
        uri: Uri,
    ): PickedImage =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val type = resolver.getType(uri)
            val supported = CoverRules.mediaType(type) != null
            // Supported images may be read past the upload limit, to be downscaled; others may not.
            val readLimit = if (supported) CoverResize.MAX_SOURCE_BYTES else CoverRules.MAX_BYTES
            val declaredSize =
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                    }
                }.getOrNull()
            if (declaredSize != null && declaredSize > readLimit) {
                return@withContext PickedImage.TooLarge(declaredSize, type)
            }
            val bytes =
                try {
                    resolver.openInputStream(uri)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            // Stop reading once past the limit: the size is all that matters then.
                            if (output.size() > readLimit) {
                                return@withContext PickedImage.TooLarge(output.size().toLong(), type)
                            }
                        }
                        output.toByteArray()
                    }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } ?: return@withContext PickedImage.Unreadable
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withContext PickedImage.Unreadable
            }
            // The decoder knows the real format; it wins over a name-based type.
            val actualType = bounds.outMimeType ?: type
            val size = PixelSize(bounds.outWidth, bounds.outHeight)
            if (CoverRules.mediaType(actualType) != null && CoverResize.needed(bytes.size.toLong(), size)) {
                return@withContext downscale(bytes, size) ?: PickedImage.TooLarge(bytes.size.toLong(), actualType)
            }
            if (bytes.size > CoverRules.MAX_BYTES) {
                return@withContext PickedImage.TooLarge(bytes.size.toLong(), actualType)
            }
            PickedImage.Ready(bytes, actualType, size.width, size.height)
        }

    /** Decodes near the target with `inSampleSize`, scales exactly, and re-encodes as JPEG under the limit. */
    private fun downscale(
        bytes: ByteArray,
        source: PixelSize,
    ): PickedImage.Ready? {
        val target = CoverResize.target(source)
        val options = BitmapFactory.Options().apply { inSampleSize = CoverResize.sampleSize(source, target) }
        val decoded =
            try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } catch (_: OutOfMemoryError) {
                null
            } ?: return null
        val resized =
            if (decoded.width == target.width && decoded.height == target.height) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, target.width, target.height, true)
            }
        // JPEG has no transparency: transparent areas are painted white rather than black.
        val scaled =
            if (resized.hasAlpha()) {
                Bitmap.createBitmap(resized.width, resized.height, Bitmap.Config.ARGB_8888).also { opaque ->
                    Canvas(opaque).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(resized, 0f, 0f, null)
                    }
                    if (resized !== decoded) resized.recycle()
                }
            } else {
                resized
            }
        try {
            val jpeg =
                CoverResize.encodeUnderLimit { quality ->
                    ByteArrayOutputStream().use { output ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
                        output.toByteArray()
                    }
                } ?: return null
            return PickedImage.Ready(jpeg, "image/jpeg", scaled.width, scaled.height)
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }
}
