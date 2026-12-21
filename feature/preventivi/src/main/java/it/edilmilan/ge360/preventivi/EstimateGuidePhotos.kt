package it.edilmilan.ge360.preventivi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri

/** Lettura temporanea delle sole immagini scelte per questa anteprima. */
internal object EstimateGuidePhotos {
    fun read(context: Context, uri: Uri): Bitmap {
        require(uri.scheme == "content") { "Seleziona una foto dal dispositivo" }
        fun stream() = context.contentResolver.openInputStream(uri) ?: error("Foto non disponibile")
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outWidth > 0 && opts.outHeight > 0) { "Formato immagine non supportato" }
        opts.inJustDecodeBounds = false
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 1400)
            opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
        val rotation = runCatching { stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
        val image = stream().use { BitmapFactory.decodeStream(it, null, opts) } ?: error("Foto illeggibile")
        val transform = Matrix().apply {
            when (rotation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        if (transform.isIdentity) return image
        return Bitmap.createBitmap(image, 0, 0, image.width, image.height, transform, true).also { if (it !== image) image.recycle() }
    }
}
