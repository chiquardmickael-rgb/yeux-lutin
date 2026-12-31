package fr.yeuxlutin.app

import kotlin.math.hypot
import kotlin.math.max

/**
 * Place d'une image dans l'écran rond de 240 pixels.
 * [echelle] : pixels d'écran par pixel d'image. [dx], [dy] : décalage du centre de l'image, en pixels d'écran.
 */
data class Cadrage(val echelle: Float, val dx: Float = 0f, val dy: Float = 0f) {

    /** Zoom et déplacement au doigt, autour du point ([x], [y]) mesuré depuis le centre du rond. */
    fun bouge(image: Taille, facteur: Float, x: Float, y: Float, px: Float, py: Float): Cadrage {
        val e = (echelle * facteur).coerceIn(minimum(image), maximum(image))
        val f = e / echelle
        return Cadrage(e, x + (dx - x) * f + px, y + (dy - y) * f + py).borne(image)
    }

    /** Le centre du rond reste toujours sur l'image : elle ne peut pas se perdre. */
    private fun borne(image: Taille): Cadrage {
        val mx = image.largeur * echelle / 2
        val my = image.hauteur * echelle / 2
        return copy(dx = dx.coerceIn(-mx, mx), dy = dy.coerceIn(-my, my))
    }

    data class Taille(val largeur: Int, val hauteur: Int)

    companion object {
        private const val COTE = Protocole.COTE.toFloat()

        /** L'image couvre tout le rond : ses bords sont coupés. */
        fun remplit(image: Taille) = Cadrage(max(COTE / image.largeur, COTE / image.hauteur))

        /** L'image entière tient dans le rond, coins compris. */
        fun entiere(image: Taille) = Cadrage(minimum(image))

        fun minimum(image: Taille) = COTE / hypot(image.largeur.toFloat(), image.hauteur.toFloat())
        fun maximum(image: Taille) = remplit(image).echelle * 5
    }
}
