package fr.yeuxlutin.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** Aperçus des yeux, dessinés avec les mêmes formes que la figurine. */
object Yeux {
    val noms = listOf("Neutre", "Heureux", "Joie", "Colère", "Triste", "Pétillant", "Surpris", "Endormi", "Méfiant", "Clin d’œil")

    const val COTE = 240
    private const val FIN = 2
    private const val BLANC = 0xFFFFFF
    private const val JOIE = 2
    private const val PETILLANT = 5
    private const val CLIN = 9

    // demi-largeur, demi-hauteur, paupière haute, pente, paupière basse, courbe, iris, pupille
    private val formes = arrayOf(
        floatArrayOf(42f, 54f, -64f, 0f, 64f, 30f, 25f, 13f),
        floatArrayOf(45f, 52f, -64f, 0f, 20f, 13f, 27f, 16f),
        floatArrayOf(44f, 48f, -64f, 0f, -22f, 52f, 0f, 0f),
        floatArrayOf(45f, 50f, -20f, 20f, 40f, 20f, 20f, 9f),
        floatArrayOf(42f, 50f, -24f, -16f, 64f, 30f, 26f, 17f),
        floatArrayOf(46f, 58f, -64f, 0f, 64f, 30f, 36f, 28f),
        floatArrayOf(46f, 62f, -64f, 0f, 64f, 30f, 15f, 7f),
        floatArrayOf(44f, 46f, 6f, 0f, 64f, 30f, 24f, 13f),
        floatArrayOf(45f, 48f, -14f, 5f, 18f, 8f, 20f, 10f),
        floatArrayOf(44f, 54f, -64f, 0f, 40f, 40f, 26f, 15f)
    )
    private val iris = intArrayOf(0x2992FF, 0x29B25A, 0x29B25A, 0xE61010, 0x194DA5, 0x943CE6, 0x2992FF, 0x194DA5, 0xD68E00, 0x29B25A)
    private val regard = arrayOf(0 to 0, 0 to 0, 0 to 0, 0 to 6, 0 to 9, 0 to 0, 0 to 0, 0 to 14, 12 to 2, 0 to 0)

    /** Image carrée de 240 pixels de côté, en ARGB. */
    fun dessine(numero: Int): IntArray {
        val grand = COTE * FIN
        val lignes = IntArray(grand * grand)
        for (cote in 0..1) {
            val forme = formes[if (numero == CLIN && cote == 1) JOIE else numero]
            for (y in 0 until grand) {
                val dy = (y + 0.5f) / FIN - 112f
                ligne(lignes, y * grand, if (cote == 0) 71f else 169f, forme, if (cote == 0) forme[3] else -forme[3], dy, numero)
            }
        }
        return IntArray(COTE * COTE) { i ->
            val x = i % COTE * FIN
            val y = i / COTE * FIN
            var r = 0
            var v = 0
            var b = 0
            for (j in 0 until FIN) for (k in 0 until FIN) {
                val c = lignes[(y + j) * grand + x + k]
                r += c shr 16 and 255
                v += c shr 8 and 255
                b += c and 255
            }
            val n = FIN * FIN
            (255 shl 24) or (r / n shl 16) or (v / n shl 8) or (b / n)
        }
    }

    private fun ligne(l: IntArray, debut: Int, centre: Float, p: FloatArray, pente: Float, dy: Float, numero: Int) {
        if (abs(dy) >= p[1]) return
        val w = p[0] * sqrt(1 - dy * dy / (p[1] * p[1]))
        var a = -w
        var b = w
        val d = (dy - p[2]) * 32
        when {
            pente == 0f -> if (d < 0) return
            pente > 0 -> b = minOf(b, d / pente)
            else -> a = maxOf(a, d / pente)
        }
        if (a >= b) return

        fun segment(x0: Float, x1: Float, couleur: Int, a: Float, b: Float) {
            val i0 = ceil((maxOf(x0, a) + centre) * FIN - 0.5f).toInt().coerceAtLeast(0)
            val i1 = ceil((minOf(x1, b) + centre) * FIN - 0.5f).toInt().coerceAtMost(COTE * FIN)
            for (i in i0 until i1) l[debut + i] = couleur
        }

        fun disque(cx: Float, h: Float, r: Float, couleur: Int) {
            if (abs(h) < r) sqrt(r * r - h * h).let { segment(cx - it, cx + it, couleur, a, b) }
        }

        fun etoile(cx: Float, h: Float, r: Float) {
            if (abs(h) < r) (1 - abs(h) / r).let { k -> (r * k * k * k * k).let { segment(cx - it, cx + it, BLANC, a, b) } }
        }

        segment(a, b, BLANC, a, b)
        val (rx, ry) = regard[numero]
        val gx = rx.toFloat()
        val ey = dy - ry
        val taille = p[6]
        disque(gx, ey, taille, iris[numero])
        disque(gx, ey, p[7], 0)
        if (numero == PETILLANT) {
            etoile(gx - 10, ey + 9, 13f)
            etoile(gx + 12, ey - 11, 8f)
            disque(gx + 13, ey + 13, 3f, BLANC)
        } else if (taille > 6) {
            disque(gx - taille / 3, ey + taille / 3, taille / 5 + 1, BLANC)
            disque(gx + taille / 3, ey - taille / 3, taille / 10 + 1, BLANC)
        }
        val bas = dy - p[4]
        if (bas >= 0) {
            val h = if (bas >= p[5]) p[0] + 1 else p[0] * sqrt(bas / p[5])
            segment(-h, h, 0, -h, h)
        }
    }
}
