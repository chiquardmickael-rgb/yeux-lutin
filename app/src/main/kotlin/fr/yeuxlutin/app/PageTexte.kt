package fr.yeuxlutin.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DESSINS = listOf(
    "❤️" to "Cœur", "💕" to "Petits cœurs", "⭐" to "Étoile", "✨" to "Étincelles", "🎄" to "Sapin", "🎅" to "Père Noël",
    "⛄" to "Bonhomme de neige", "❄️" to "Flocon", "🎂" to "Gâteau d’anniversaire", "🎁" to "Cadeau", "🎈" to "Ballon", "🎉" to "Fête",
    "😀" to "Sourire", "😂" to "Rire", "😍" to "Amoureux", "😘" to "Bisou", "😎" to "Lunettes", "😴" to "Dodo",
    "👍" to "Pouce", "👏" to "Bravo", "🌹" to "Rose", "🍀" to "Trèfle", "☀️" to "Soleil", "🌙" to "Lune",
    "🐱" to "Chat", "🐶" to "Chien", "🦋" to "Papillon", "🚒" to "Camion de pompiers", "⚽" to "Ballon de foot", "🎵" to "Musique"
)
private val DECORS = listOf("" to "Aucun", "❤️" to "Cœurs", "⭐" to "Étoiles", "🎄" to "Sapins", "❄️" to "Flocons", "🎂" to "Gâteaux", "🎈" to "Ballons")
val ENCRES = listOf(
    0xFFFFFFFF to "Blanc", 0xFF3DF5C0 to "Menthe", 0xFFFFD54A to "Jaune", 0xFFFF9E5E to "Orange", 0xFFFF6B8B to "Rose", 0xFF5FC8FF to "Bleu", 0xFF101010 to "Noir"
)
val FONDS = listOf(
    0xFF000000 to "Noir", 0xFF12345A to "Bleu nuit", 0xFF7A1230 to "Rouge", 0xFF0E5A3C to "Vert", 0xFF4B2A86 to "Violet", 0xFFFFFFFF to "Blanc"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageTexte(modele: Modele) {
    val c = LocalCouleurs.current
    val t = modele.texte
    val apercu = remember(t.text, modele.encre, modele.fond, modele.decor) { modele.ecriteau().asImageBitmap() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            apercu,
            contentDescription = "Aperçu de l’écran rond : ${t.text}",
            modifier = Modifier.size(220.dp).clip(CircleShape).border(1.dp, c.cardEdge, CircleShape)
        )
    }
    OutlinedTextField(
        t,
        { if (it.text.length <= Ecriteau.MAX_LETTRES) modele.texte = it },
        label = { Text("Ton texte") },
        supportingText = { Text("${t.text.length} sur ${Ecriteau.MAX_LETTRES}. Les emoticônes du clavier marchent aussi.") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth()
    )
    Carte {
        Texte("Ajouter un dessin dans le texte", c.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((dessin, nom) in DESSINS) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { insere(modele, dessin) }.semantics { contentDescription = nom },
                    contentAlignment = Alignment.Center
                ) { Text(dessin, fontSize = 26.sp) }
            }
        }
    }
    Carte {
        Texte("Décor autour", c.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((dessin, nom) in DECORS) Pastille(nom, modele.decor == dessin, Color.Transparent, { modele.decor = dessin }) {
                if (dessin.isEmpty()) Text("–", fontSize = 22.sp, color = c.muted) else Text(dessin, fontSize = 24.sp)
            }
        }
        Texte("Couleur du texte", c.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((couleur, nom) in ENCRES) Pastille(nom, modele.encre == couleur, Color(couleur), { modele.encre = couleur })
        }
        Texte("Couleur du fond", c.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((couleur, nom) in FONDS) Pastille(nom, modele.fond == couleur, Color(couleur), { modele.fond = couleur })
        }
    }
    Texte("Le texte prend la place des images envoyées avant.")
}

@Composable
private fun Pastille(nom: String, choisie: Boolean, couleur: Color, choisit: () -> Unit, contenu: @Composable () -> Unit = {}) {
    val c = LocalCouleurs.current
    Box(
        Modifier.size(48.dp).clip(CircleShape).selectable(selected = choisie, role = Role.RadioButton, onClick = choisit).semantics { contentDescription = nom },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(42.dp).background(couleur, CircleShape).border(if (choisie) 3.dp else 1.dp, if (choisie) c.mint else MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center
        ) { contenu() }
    }
}

private fun insere(modele: Modele, dessin: String) {
    val t = modele.texte
    val a = t.selection.min
    val texte = t.text.replaceRange(a, t.selection.max, dessin)
    if (texte.length <= Ecriteau.MAX_LETTRES) modele.texte = TextFieldValue(texte, TextRange(a + dessin.length))
}
