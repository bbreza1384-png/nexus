package app.nexusvpn.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

private const val MAX_SIDE = 2048

/** The text of the QR code in a picture, or null when there is none or the picture cannot be read. */
internal fun readQrImage(context: Context, uri: Uri): String? = runCatching {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    // Large photos are scaled down so they fit in memory.
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > MAX_SIDE) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return@runCatching null
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
    val hints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )
    MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
}.getOrNull()
