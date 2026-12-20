package org.akbo.albedo.novels.platform

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.domain.writer.CoverRules
import org.akbo.albedo.novels.domain.writer.PickedImage
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Reads an image the photo picker returned: its media type, size and dimensions (decoding only the
 * bounds). An image over the 2 MiB limit is not read in full.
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
            val declaredSize =
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                    }
                }.getOrNull()
            if (declaredSize != null && declaredSize > CoverRules.MAX_BYTES) {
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
                            if (output.size() > CoverRules.MAX_BYTES) {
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
            PickedImage.Ready(bytes, bounds.outMimeType ?: type, bounds.outWidth, bounds.outHeight)
        }
}
