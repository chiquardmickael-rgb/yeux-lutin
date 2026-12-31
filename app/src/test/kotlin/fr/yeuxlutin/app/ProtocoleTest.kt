package fr.yeuxlutin.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDateTime
import kotlin.math.hypot

class ProtocoleTest {
    @Test
    fun ordres() {
        assertArrayEquals(byteArrayOf(2, 1, 9), Protocole.yeux(listOf(1, 9)))
        // 31/12/2026 à 23:59:59,250 : 86 399 s depuis minuit, 1 s avant 2027 (0x07EB)
        assertArrayEquals(
            byteArrayOf(4, 0x7F, 0x51, 1, 0, 1, 0, 0, 0, 0xEB.toByte(), 7, 0xFA.toByte(), 0),
            Protocole.regleHeure(LocalDateTime.of(2026, 12, 31, 23, 59, 59, 250_000_000))
        )
        // CRC-32 de « 123456789 » : 0xCBF43926, valeur de référence publique.
        assertArrayEquals(
            byteArrayOf(0x11, 9, 0, 0, 0, 0x26, 0x39, 0xF4.toByte(), 0xCB.toByte()),
            Protocole.photo("123456789".toByteArray())
        )
    }

    @Test
    fun yeuxInconnusRefuses() {
        assertThrows(IllegalArgumentException::class.java) { Protocole.yeux(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { Protocole.yeux(listOf(10)) }
    }

    @Test
    fun etat() {
        assertEquals(Protocole.Etat(Protocole.Mode.YEUX, 3, listOf(4, 2)), Protocole.litEtat(byteArrayOf(1, 1, 3, 20, 0, 96, 2, 4, 2)))
        assertNull(Protocole.litEtat(byteArrayOf(1, 1, 3, 20, 0, 96, 5, 4)))
        assertNull(Protocole.litEtat(byteArrayOf(1, 9, 0, 0, 0, 0, 0)))
        assertNull(Protocole.litEtat(ByteArray(0)))
    }

    @Test
    fun nouvelAn() {
        fun a(j: Int, m: Int, an: Int, h: Int, mn: Int, s: Int) = NouvelAn(LocalDateTime.of(an, m, j, h, mn, s, 999_000_000))
        a(31, 12, 2026, 14, 50, 0).let {
            assertEquals(2027, it.annee)
            assertEquals(33000, it.secondes)
            assertEquals("9 h 10 min", it.attente)
        }
        a(1, 1, 2027, 0, 10, 0).let {
            assertEquals(2027, it.annee)
            assertEquals(-600, it.secondes)
            assertNull(it.attente)
        }
        assertEquals(0, a(1, 1, 2027, 0, 0, 0).secondes)
        assertEquals(2028, a(2, 1, 2027, 0, 0, 0).annee)
        assertEquals(364 * 86400, a(2, 1, 2027, 0, 0, 0).secondes)
    }

    @Test
    fun cadrage() {
        val paysage = Cadrage.Taille(900, 600)
        assertEquals(240f, 600 * Cadrage.remplit(paysage).echelle, 0.01f)
        // En entier : les coins touchent juste le bord du rond.
        val e = Cadrage.entiere(paysage).echelle
        assertEquals(120f, hypot(450 * e, 300 * e), 0.01f)
        // Le point sous les doigts reste sous les doigts.
        val avant = Cadrage.remplit(paysage)
        val apres = avant.bouge(paysage, 2f, 50f, -30f, 0f, 0f)
        assertEquals((50 - avant.dx) / avant.echelle, (50 - apres.dx) / apres.echelle, 0.01f)
        assertEquals((-30 - avant.dy) / avant.echelle, (-30 - apres.dy) / apres.echelle, 0.01f)
        // Ni perdue hors du rond, ni zoomée sans fin.
        val loin = avant.bouge(paysage, 1f, 0f, 0f, 5000f, -5000f)
        assertEquals(450 * avant.echelle, loin.dx, 0.01f)
        assertEquals(-300 * avant.echelle, loin.dy, 0.01f)
        assertEquals(Cadrage.maximum(paysage), avant.bouge(paysage, 100f, 0f, 0f, 0f, 0f).echelle, 0.001f)
        assertEquals(Cadrage.minimum(paysage), avant.bouge(paysage, 0.001f, 0f, 0f, 0f, 0f).echelle, 0.001f)
    }

    @Test
    fun chaquePaireSeDessineDansLeRond() {
        val images = Yeux.noms.indices.map(Yeux::dessine)
        for (image in images) {
            val clairs = image.indices.filter { image[it] and 0xFFFFFF != 0 }
            assertEquals(Yeux.COTE * Yeux.COTE, image.size)
            assert(clairs.size > 1500)
            for (i in clairs) {
                val x = i % 240 - 119.5
                val y = i / 240 - 119.5
                assert(x * x + y * y < 120 * 120)
            }
        }
        assertEquals(images.size, images.map { it.contentHashCode() }.toSet().size)
    }
}
