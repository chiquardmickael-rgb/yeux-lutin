package fr.yeuxlutin.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Texte placé dans le rond : la plus grande taille qui tient, lignes coupées selon la largeur disponible. */
object Ecriteau {
    const val MAX_LETTRES = 120
    private const val INTERLIGNE = 1.16f

    data class MiseEnPage(val taille: Float, val lignes: List<String>)

    /** [largeur] donne la largeur d'un texte à une taille donnée. */
    fun place(texte: String, rayon: Float, largeur: (String, Float) -> Float): MiseEnPage {
        val paragraphes = texte.trim().lines().map { it.trim() }
        var taille = 110f
        while (taille > 8f) {
            // Un mot n'est coupé que s'il est impossible de le garder entier à une taille lisible.
            lignes(paragraphes, taille, rayon, coupe = taille <= 24f, largeur)?.let { return MiseEnPage(taille, it) }
            taille -= if (taille > 40f) 2f else 1f
        }
        return MiseEnPage(8f, paragraphes)
    }

    /** Largeur libre dans le rond pour la ligne [i] sur [n]. */
    fun libre(i: Int, n: Int, taille: Float, rayon: Float): Float {
        val y = abs((i - (n - 1) / 2f) * taille * INTERLIGNE) + taille * 0.45f
        return if (y >= rayon) 0f else 2 * sqrt(rayon * rayon - y * y)
    }

    private fun lignes(paragraphes: List<String>, taille: Float, rayon: Float, coupe: Boolean, largeur: (String, Float) -> Float): List<String>? {
        val maximum = (2 * rayon / (taille * INTERLIGNE)).toInt() + 1
        for (n in paragraphes.size..maximum) remplit(paragraphes, n, taille, rayon, coupe, largeur)?.let { return it }
        return null
    }

    private fun remplit(paragraphes: List<String>, n: Int, taille: Float, rayon: Float, coupe: Boolean, largeur: (String, Float) -> Float): List<String>? {
        val lignes = mutableListOf<String>()
        fun tient(t: String) = largeur(t, taille) <= libre(lignes.size, n, taille, rayon)
        for (p in paragraphes) {
            var ligne = ""
            val mots = ArrayDeque(p.split(Regex("\\s+")))
            while (mots.isNotEmpty()) {
                if (lignes.size >= n) return null
                val mot = mots.removeFirst()
                val essai = if (ligne.isEmpty()) mot else "$ligne $mot"
                if (tient(essai)) { ligne = essai; continue }
                if (ligne.isNotEmpty()) {
                    lignes += ligne
                    ligne = ""
                    mots.addFirst(mot)
                    continue
                }
                if (!coupe) return null
                val debut = lettres(mot).runningReduce(String::plus).lastOrNull(::tient) ?: return null
                lignes += debut
                mots.addFirst(mot.removePrefix(debut))
            }
            if (lignes.size >= n) return null
            lignes += ligne
        }
        return lignes.takeIf { it.size == n }
    }

    /** Lettres telles qu'on les voit : une emoticône composée reste entière. */
    fun lettres(t: String): List<String> {
        val b = BreakIterator.getCharacterInstance().apply { setText(t) }
        val bornes = generateSequence(b.first()) { b.next().takeIf { it != BreakIterator.DONE } }.toList()
        return bornes.zipWithNext { a, z -> t.substring(a, z) }
    }

    fun dessine(texte: String, encre: Int, fond: Int, decor: String): Bitmap {
        val image = Bitmap.createBitmap(Protocole.COTE, Protocole.COTE, Bitmap.Config.ARGB_8888)
        val toile = Canvas(image)
        toile.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = fond
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        toile.drawCircle(120f, 120f, 120f, p)
        p.color = encre
        if (decor.isNotEmpty()) {
            p.textSize = 26f
            val milieu = (p.ascent() + p.descent()) / 2
            for (i in 0 until 14) {
                val a = Math.PI * 2 * i / 14
                toile.drawText(decor, 120f + 101 * sin(a).toFloat(), 120f - 101 * cos(a).toFloat() - milieu, p)
            }
        }
        if (texte.isBlank()) return image
        val m = place(texte, if (decor.isEmpty()) 112f else 84f) { t, taille -> p.textSize = taille; p.measureText(t) }
        p.textSize = m.taille
        val milieu = (p.ascent() + p.descent()) / 2
        m.lignes.forEachIndexed { i, ligne ->
            toile.drawText(ligne, 120f, 120f + (i - (m.lignes.size - 1) / 2f) * m.taille * INTERLIGNE - milieu, p)
        }
        return image
    }
}
