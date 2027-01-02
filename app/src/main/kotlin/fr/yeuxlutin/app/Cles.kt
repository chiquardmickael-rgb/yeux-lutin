package fr.yeuxlutin.app

import android.content.Context
import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import androidx.core.content.edit
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Clés partagées avec la figurine. Une fois dans le coffre d'Android, elles ne peuvent plus en sortir. */
class Cles(contexte: Context) {
    private val coffre = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val reglages = contexte.getSharedPreferences("relais", Context.MODE_PRIVATE)

    val serveur: String get() = reglages.getString("serveur", null) ?: SERVEUR
    val sujet: String? get() = reglages.getString("sujet", null)?.takeIf { coffre.containsAlias(ORDRE) && coffre.containsAlias(REPONSE) }

    fun cleOrdre() = coffre.getKey(ORDRE, null) as? SecretKey
    fun cleReponse() = coffre.getKey(REPONSE, null) as? SecretKey

    /** Toujours plus grand que le précédent : la figurine refuse un numéro déjà vu. */
    @Synchronized
    fun compteur(): Long {
        val n = maxOf(System.currentTimeMillis(), reglages.getLong("compteur", 0) + 1)
        reglages.edit(commit = true) { putLong("compteur", n) }
        return n
    }

    /** Tire de nouvelles clés, les confie à la figurine en Bluetooth, puis les range si elle a accepté. */
    suspend fun renouvelle(serveur: String, confie: suspend (ByteArray) -> Unit) {
        val alea = SecureRandom()
        val ordre = ByteArray(32).also(alea::nextBytes)
        val reponse = ByteArray(32).also(alea::nextBytes)
        val sujet = ByteArray(16).also(alea::nextBytes)
        try {
            confie(Protocole.internet(ordre, reponse, sujet, serveur))
            range(ORDRE, ordre, KeyProperties.PURPOSE_ENCRYPT)
            range(REPONSE, reponse, KeyProperties.PURPOSE_DECRYPT)
            reglages.edit(commit = true) {
                putString("serveur", serveur)
                putString("sujet", sujet.joinToString("") { "%02x".format(it) })
            }
        } finally {
            ordre.fill(0)
            reponse.fill(0)
        }
    }

    private fun range(nom: String, cle: ByteArray, usage: Int) {
        val protection = KeyProtection.Builder(usage)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        coffre.setEntry(nom, KeyStore.SecretKeyEntry(SecretKeySpec(cle, "AES")), protection)
    }

    fun efface() {
        for (nom in listOf(ORDRE, REPONSE)) if (coffre.containsAlias(nom)) coffre.deleteEntry(nom)
        reglages.edit(commit = true) {
            remove("sujet")
            remove("serveur")
        }
    }

    companion object {
        const val SERVEUR = "ntfy.sh"
        private const val ORDRE = "lutin.ordre"
        private const val REPONSE = "lutin.reponse"
    }
}
