package fr.yeuxlutin.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** Ce que l'application demande à la figurine, quel que soit le chemin. */
interface Voie {
    /** Renvoie la suite de la réponse : l'état de la figurine, ou le détail demandé. */
    suspend fun ordre(o: ByteArray): ByteArray
    suspend fun photos(photos: List<ByteArray>, avance: (Float) -> Unit)
}

/**
 * Commande à distance. Le relais (ntfy.sh, ou un autre serveur ntfy) fait passer des messages
 * qu'il ne peut ni lire ni modifier. La figurine vient les chercher elle-même.
 */
class Relais(private val cles: Cles) : Voie {
    private val verrou = Mutex()

    override suspend fun ordre(o: ByteArray) = verrou.withLock { envoie(o, cles.compteur()) }

    override suspend fun photos(photos: List<ByteArray>, avance: (Float) -> Unit) = verrou.withLock {
        val compteur = cles.compteur()
        val album = Protocole.albumDistant(photos)
        val scelle = withContext(Dispatchers.Default) { Sceau.ferme(cle(), Sceau.FICHIER, compteur, album) }
        avance(0.1f)
        val reponse = publie("f", scelle, fichier = true)
        val chemin = Relais.chemin(reponse, cles.serveur) ?: throw Panne("Le relais n’a pas gardé les images. Réessaie plus tard.")
        avance(0.6f)
        envoie(Protocole.ordreAlbum(scelle.size, chemin), compteur)
        avance(1f)
    }

    private fun cle() = cles.cleOrdre() ?: throw Panne(PAS_REGLE)
    private fun adresse(suite: String) = URL("https://${cles.serveur}/lutin${cles.sujet ?: throw Panne(PAS_REGLE)}$suite")

    private suspend fun envoie(o: ByteArray, compteur: Long): ByteArray {
        publie("o", Sceau.enTexte(Sceau.ferme(cle(), Sceau.ORDRE, compteur, o)).toByteArray(), fichier = false)
        val r = attend(compteur) ?: throw Panne("La figurine n’a pas répondu. Vérifie qu’elle est branchée et que son Wi-Fi fonctionne.")
        verifie(r[0].toInt())
        return r.copyOfRange(1, r.size)
    }

    private suspend fun publie(voie: String, corps: ByteArray, fichier: Boolean): String = internet {
        val c = adresse(voie).openConnection() as HttpURLConnection
        try {
            c.requestMethod = if (fichier) "PUT" else "POST"
            c.doOutput = true
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Firebase", "no")
            if (fichier) c.setRequestProperty("Filename", "a.bin")
            c.setFixedLengthStreamingMode(corps.size)
            c.outputStream.use { it.write(corps) }
            controle(c.responseCode)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Attend la réponse scellée à cet ordre précis, 60 secondes au plus. */
    private suspend fun attend(compteur: Long): ByteArray? = internet {
        val cle = cles.cleReponse() ?: throw Panne(PAS_REGLE)
        val fin = System.nanoTime() + 60_000_000_000
        var trouve: ByteArray? = null
        while (trouve == null && System.nanoTime() < fin) {
            val c = adresse("r/json?since=2m").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = ((fin - System.nanoTime()) / 1_000_000).toInt().coerceIn(1, 20_000)
                controle(c.responseCode)
                c.inputStream.bufferedReader().use { lecture ->
                    while (trouve == null && System.nanoTime() < fin) {
                        val ligne = lecture.readLine() ?: break
                        val message = champ(ligne, "message")?.let(Sceau::deTexte) ?: continue
                        trouve = Sceau.ouvre(cle, Sceau.REPONSE, compteur, message)
                    }
                }
            } catch (_: SocketTimeoutException) {
                // Rien de neuf : on rouvre l'écoute jusqu'à la fin du délai.
            } finally {
                c.disconnect()
            }
        }
        trouve
    }

    private fun controle(code: Int) {
        if (code == 429) throw Panne("Le relais est saturé pour aujourd’hui ou pour quelques minutes. Réessaie plus tard, ou passe en Bluetooth.")
        if (code !in 200..299) throw Panne("Le relais a refusé la demande (code $code).")
    }

    private suspend fun <T> internet(action: () -> T): T = try {
        runInterruptible(Dispatchers.IO) { action() }
    } catch (_: IOException) {
        throw Panne("Le relais ne répond pas. Vérifie la connexion Internet du téléphone.")
    }

    companion object {
        private const val PAS_REGLE = "Règle d’abord la commande à distance dans « Connexion »."

        /** Valeur d'un champ texte simple d'une ligne JSON du relais. */
        fun champ(ligne: String, nom: String) =
            Regex("\"" + Regex.escape(nom) + "\"\\s*:\\s*\"([^\"]*)\"").find(ligne)?.groupValues?.get(1)?.replace("\\/", "/")

        /** Chemin du fichier déposé, seulement s'il est bien sur ce relais. */
        fun chemin(reponse: String, serveur: String): String? {
            val url = champ(reponse, "url") ?: return null
            return url.removePrefix("https://$serveur").takeIf { Regex("/file/[A-Za-z0-9]+(\\.[A-Za-z0-9]+)*").matches(it) && it.length <= 60 }
        }

        private val HOTE = Regex("(?=.{4,63}$)[a-z0-9][a-z0-9-]*(\\.[a-z0-9-]+)+")
        fun serveurValide(nom: String) = HOTE.matches(nom)
    }
}
