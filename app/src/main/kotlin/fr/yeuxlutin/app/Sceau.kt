package fr.yeuxlutin.app

import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Messages illisibles et infalsifiables pour le relais : AES-256-GCM.
 * Forme : version 1, compteur (8 octets), aléa (12), contenu, sceau (16).
 * L'usage et le compteur sont scellés avec le contenu : voir docs/SECURITE.md.
 */
object Sceau {
    const val ORDRE = 'o'
    const val FICHIER = 'f'
    const val REPONSE = 'r'
    private const val ENTETE = 1 + 8 + 12

    private fun nombre(v: Long) = ByteArray(8) { (v shr (8 * it)).toByte() }
    private fun etiquette(usage: Char, compteur: ByteArray) = "lutin1$usage".toByteArray() + compteur

    fun ferme(cle: SecretKey, usage: Char, compteur: Long, clair: ByteArray): ByteArray {
        // L'aléa est tiré par le coffre du téléphone, jamais choisi par l'application.
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, cle) }
        check(c.iv.size == 12)
        c.updateAAD(etiquette(usage, nombre(compteur)))
        return byteArrayOf(1) + nombre(compteur) + c.iv + c.doFinal(clair)
    }

    /** Le contenu, ou rien si le message n'est pas authentique ou répond à un autre ordre. */
    fun ouvre(cle: SecretKey, usage: Char, compteur: Long, message: ByteArray): ByteArray? {
        if (message.size <= ENTETE + 16 || message[0].toInt() != 1) return null
        val n = message.copyOfRange(1, 9)
        if (!n.contentEquals(nombre(compteur))) return null
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, cle, GCMParameterSpec(128, message, 9, 12))
                updateAAD(etiquette(usage, n))
                doFinal(message, ENTETE, message.size - ENTETE)
            }
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun enTexte(o: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(o)
    fun deTexte(t: String): ByteArray? = runCatching { Base64.getUrlDecoder().decode(t) }.getOrNull()
}
