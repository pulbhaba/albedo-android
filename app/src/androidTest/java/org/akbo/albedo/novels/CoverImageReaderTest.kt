package org.akbo.albedo.novels

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.akbo.albedo.novels.domain.writer.CoverRules
import org.akbo.albedo.novels.domain.writer.PickedImage
import org.akbo.albedo.novels.platform.CoverImageReader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The cover reader on real files: decode, downscale, EXIF orientation and transparency. */
@RunWith(AndroidJUnit4::class)
class CoverImageReaderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = mutableListOf<File>()

    @After
    fun tearDown() {
        files.forEach { it.delete() }
    }

    /** Writes a [width]×[height] image, left half red and right half blue (or fully transparent). */
    private fun image(
        name: String,
        width: Int,
        height: Int,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        transparent: Boolean = false,
    ): File {
        val config = if (transparent) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        val bitmap = Bitmap.createBitmap(width, height, config)
        Canvas(bitmap).apply {
            if (transparent) {
                drawColor(Color.TRANSPARENT)
            } else {
                drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
                drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.BLUE })
            }
        }
        val file = File(context.cacheDir, name).also { files += it }
        file.outputStream().use { bitmap.compress(format, QUALITY, it) }
        bitmap.recycle()
        return file
    }

    private fun read(file: File): PickedImage = runBlocking { CoverImageReader.read(context, Uri.fromFile(file)) }

    private fun ready(file: File): PickedImage.Ready {
        val result = read(file)
        assertTrue("expected a ready image, got $result", result is PickedImage.Ready)
        return result as PickedImage.Ready
    }

    private fun decode(image: PickedImage.Ready): Bitmap =
        BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)

    private fun isRed(pixel: Int) = Color.red(pixel) > 180 && Color.blue(pixel) < 80

    private fun isBlue(pixel: Int) = Color.blue(pixel) > 180 && Color.red(pixel) < 80

    @Test
    fun aCoverWithinTheLimitsIsUploadedAsPicked() {
        val file = image("small.jpg", 800, 1200)
        val image = ready(file)
        assertArrayEquals(file.readBytes(), image.bytes)
        assertEquals(800, image.width)
        assertEquals(1200, image.height)
    }

    @Test
    fun aLargePhotoIsScaledTo1600AndReencodedUnderTheLimit() {
        val image = ready(image("large.jpg", 4800, 3600))
        assertEquals("image/jpeg", image.mediaType)
        assertEquals(1600, image.width)
        assertEquals(1200, image.height)
        assertTrue(image.bytes.size <= CoverRules.MAX_BYTES)
        val bitmap = decode(image)
        assertEquals(1600, bitmap.width)
        assertTrue(isRed(bitmap.getPixel(100, 600)))
        assertTrue(isBlue(bitmap.getPixel(1500, 600)))
    }

    @Test
    fun exifOrientationSixIsTurnedUpright() {
        // A portrait phone photo: landscape pixels with Orientation 6 (rotate 90° clockwise to view).
        val file = image("rotated.jpg", 4800, 3600)
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val image = ready(file)
        assertEquals(1200, image.width)
        assertEquals(1600, image.height)
        val bitmap = decode(image)
        assertEquals(1200, bitmap.width)
        assertEquals(1600, bitmap.height)
        // Turned clockwise, the red left half is now on top and the blue right half at the bottom.
        assertTrue(isRed(bitmap.getPixel(600, 100)))
        assertTrue(isBlue(bitmap.getPixel(600, 1500)))
    }

    @Test
    fun transparentAreasBecomeWhite() {
        val image = ready(image("clear.png", 4200, 300, Bitmap.CompressFormat.PNG, transparent = true))
        assertEquals("image/jpeg", image.mediaType)
        assertTrue(image.width <= CoverRules.MAX_SIDE)
        assertTrue(image.height >= CoverRules.MIN_SIDE)
        val pixel = decode(image).getPixel(image.width / 2, image.height / 2)
        assertTrue(
            "expected white, got ${Integer.toHexString(pixel)}",
            Color.red(pixel) > 240 && Color.blue(pixel) > 240,
        )
    }

    @Test
    fun anImageLongerThanTwentyToOneIsNotResized() {
        val image = ready(image("strip.jpg", 8400, 300))
        assertEquals(8400, image.width)
        assertEquals(300, image.height)
    }

    @Test
    fun aFileThatIsNotAnImageIsUnreadable() {
        val file = File(context.cacheDir, "note.jpg").also { files += it }
        file.writeText("not an image")
        assertEquals(PickedImage.Unreadable, read(file))
    }

    private companion object {
        const val QUALITY = 95
    }
}
