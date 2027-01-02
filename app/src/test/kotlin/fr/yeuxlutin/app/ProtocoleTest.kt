package fr.yeuxlutin.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.crypto.spec.SecretKeySpec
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
        val p = Protocole.Pause(Protocole.Pause.Genre.REGULIER, 300, 10)
        val o = byteArrayOf(3, 1, 3, 20, 0, 96, 2, 4, 2, 2, 0x2C, 1, 10, 0)
        assertEquals(Protocole.Etat(Protocole.Mode.YEUX, 3, listOf(4, 2), p), Protocole.litEtat(o))
        assertArrayEquals(byteArrayOf(8, 2, 0x2C, 1, 10, 0), Protocole.pause(p))
        assertNull(Protocole.litEtat(o.copyOf(13)))
        assertNull(Protocole.litEtat(byteArrayOf(2) + o.copyOfRange(1, o.size)))
        assertNull(Protocole.litEtat(ByteArray(0)))
    }

    @Test
    fun reseau() {
        assertArrayEquals(byteArrayOf(0x21, 2) + "ab".toByteArray() + 8 + "motdepas".toByteArray(), Protocole.wifi("ab", "motdepas"))
        assertThrows(IllegalArgumentException::class.java) { Protocole.wifi("ab", "court") }
        val r = Protocole.litReseau(byteArrayOf(1, 2, 3, 2) + "ab".toByteArray())!!
        assertEquals(Protocole.Reseau(true, Protocole.Reseau.Lien.RELIE, Protocole.Reseau.Lien.ECHEC, "ab"), r)
        assertNull(Protocole.litReseau(byteArrayOf(1, 2, 3, 9, 0)))
        assertEquals(listOf("ab", "c"), Protocole.litListeWifi(byteArrayOf(2) + "ab".toByteArray() + 1 + "c".toByteArray() + 30))
        // Paris, le 2 janvier 2027 : +1 h, puis +2 h le 28 mars à 1 h UTC .
        val f = Protocole.fuseau(ZoneId.of("Europe/Paris"), Instant.parse("2027-01-02T00:00:00Z"))
        val n = ByteBuffer.wrap(f, 1, 12).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(3600, Instant.parse("2027-03-28T01:00:00Z").epochSecond.toInt(), 7200), List(3) { n.getInt() })
        assertTrue(listOf("ntfy.sh", "ntfy.ma-maison.fr").all(Relais::serveurValide))
        assertTrue(listOf("", "ntfy", "https://ntfy.sh", "a.b/c", "a.b:80", "a b.fr", "x.fr\r\nHost: y").none(Relais::serveurValide))
    }

    @Test
    fun sceau() {
        val cle = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val m = Sceau.ferme(cle, Sceau.ORDRE, 77, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), Sceau.ouvre(cle, Sceau.ORDRE, 77, m))
        assertNull(Sceau.ouvre(cle, Sceau.REPONSE, 77, m))
        assertNull(Sceau.ouvre(cle, Sceau.ORDRE, 78, m))
        for (i in m.indices) assertNull(Sceau.ouvre(cle, Sceau.ORDRE, 77, m.clone().also { it[i] = (it[i] + 1).toByte() }))
        assertNull(Sceau.ouvre(cle, Sceau.ORDRE, 77, ByteArray(5)))
        assertArrayEquals(m, Sceau.deTexte(Sceau.enTexte(m)))
        // Message fabriqué hors de l'application, aussi vérifié par le programme de la figurine.
        assertArrayEquals(byteArrayOf(3), Sceau.ouvre(cle, Sceau.ORDRE, 1798848000000, Sceau.deTexte("AQAwstOiAQAAZGVmZ2hpamtsbW5vS1iGtpdd5B1C64tpRKBO99A")!!))
    }

    @Test
    fun relais() {
        val r = """{"id":"x","event":"message","attachment":{"name":"a.bin","url":"https://ntfy.sh/file/AbC123.bin"}}"""
        assertEquals("/file/AbC123.bin", Relais.chemin(r, "ntfy.sh"))
        assertNull(Relais.chemin(r, "autre.fr"))
        assertNull(Relais.chemin("""{"url":"https://ntfy.sh/file/../secret"}""", "ntfy.sh"))
        assertEquals("salut", Relais.champ("""{"event":"message","message":"salut"}""", "message"))
    }

    @Test
    fun texteDansLeRond() {
        // Largeur simplifiée : chaque lettre prend 0,6 fois la taille.
        val largeur = { t: String, taille: Float -> Ecriteau.lettres(t).size * taille * 0.6f }
        for (t in listOf("Oui", "Joyeux anniversaire Papi", "a\nb\n\nc", "anticonstitutionnellement", "Bonjour à tous, je vous souhaite une très bonne année 2027 et une excellente santé. Mickaël", "mot ".repeat(30), "x".repeat(120))) {
            val m = Ecriteau.place(t, 112f, largeur)
            assertTrue(t, m.taille >= 10f)
            m.lignes.forEachIndexed { i, l -> assertTrue(l, largeur(l, m.taille) <= Ecriteau.libre(i, m.lignes.size, m.taille, 112f)) }
            assertEquals(t.filterNot(Char::isWhitespace), m.lignes.joinToString("").filterNot(Char::isWhitespace))
        }
        assertTrue(Ecriteau.place("Oui", 112f, largeur).taille >= 80f)
        assertEquals(listOf("Joyeux", "Noël"), Ecriteau.place("Joyeux Noël", 112f, largeur).lignes)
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
