package fr.yeuxlutin.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** Image de la galerie et sa place dans le rond. */
data class Photo(val image: Bitmap, val cadrage: Cadrage) {
    val taille get() = Cadrage.Taille(image.width, image.height)
}

object Photos {
    private const val COTE = Protocole.COTE

    /** Assez fin pour zoomer, assez petit pour en garder vingt en mémoire. */
    private const val GRAND_COTE = 900

    /** Lit l'image entière, dans le bon sens. Lève une exception si elle est illisible. */
    fun prepare(resolver: ContentResolver, uri: Uri): Photo {
        val lue = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decodeur, info, _ ->
            decodeur.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val reduction = min(1f, GRAND_COTE.toFloat() / max(info.size.width, info.size.height))
            decodeur.setTargetSize(max(1, Math.round(info.size.width * reduction)), max(1, Math.round(info.size.height * reduction)))
        }
        return Photo(lue, Cadrage.remplit(Cadrage.Taille(lue.width, lue.height)))
    }

    /** Dessine l'image comme la figurine la montrera, sur fond noir, puis la compresse. */
    fun jpeg(photo: Photo): ByteArray {
        val sortie = Bitmap.createBitmap(COTE, COTE, Bitmap.Config.ARGB_8888)
        val c = photo.cadrage
        val x = COTE / 2f + c.dx
        val y = COTE / 2f + c.dy
        val l = photo.image.width * c.echelle / 2
        val h = photo.image.height * c.echelle / 2
        Canvas(sortie).apply {
            drawColor(Color.BLACK)
            drawBitmap(reduite(photo.image, c.echelle), null, RectF(x - l, y - h, x + l, y + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return compresse(sortie)
    }

    /** Réduit par moitiés : une réduction trop forte en une fois ferait scintiller les détails. */
    private fun reduite(image: Bitmap, echelle: Float): Bitmap {
        var b = image
        var e = echelle
        while (e < 0.5f && b.width > 1 && b.height > 1) {
            b = Bitmap.createScaledBitmap(b, max(1, b.width / 2), max(1, b.height / 2), true)
            e *= 2
        }
        return b
    }

    private fun compresse(image: Bitmap): ByteArray {
        for (qualite in 92 downTo 20 step 8) {
            val sortie = ByteArrayOutputStream()
            image.compress(Bitmap.CompressFormat.JPEG, qualite, sortie)
            if (sortie.size() <= Protocole.MAX_OCTETS) return sortie.toByteArray()
        }
        throw Panne("Une image est trop détaillée pour la figurine. Essaie un autre cadrage.")
    }
}
