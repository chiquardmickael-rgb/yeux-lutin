package fr.yeuxlutin.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import javax.crypto.spec.SecretKeySpec

/** Le vrai coffre d'Android, sur émulateur. Aucun réseau. */
@RunWith(AndroidJUnit4::class)
class CoffreTest {
    private val cles = Cles(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun renouvelle(): ByteArray = runBlocking {
        lateinit var envoye: ByteArray
        cles.renouvelle("ntfy.sh") { envoye = it.clone() }
        envoye
    }

    @Test
    fun clesPartageesAvecLaFigurine() {
        val envoye = renouvelle()
        assertEquals(0x23, envoye[0].toInt())
        assertEquals("ntfy.sh", String(envoye, 81, envoye.size - 81))
        assertEquals(envoye.copyOfRange(65, 81).joinToString("") { "%02x".format(it) }, cles.sujet)
        val ordre = SecretKeySpec(envoye, 1, 32, "AES")
        val reponse = SecretKeySpec(envoye, 33, 32, "AES")

        // Du téléphone à la figurine, petit ordre puis gros album.
        for (taille in listOf(1, 500_000)) {
            val clair = ByteArray(taille) { (it * 7).toByte() }
            val n = cles.compteur()
            assertArrayEquals(clair, Sceau.ouvre(ordre, Sceau.ORDRE, n, Sceau.ferme(cles.cleOrdre()!!, Sceau.ORDRE, n, clair)))
        }
        // De la figurine au téléphone.
        val m = Sceau.ferme(reponse, Sceau.REPONSE, 5, byteArrayOf(0, 9))
        assertArrayEquals(byteArrayOf(0, 9), Sceau.ouvre(cles.cleReponse()!!, Sceau.REPONSE, 5, m))
        m[m.size - 1] = (m[m.size - 1] + 1).toByte()
        assertNull(Sceau.ouvre(cles.cleReponse()!!, Sceau.REPONSE, 5, m))

        // Les clés ne ressortent pas du coffre, le compteur ne recule jamais.
        assertNull(cles.cleOrdre()!!.encoded)
        val a = cles.compteur()
        assertTrue(cles.compteur() > a)

        assertNotEquals(envoye.toList(), renouvelle().toList())
        cles.efface()
        assertNull(cles.sujet)
        assertNull(cles.cleOrdre())
    }

    @Test
    fun unRefusGardeLesAnciennesCles() {
        renouvelle()
        val sujet = cles.sujet
        runCatching { runBlocking { cles.renouvelle("autre.fr") { throw Refus() } } }
        assertEquals(sujet, cles.sujet)
        assertEquals("ntfy.sh", cles.serveur)
        cles.efface()
    }
}
