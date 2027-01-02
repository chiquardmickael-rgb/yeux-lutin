package fr.yeuxlutin.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
private fun Titre(texte: String) =
    Text(texte, style = MaterialTheme.typography.titleMedium, color = LocalCouleurs.current.text, modifier = Modifier.semantics { heading() })

/** Choix unique, avec son explication. */
@Composable
internal fun Choix(titre: String, detail: String?, choisi: Boolean, actif: Boolean = true, choisit: () -> Unit) {
    val c = LocalCouleurs.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = choisi, enabled = actif, role = Role.RadioButton, onClick = choisit),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = choisi, onClick = null, enabled = actif)
        Column(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Text(titre, style = MaterialTheme.typography.bodyLarge, color = if (actif) c.text else c.muted)
            if (detail != null) Texte(detail)
        }
    }
}

@Composable
fun PageConnexion(modele: Modele, avecBluetooth: (() -> Unit) -> Unit, ferme: () -> Unit) {
    val c = LocalCouleurs.current
    val libre = modele.travail == null
    // Le mot de passe ne vit que dans cette page : ni sauvegarde, ni fichier.
    var nom by remember { mutableStateOf("") }
    var motDePasse by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var serveur by remember { mutableStateOf(modele.cles.serveur) }
    var confirme by remember { mutableStateOf(false) }
    BackHandler(onBack = ferme)

    Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Connexion", style = MaterialTheme.typography.headlineLarge, color = c.text, modifier = Modifier.padding(top = 20.dp).semantics { heading() })

            Carte {
                Titre("Envoyer à la figurine")
                Column(Modifier.selectableGroup()) {
                    Choix("En Bluetooth", "Le téléphone est à côté d’elle.", !modele.parInternet) { modele.choisitVoie(false) }
                    Choix(
                        "Par Internet",
                        if (modele.distanceReglee) "De n’importe où, en quelques secondes." else "Règle d’abord son Wi-Fi ci-dessous.",
                        modele.parInternet,
                        modele.distanceReglee
                    ) { modele.choisitVoie(true) }
                }
            }

            Carte {
                Titre("Wi-Fi de la figurine")
                Texte("À faire une fois, à côté d’elle. Le mot de passe passe en Bluetooth chiffré, jamais par Internet.")
                modele.reseau?.let { Texte(etat(it), c.text) }
                Second("Chercher les réseaux", libre) { avecBluetooth(modele::chercheWifi) }
                if (modele.reseaux.isNotEmpty()) {
                    Column(Modifier.selectableGroup()) {
                        for (r in modele.reseaux) Choix(r, null, r == nom) { nom = r }
                    }
                }
                OutlinedTextField(nom, { nom = it }, label = { Text("Nom du réseau") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    motDePasse,
                    { motDePasse = it },
                    label = { Text("Mot de passe du Wi-Fi") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Cacher" else "Voir") } },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    serveur,
                    { serveur = it.trim().lowercase() },
                    label = { Text("Relais Internet") },
                    supportingText = { Text("${Cles.SERVEUR} convient. Ou l’adresse de ton propre serveur ntfy.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Principal("Activer la commande à distance", libre && nom.isNotBlank() && motDePasse.isNotEmpty()) {
                    avecBluetooth { modele.regleDistance(nom, motDePasse, serveur) { motDePasse = "" } }
                }
            }

            Carte {
                Titre("Protéger ta maison")
                Texte("Si ta box le permet, donne à la figurine le Wi-Fi « invité ». Même volée ou piratée, elle ne verrait alors aucun de tes appareils.", c.text)
                Texte("La figurine n’ouvre aucune porte sur ta box et n’obéit qu’à ce téléphone. Aucun ordre venu d’Internet ne peut lire ou changer son Wi-Fi.")
            }

            Carte {
                Titre("Tout oublier")
                Texte("Efface de la figurine le Wi-Fi, son mot de passe et les clés. À faire avant de la donner ou de la vendre.")
                Second("Effacer", libre) { confirme = true }
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val detail = modele.travail ?: modele.message
            if (detail != null) Texte(detail, if (libre && modele.enPanne) c.coral else c.text)
            if (!libre) LinearProgressIndicator(Modifier.fillMaxWidth())
            Second("Retour", true, ferme)
        }
    }
    if (confirme) AlertDialog(
        onDismissRequest = { confirme = false },
        title = { Text("Effacer le Wi-Fi et les clés ?") },
        text = { Text("La figurine ne répondra plus que par Bluetooth. Il faut être à côté d’elle.") },
        confirmButton = { TextButton(onClick = { confirme = false; avecBluetooth(modele::oublie) }) { Text("Effacer") } },
        dismissButton = { TextButton(onClick = { confirme = false }) { Text("Annuler") } }
    )
}

private fun etat(r: Protocole.Reseau): String = when {
    !r.capable -> "Sa carte n’a pas assez de mémoire active : vérifie le réglage PSRAM dans l’IDE Arduino."
    r.wifi == Protocole.Reseau.Lien.ABSENT -> "Aucun Wi-Fi enregistré."
    r.wifi == Protocole.Reseau.Lien.EN_COURS -> "Connexion à ${r.nom}…"
    r.wifi == Protocole.Reseau.Lien.ECHEC -> "Elle n’arrive pas à se connecter à ${r.nom}."
    r.relais == Protocole.Reseau.Lien.RELIE -> "Reliée à ${r.nom} et au relais Internet."
    r.relais == Protocole.Reseau.Lien.ECHEC -> "Reliée à ${r.nom}, mais le relais Internet ne répond pas."
    r.relais == Protocole.Reseau.Lien.EN_COURS -> "Reliée à ${r.nom}. Elle joint le relais Internet…"
    else -> "Reliée à ${r.nom}, sans commande à distance."
}
