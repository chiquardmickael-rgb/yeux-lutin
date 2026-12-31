package fr.yeuxlutin.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** Photo prête pour l'écran rond : le centre, en 240 x 240. */
class Photo(val image: Bitmap, val jpeg: ByteArray)

object Photos {
    private const val COTE = Protocole.COTE

    /** Lit la photo dans le bon sens, garde le carré central. Lève une exception si elle est illisible. */
    fun prepare(resolver: ContentResolver, uri: Uri): Photo {
        val lue = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decodeur, info, _ ->
            decodeur.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (l, h) = info.size.width to info.size.height
            val echelle = max(COTE.toFloat() / l, COTE.toFloat() / h)
            val nl = max(COTE, Math.round(l * echelle))
            val nh = max(COTE, Math.round(h * echelle))
            decodeur.setTargetSize(nl, nh)
            val x = (nl - COTE) / 2
            val y = (nh - COTE) / 2
            decodeur.crop = Rect(x, y, x + COTE, y + COTE)
        }
        // Fond noir sous les images transparentes.
        val image = Bitmap.createBitmap(COTE, COTE, Bitmap.Config.ARGB_8888)
        Canvas(image).apply {
            drawColor(Color.BLACK)
            drawBitmap(lue, 0f, 0f, null)
        }
        return Photo(image, compresse(image))
    }

    private fun compresse(image: Bitmap): ByteArray {
        for (qualite in 92 downTo 20 step 8) {
            val sortie = ByteArrayOutputStream()
            image.compress(Bitmap.CompressFormat.JPEG, qualite, sortie)
            if (sortie.size() <= Protocole.MAX_OCTETS) return sortie.toByteArray()
        }
        error("Photo trop lourde")
    }
}
