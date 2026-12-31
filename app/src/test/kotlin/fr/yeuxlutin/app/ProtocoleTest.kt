package fr.yeuxlutin.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProtocoleTest {
    @Test
    fun ordres() {
        assertArrayEquals(byteArrayOf(2, 1, 9), Protocole.yeux(listOf(1, 9)))
        assertArrayEquals(byteArrayOf(4, 0x7F, 0x51, 1, 0), Protocole.regleHeure(86399))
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
