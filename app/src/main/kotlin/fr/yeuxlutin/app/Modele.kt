package fr.yeuxlutin.app

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Onglet(val titre: String) { YEUX("Yeux"), IMAGES("Images"), HEURE("Heure"), NOUVEL_AN("Nouvel An") }

class Modele(application: Application) : AndroidViewModel(application) {
    val lutin = Lutin(application)

    var onglet by mutableStateOf(Onglet.YEUX)
    val choisis = mutableStateListOf<Int>()
    val photos = mutableStateListOf<Photo>()

    /** Image en cours de cadrage : son rang dans la liste. */
    var aCadrer by mutableStateOf<Int?>(null)

    fun cadre(rang: Int, cadrage: Cadrage) {
        photos[rang] = photos[rang].copy(cadrage = cadrage)
    }

    fun cadreTout(cadrage: (Cadrage.Taille) -> Cadrage) {
        for (i in photos.indices) cadre(i, cadrage(photos[i].taille))
    }

    /** Travail en cours, en clair. Vide : rien. */
    var travail by mutableStateOf<String?>(null)
        private set
    var avance by mutableStateOf<Float?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var enPanne by mutableStateOf(false)
        private set

    fun bascule(numero: Int) {
        if (!choisis.remove(numero)) choisis.add(numero)
    }

    fun signale(texte: String) {
        message = texte
        enPanne = true
    }

    fun connecte() = agis("Recherche de la figurine…") { decris(lutin.etat()) }

    fun afficheYeux() {
        val liste = choisis.toList()
        if (liste.isEmpty()) return
        agis("Envoi des yeux…") {
            lutin.yeux(liste)
            decris(Protocole.Etat(Protocole.Mode.YEUX, 0, liste))
        }
    }

    fun afficheHasard() = agis("Envoi…") {
        lutin.hasard()
        decris(Protocole.Etat(Protocole.Mode.HASARD, 0, emptyList()))
    }

    fun afficheHeure() = agis("Envoi de l’heure…") {
        lutin.heure()
        decris(Protocole.Etat(Protocole.Mode.HEURE, 0, emptyList()))
    }

    fun afficheNouvelAn() = agis("Envoi…") {
        lutin.nouvelAn(essai = false)
        decris(Protocole.Etat(Protocole.Mode.NOUVEL_AN, 0, emptyList()))
    }

    fun essaieNouvelAn() = agis("Envoi…") {
        lutin.nouvelAn(essai = true)
        "Regarde la figurine : l’essai dure 50 secondes."
    }

    fun affichePhotos() {
        val liste = photos.toList()
        if (liste.isEmpty()) return
        agis("Envoi des images…") {
            val jpegs = withContext(Dispatchers.Default) { liste.map(Photos::jpeg) }
            lutin.photos(jpegs) { avance = it }
            decris(Protocole.Etat(Protocole.Mode.PHOTOS, liste.size, emptyList()))
        }
    }

    fun choisitPhotos(uris: List<Uri>) {
        if (uris.isEmpty() || travail != null) return
        travail = "Préparation des images…"
        message = null
        viewModelScope.launch {
            val resolver = getApplication<Application>().contentResolver
            val lues = withContext(Dispatchers.Default) {
                uris.take(Protocole.MAX_PHOTOS).map { uri -> runCatching { Photos.prepare(resolver, uri) }.getOrNull() }
            }
            val bonnes = lues.filterNotNull()
            if (bonnes.isNotEmpty()) {
                photos.clear()
                photos.addAll(bonnes)
            }
            val ratees = lues.size - bonnes.size
            if (ratees > 0) signale(if (ratees == 1) "Une image est illisible : elle est ignorée." else "$ratees images sont illisibles : elles sont ignorées.")
            travail = null
        }
    }

    /** Se connecte si besoin, puis agit. Un seul travail à la fois. */
    private fun agis(nom: String, action: suspend () -> String) {
        if (travail != null) return
        message = null
        enPanne = false
        travail = if (lutin.relie.value) nom else "Recherche de la figurine…"
        viewModelScope.launch {
            try {
                lutin.connecte()
                travail = nom
                message = action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Panne) {
                signale(e.message.orEmpty())
            } catch (_: SecurityException) {
                signale("Autorise « Appareils à proximité » pour cette application.")
            } finally {
                travail = null
                avance = null
            }
        }
    }

    private fun decris(e: Protocole.Etat?): String = when (e?.mode) {
        null -> "Figurine connectée."
        Protocole.Mode.HASARD -> "Elle change d’expression au hasard."
        Protocole.Mode.YEUX -> when (e.yeux.size) {
            1 -> "Elle affiche : ${Yeux.noms.getOrElse(e.yeux[0]) { "des yeux" }}."
            else -> "Elle affiche ${e.yeux.size} paires d’yeux, 10 s chacune."
        }
        Protocole.Mode.PHOTOS -> if (e.photos == 1) "Elle affiche une image." else "Elle affiche ${e.photos} images, 4 s chacune."
        Protocole.Mode.HEURE -> "Elle affiche l’heure."
        Protocole.Mode.NOUVEL_AN -> "Elle est prête pour le Nouvel An."
    }

    override fun onCleared() = lutin.ferme()
}
