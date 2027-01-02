package fr.yeuxlutin.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

enum class Onglet(val titre: String) { YEUX("Yeux"), TEXTE("Texte"), IMAGES("Images"), HEURE("Heure"), NOUVEL_AN("Nouvel An") }

class Modele(application: Application) : AndroidViewModel(application) {
    val lutin = Lutin(application)
    val cles = Cles(application)
    private val relais = Relais(cles)
    private val reglages = application.getSharedPreferences("application", Context.MODE_PRIVATE)

    // Connexion
    var pageConnexion by mutableStateOf(false)
    var distanceReglee by mutableStateOf(cles.sujet != null)
        private set
    var parInternet by mutableStateOf(distanceReglee && reglages.getBoolean("internet", false))
        private set

    /** La figurine a répondu par Internet depuis l'ouverture de l'application. */
    var jointe by mutableStateOf(false)
        private set
    var reseau by mutableStateOf<Protocole.Reseau?>(null)
        private set
    val reseaux = mutableStateListOf<String>()

    // L'heure entre les yeux
    var pause by mutableStateOf(Protocole.Pause())

    // Texte
    var texte by mutableStateOf(TextFieldValue("Bonjour ❤️", TextRange("Bonjour ❤️".length)))
    var encre by mutableStateOf(0xFFFFFFFF)
    var fond by mutableStateOf(0xFF000000)
    var decor by mutableStateOf("")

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

    fun choisitVoie(internet: Boolean) {
        if (travail != null) return
        parInternet = internet && distanceReglee
        reglages.edit { putBoolean("internet", parInternet) }
        message = null
    }

    fun connecte() = agis("Recherche de la figurine…") {
        if (parInternet) {
            val e = Protocole.litEtat(relais.ordre(fuseau()))
            e?.let { pause = it.pause }
            decris(e)
        } else decris(lutin.etat()?.also { pause = it.pause })
    }

    private fun fuseau() = Protocole.fuseau(ZoneId.systemDefault(), Instant.now())

    private suspend fun reglePause() {
        voie().ordre(Protocole.pause(pause))
    }

    fun afficheYeux() {
        val liste = choisis.toList()
        if (liste.isEmpty()) return
        agis("Envoi des yeux…") {
            reglePause()
            voie().ordre(Protocole.yeux(liste))
            decris(Protocole.Etat(Protocole.Mode.YEUX, 0, liste, pause))
        }
    }

    fun afficheHasard() = agis("Envoi…") {
        reglePause()
        voie().ordre(Protocole.hasard())
        decris(Protocole.Etat(Protocole.Mode.HASARD, 0, emptyList(), pause))
    }

    fun afficheHeure() = agis("Envoi de l’heure…") {
        if (parInternet) voie().ordre(fuseau())
        aBesoinDeLHeure { voie().ordre(Protocole.heure()) }
        decris(Protocole.Etat(Protocole.Mode.HEURE, 0, emptyList()))
    }

    fun afficheNouvelAn() = agis("Envoi…") {
        aBesoinDeLHeure { voie().ordre(Protocole.nouvelAn()) }
        decris(Protocole.Etat(Protocole.Mode.NOUVEL_AN, 0, emptyList()))
    }

    fun essaieNouvelAn() = agis("Envoi…") {
        aBesoinDeLHeure { voie().ordre(Protocole.essaiNouvelAn()) }
        "Regarde la figurine : l’essai dure 50 secondes."
    }

    private suspend fun aBesoinDeLHeure(action: suspend () -> Unit) = try {
        action()
    } catch (_: Refus) {
        throw Panne("La figurine ne connaît pas encore l’heure. Réessaie dans une minute.")
    }

    fun affichePhotos() {
        val liste = photos.toList()
        if (liste.isEmpty()) return
        agis("Envoi des images…") {
            val jpegs = withContext(Dispatchers.Default) { liste.map(Photos::jpeg) }
            voie().photos(jpegs) { avance = it }
            decris(Protocole.Etat(Protocole.Mode.PHOTOS, liste.size, emptyList()))
        }
    }

    fun ecriteau(): Bitmap = Ecriteau.dessine(texte.text, encre.toInt(), fond.toInt(), decor)

    fun afficheTexte() {
        val image = ecriteau()
        agis("Envoi du texte…") {
            val jpeg = withContext(Dispatchers.Default) { Photos.compresse(image) }
            voie().photos(listOf(jpeg)) { avance = it }
            "Elle affiche ton texte."
        }
    }

    fun chercheWifi() = agis("Recherche des réseaux…", bluetooth = true) {
        reseau = Protocole.litReseau(lutin.ordre(Protocole.reseau()))
        if (reseau?.capable == false) throw Panne("Règle PSRAM sur « QSPI PSRAM » dans l’IDE Arduino, puis téléverse à nouveau.")
        lutin.ordre(Protocole.chercheWifi())
        var noms: List<String>? = null
        var essais = 0
        while (noms == null) {
            delay(1000)
            try {
                noms = Protocole.litListeWifi(lutin.ordre(Protocole.listeWifi()))
            } catch (e: Attente) {
                if (++essais > 25) throw e
            }
        }
        reseaux.clear()
        reseaux.addAll(noms)
        if (noms.isEmpty()) "Aucun réseau protégé en 2,4 GHz à portée de la figurine." else "Choisis ton réseau. La figurine ne voit que le Wi-Fi 2,4 GHz protégé."
    }

    fun regleDistance(nom: String, motDePasse: String, serveur: String, reussi: () -> Unit) {
        if (nom.toByteArray().size > 32) return signale("Ce nom de réseau est trop long.")
        if (motDePasse.toByteArray().size !in 8..63) return signale("Le mot de passe d’un Wi-Fi a entre 8 et 63 caractères.")
        if (!Relais.serveurValide(serveur)) return signale("L’adresse du relais ne va pas. Exemple : ${Cles.SERVEUR}")
        agis("Envoi du Wi-Fi à la figurine…", bluetooth = true) {
            lutin.ordre(Protocole.wifi(nom, motDePasse))
            cles.renouvelle(serveur) { lutin.ordre(it) }
            distanceReglee = true
            jointe = false
            travail = "La figurine se connecte…"
            var r: Protocole.Reseau? = null
            for (essai in 1..60) {
                delay(1000)
                r = Protocole.litReseau(lutin.ordre(Protocole.reseau()))
                reseau = r
                if (r?.wifi == Protocole.Reseau.Lien.ECHEC || r?.relais == Protocole.Reseau.Lien.ECHEC || r?.relais == Protocole.Reseau.Lien.RELIE) break
            }
            if (r?.wifi != Protocole.Reseau.Lien.RELIE) throw Panne("La figurine n’arrive pas à se connecter à ce Wi-Fi. Vérifie le mot de passe, et que le réseau est en 2,4 GHz.")
            if (r.relais != Protocole.Reseau.Lien.RELIE) throw Panne("Le Wi-Fi marche, mais le relais Internet ne répond pas.")
            reussi()
            "C’est prêt. Choisis « Par Internet » pour la commander de loin."
        }
    }

    fun oublie() = agis("Effacement…", bluetooth = true) {
        lutin.ordre(Protocole.oublie())
        cles.efface()
        distanceReglee = false
        jointe = false
        parInternet = false
        reglages.edit { putBoolean("internet", false) }
        reseau = null
        "Le Wi-Fi et les clés sont effacés."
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

    private fun voie(): Voie = if (parInternet) relais else lutin

    /** Se connecte si besoin, puis agit. Un seul travail à la fois. */
    private fun agis(nom: String, bluetooth: Boolean = false, action: suspend () -> String) {
        if (travail != null) return
        val internet = parInternet && !bluetooth
        message = null
        enPanne = false
        travail = when {
            internet -> "$nom La réponse peut prendre quelques secondes."
            lutin.relie.value -> nom
            else -> "Recherche de la figurine…"
        }
        viewModelScope.launch {
            try {
                if (!internet) {
                    lutin.connecte { travail = "Recopie dans la fenêtre d’Android le code à 6 chiffres affiché par la figurine. Si rien ne s’ouvre, regarde tes notifications." }
                    travail = nom
                }
                message = action()
                if (internet) jointe = true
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
        Protocole.Mode.HASARD -> "Elle change d’expression au hasard${avecHeure(e)}."
        Protocole.Mode.YEUX -> when (e.yeux.size) {
            1 -> "Elle affiche : ${Yeux.noms.getOrElse(e.yeux[0]) { "des yeux" }}${avecHeure(e)}."
            else -> "Elle affiche ${e.yeux.size} paires d’yeux, 10 s chacune${avecHeure(e)}."
        }
        Protocole.Mode.PHOTOS -> if (e.photos == 1) "Elle affiche une image." else "Elle affiche ${e.photos} images, 4 s chacune."
        Protocole.Mode.HEURE -> "Elle affiche l’heure."
        Protocole.Mode.NOUVEL_AN -> "Elle est prête pour le Nouvel An."
    }

    private fun avecHeure(e: Protocole.Etat) = when {
        e.pause.genre == Protocole.Pause.Genre.JAMAIS || (e.pause.genre == Protocole.Pause.Genre.CHANGEMENT && e.yeux.size == 1) -> ""
        else -> ", avec l’heure"
    }

    override fun onCleared() = lutin.ferme()
}
