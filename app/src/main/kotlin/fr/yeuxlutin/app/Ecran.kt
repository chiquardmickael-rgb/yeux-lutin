package fr.yeuxlutin.app

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import fr.yeuxlutin.app.Protocole.Pause
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun Ecran(modele: Modele, avecBluetooth: (() -> Unit) -> Unit, ouvreGalerie: () -> Unit) {
    val c = LocalCouleurs.current
    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(c.glow.copy(alpha = 0.75f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.24f),
                        radius = size.width * 1.05f
                    )
                )
            }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        // Par Internet, le Bluetooth du téléphone peut rester éteint.
        val lance: (() -> Unit) -> Unit = { if (modele.parInternet) it() else avecBluetooth(it) }
        if (modele.pageConnexion) {
            PageConnexion(modele, avecBluetooth) { modele.pageConnexion = false }
            return@Box
        }
        val rang = modele.aCadrer
        if (rang != null && rang in modele.photos.indices) {
            PageCadrage(modele.photos[rang], rang, modele.photos.size, valide = { modele.cadre(rang, it); modele.aCadrer = null }) { modele.aCadrer = null }
            return@Box
        }
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "Yeux du lutin",
                    style = MaterialTheme.typography.headlineLarge,
                    color = c.text,
                    modifier = Modifier.padding(top = 20.dp).semantics { heading() }
                )
                Liaison(modele) { lance(modele::connecte) }
                Onglets(modele.onglet) { modele.onglet = it }
                when (modele.onglet) {
                    Onglet.YEUX -> PageYeux(modele)
                    Onglet.TEXTE -> PageTexte(modele)
                    Onglet.IMAGES -> PageImages(modele, ouvreGalerie)
                    Onglet.HEURE -> PageHeure()
                    Onglet.NOUVEL_AN -> PageNouvelAn()
                }
                Spacer(Modifier.height(4.dp))
            }
            Actions(modele, lance, ouvreGalerie)
        }
    }
}

@Composable
internal fun Carte(contenu: @Composable ColumnScope.() -> Unit) {
    val c = LocalCouleurs.current
    val forme = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(forme)
            .background(c.card)
            .border(1.dp, Brush.verticalGradient(listOf(c.cardEdge, c.cardEdge.copy(alpha = 0.06f))), forme)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = contenu
    )
}

@Composable
internal fun Texte(texte: String, couleur: Color = LocalCouleurs.current.muted) =
    Text(texte, style = MaterialTheme.typography.bodyMedium, color = couleur)

@Composable
private fun Liaison(modele: Modele, connecte: () -> Unit) {
    val c = LocalCouleurs.current
    val enBluetooth by modele.lutin.relie.collectAsState()
    val relie = if (modele.parInternet) modele.jointe else enBluetooth
    val travail = modele.travail
    Carte {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (modele.parInternet) Icons.Rounded.Public else if (relie) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                contentDescription = null,
                tint = if (relie) c.mint else c.muted,
                modifier = Modifier.size(28.dp)
            )
            Column(Modifier.weight(1f).padding(horizontal = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(if (!relie) "Figurine non connectée" else if (modele.parInternet) "Figurine jointe par Internet" else "Figurine connectée", style = MaterialTheme.typography.titleMedium, color = c.text)
                val detail = travail ?: modele.message
                if (detail != null) Texte(detail, if (travail == null && modele.enPanne) c.coral else c.muted)
            }
            IconButton(onClick = { modele.pageConnexion = true }) { Icon(Icons.Rounded.Settings, contentDescription = "Réglages de connexion", tint = c.text) }
        }
        val avance = modele.avance
        if (avance != null) LinearProgressIndicator(progress = { avance }, modifier = Modifier.fillMaxWidth())
        else if (travail != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!relie && travail == null) {
            OutlinedButton(onClick = connecte, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (modele.parInternet) "Joindre la figurine" else "Connecter la figurine") }
        }
    }
}

@Composable
private fun Onglets(choisi: Onglet, choisit: (Onglet) -> Unit) {
    val c = LocalCouleurs.current
    val forme = RoundedCornerShape(20.dp)
    val cadre = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().clip(cadre).background(c.card).border(1.dp, c.cardEdge, cadre).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (o in Onglet.entries) {
            val actif = o == choisi
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp)
                    .clip(forme)
                    .background(if (actif) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .selectable(selected = actif, role = Role.Tab) { choisit(o) }
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val couleur = if (actif) MaterialTheme.colorScheme.onSecondaryContainer else c.muted
                Icon(icone(o), contentDescription = null, tint = couleur, modifier = Modifier.size(22.dp))
                Text(o.titre, style = MaterialTheme.typography.labelMedium, color = couleur, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

private fun icone(o: Onglet): ImageVector = when (o) {
    Onglet.YEUX -> Icons.Rounded.Visibility
    Onglet.TEXTE -> Icons.Rounded.TextFields
    Onglet.IMAGES -> Icons.Rounded.Image
    Onglet.HEURE -> Icons.Rounded.Schedule
    Onglet.NOUVEL_AN -> Icons.Rounded.Celebration
}

@Composable
private fun PageYeux(modele: Modele) {
    val apercus by produceState<List<ImageBitmap>?>(null) {
        value = withContext(Dispatchers.Default) {
            Yeux.noms.indices.map { Bitmap.createBitmap(Yeux.dessine(it), Yeux.COTE, Yeux.COTE, Bitmap.Config.ARGB_8888).asImageBitmap() }
        }
    }
    Texte("Touche une paire d’yeux pour l’afficher en continu. Touche-en plusieurs : elles défilent en boucle, 10 s chacune, dans l’ordre choisi.")
    for (rangee in Yeux.noms.indices.chunked(3)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (numero in rangee) Paire(numero, apercus?.get(numero), modele.choisis.indexOf(numero) + 1, Modifier.weight(1f)) { modele.bascule(numero) }
            repeat(3 - rangee.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    HeureEntreLesYeux(modele)
}

private val DUREES = listOf(2, 3, 5, 8, 10, 15, 20, 30, 45, 60, 120, 300, 600, 1800, 3600)

@Composable
private fun HeureEntreLesYeux(modele: Modele) {
    val c = LocalCouleurs.current
    val p = modele.pause
    Carte {
        Text("L’heure entre les yeux", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.semantics { heading() })
        Column(Modifier.selectableGroup()) {
            Choix("Que les yeux", null, p.genre == Pause.Genre.JAMAIS) { modele.pause = p.copy(genre = Pause.Genre.JAMAIS) }
            Choix("L’heure à chaque changement d’humeur", null, p.genre == Pause.Genre.CHANGEMENT) { modele.pause = p.copy(genre = Pause.Genre.CHANGEMENT) }
            Choix("L’heure régulièrement", null, p.genre == Pause.Genre.REGULIER) { modele.pause = p.copy(genre = Pause.Genre.REGULIER) }
        }
        if (p.genre == Pause.Genre.REGULIER) Duree("Toutes les", p.tous, DUREES.filter { it >= 5 }) { modele.pause = p.copy(tous = it) }
        if (p.genre != Pause.Genre.JAMAIS) {
            Duree("Pendant", p.duree, DUREES.filter { it <= 60 }) { modele.pause = p.copy(duree = it) }
            if (p.genre == Pause.Genre.CHANGEMENT && modele.choisis.size == 1) Texte("Avec une seule paire d’yeux, l’humeur ne change jamais : choisis plutôt « régulièrement ».")
        }
        Texte("Le réglage part avec les boutons du bas.")
    }
}

@Composable
private fun Duree(titre: String, secondes: Int, choix: List<Int>, change: (Int) -> Unit) {
    val valeur = when {
        secondes < 120 -> "$secondes s"
        secondes < 3600 -> "${secondes / 60} min"
        else -> "${secondes / 3600} h"
    }
    Column {
        Texte("$titre $valeur", LocalCouleurs.current.text)
        Slider(
            value = choix.indexOfLast { it <= secondes }.coerceAtLeast(0).toFloat(),
            onValueChange = { change(choix[it.roundToInt()]) },
            valueRange = 0f..(choix.size - 1).toFloat(),
            steps = choix.size - 2,
            modifier = Modifier.semantics { contentDescription = titre; stateDescription = valeur }
        )
    }
}

@Composable
private fun Paire(numero: Int, image: ImageBitmap?, rang: Int, modifier: Modifier, bascule: () -> Unit) {
    val c = LocalCouleurs.current
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .toggleable(value = rang > 0, role = Role.Checkbox) { bascule() }
            .semantics { stateDescription = if (rang > 0) "Choisie, numéro $rang" else "Non choisie" }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Rond(image, if (rang > 0) c.mint else c.cardEdge, if (rang > 0) 3 else 1)
            if (rang > 0) {
                Box(Modifier.align(Alignment.TopEnd).size(26.dp).background(c.mint, CircleShape), contentAlignment = Alignment.Center) {
                    Text("$rang", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Text(Yeux.noms[numero], style = MaterialTheme.typography.bodySmall, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Aperçu rond, comme l'écran de la figurine. */
@Composable
private fun Rond(image: ImageBitmap?, bord: Color, epaisseur: Int) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(Color.Black).border(epaisseur.dp, bord, CircleShape)) {
        if (image != null) Image(image, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun PageImages(modele: Modele, ouvreGalerie: () -> Unit) {
    val c = LocalCouleurs.current
    Texte("Une image reste affichée. Plusieurs images défilent en boucle, 4 s chacune.")
    if (modele.photos.isEmpty()) {
        Carte {
            Texte("Aucune image choisie. Tu peux en prendre jusqu’à ${Protocole.MAX_PHOTOS}.", c.text)
            OutlinedButton(onClick = ouvreGalerie, enabled = modele.travail == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("Ouvrir la galerie", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
    if (modele.photos.isEmpty()) return
    Texte("Touche une image pour la déplacer ou zoomer. Ou règle-les toutes d’un coup :", c.text)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Reglage("Remplir le rond", Modifier.weight(1f)) { modele.cadreTout(Cadrage::remplit) }
        Reglage("Voir en entier", Modifier.weight(1f)) { modele.cadreTout(Cadrage::entiere) }
    }
    modele.photos.toList().withIndex().chunked(3).forEach { rangee ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((i, photo) in rangee) {
                ImageCadree(
                    photo.image,
                    photo.cadrage,
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "Cadrer") { modele.aCadrer = i }
                        .semantics { contentDescription = "Image ${i + 1}" }
                )
            }
            repeat(3 - rangee.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Reglage(titre: String, modifier: Modifier, action: () -> Unit) =
    OutlinedButton(onClick = action, modifier = modifier.heightIn(min = 48.dp)) { Text(titre, textAlign = TextAlign.Center) }

/** L'image telle que l'écran rond la montrera. */
@Composable
private fun ImageCadree(image: Bitmap, cadrage: Cadrage, modifier: Modifier = Modifier) {
    val dessin = remember(image) { image.asImageBitmap() }
    val bord = LocalCouleurs.current.cardEdge
    Canvas(modifier.aspectRatio(1f).clip(CircleShape).background(Color.Black).border(1.dp, bord, CircleShape)) {
        val k = size.width / Protocole.COTE
        val l = image.width * cadrage.echelle * k
        val h = image.height * cadrage.echelle * k
        drawImage(
            dessin,
            dstOffset = IntOffset((center.x + cadrage.dx * k - l / 2).roundToInt(), (center.y + cadrage.dy * k - h / 2).roundToInt()),
            dstSize = IntSize(l.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium
        )
    }
}

@Composable
private fun PageCadrage(photo: Photo, rang: Int, nombre: Int, valide: (Cadrage) -> Unit, annule: () -> Unit) {
    val c = LocalCouleurs.current
    val taille = photo.taille
    var cadrage by remember(rang) { mutableStateOf(photo.cadrage) }
    val minimum = Cadrage.minimum(taille)
    val etendue = Cadrage.maximum(taille) / minimum
    BackHandler(onBack = annule)
    Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (nombre > 1) "Cadrer l’image ${rang + 1} sur $nombre" else "Cadrer l’image",
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).semantics { heading() }
            )
            Text(
                "Glisse un doigt pour déplacer l’image, écarte ou pince deux doigts pour zoomer.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.muted,
                modifier = Modifier.fillMaxWidth()
            )
            ImageCadree(
                photo.image,
                cadrage,
                Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .pointerInput(rang) {
                        val k = Protocole.COTE.toFloat() / size.width
                        detectTransformGestures { centre, deplacement, zoom, _ ->
                            cadrage = cadrage.bouge(taille, zoom, centre.x * k - 120, centre.y * k - 120, deplacement.x * k, deplacement.y * k)
                        }
                    }
                    .semantics { contentDescription = "Aperçu de l’écran rond" }
            )
            Column(Modifier.fillMaxWidth()) {
                Texte("Zoom", c.text)
                Slider(
                    value = ln(cadrage.echelle / minimum) / ln(etendue),
                    onValueChange = { cadrage = cadrage.bouge(taille, minimum * etendue.pow(it) / cadrage.echelle, 0f, 0f, 0f, 0f) },
                    modifier = Modifier.semantics { contentDescription = "Zoom" }
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Reglage("Remplir le rond", Modifier.weight(1f)) { cadrage = Cadrage.remplit(taille) }
                Reglage("Voir en entier", Modifier.weight(1f)) { cadrage = Cadrage.entiere(taille) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Principal("Valider", true) { valide(cadrage) }
            Second("Annuler", true, annule)
        }
    }
}

@Composable
private fun PageNouvelAn() {
    val c = LocalCouleurs.current
    var fete by remember { mutableStateOf(NouvelAn(LocalDateTime.now())) }
    LaunchedEffect(Unit) {
        while (true) {
            fete = NouvelAn(LocalDateTime.now())
            delay(1000)
        }
    }
    Carte {
        Text("Passage à ${fete.annee}", style = MaterialTheme.typography.titleMedium, color = c.text)
        Texte(fete.attente?.let { "Minuit dans $it." } ?: "C’est la fête : la figurine affiche le message.")
    }
    Carte {
        Etape("Maintenant", "L’heure s’affiche.")
        Etape("30 s avant minuit", "Le décompte commence, en gros.")
        Etape("Minuit", "Feux d’artifice pendant 30 s.")
        Etape("Ensuite", "« Joyeuse année ${fete.annee} » reste affiché.")
    }
    Texte("Une fois le mode activé, le téléphone n’est plus utile. Laisse la figurine branchée : sans Wi-Fi, une coupure de courant lui fait oublier l’heure.")
}

@Composable
private fun Etape(quand: String, quoi: String) {
    val c = LocalCouleurs.current
    Column {
        Text(quand, style = MaterialTheme.typography.labelLarge, color = c.mint)
        Texte(quoi, c.text)
    }
}

@Composable
private fun PageHeure() {
    val c = LocalCouleurs.current
    var heure by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            heure = LocalTime.now()
            delay(1000L - heure.nano / 1_000_000)
        }
    }
    Texte("La figurine reprend l’heure du téléphone. Les points du tour s’allument au fil des secondes.")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val texte = "%02d:%02d".format(heure.hour, heure.minute)
        Box(
            Modifier.size(220.dp).clip(CircleShape).background(Color.Black).border(1.dp, c.cardEdge, CircleShape).drawBehind {
                val r = size.minDimension / 2
                for (i in 0 until 60) {
                    val a = Math.toRadians(i * 6.0)
                    drawCircle(
                        if (i <= heure.second) Color(0xFF3DF5C0) else Color(0xFF182C40),
                        radius = r * if (i % 5 == 0) 0.027f else 0.015f,
                        center = Offset(center.x + (r * 0.92 * Math.sin(a)).toFloat(), center.y - (r * 0.92 * Math.cos(a)).toFloat())
                    )
                }
            }.semantics { contentDescription = "Aperçu de l’heure : $texte" },
            contentAlignment = Alignment.Center
        ) {
            // Taille fixe : c'est une image de l'écran, pas un texte à lire.
            Text(texte, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 52.sp, lineHeight = 60.sp), color = Color(0xFFEAF4FB), maxLines = 1)
        }
    }
    Texte("Si la figurine est débranchée, elle retrouve l’heure par son Wi-Fi. Sans Wi-Fi, ouvre l’application à côté d’elle.")
}

@Composable
private fun Actions(modele: Modele, avecBluetooth: (() -> Unit) -> Unit, ouvreGalerie: () -> Unit) {
    val libre = modele.travail == null
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (modele.onglet) {
            Onglet.YEUX -> {
                val n = modele.choisis.size
                val titre = when (n) {
                    0 -> "Choisis au moins une paire d’yeux"
                    1 -> "Afficher : ${Yeux.noms[modele.choisis[0]]}"
                    else -> "Afficher les $n paires en boucle"
                }
                Principal(titre, libre && n > 0) { avecBluetooth(modele::afficheYeux) }
                Second("Expressions au hasard", libre) { avecBluetooth(modele::afficheHasard) }
            }
            Onglet.TEXTE -> Principal("Afficher le texte", libre && modele.texte.text.isNotBlank()) { avecBluetooth(modele::afficheTexte) }
            Onglet.IMAGES -> {
                val n = modele.photos.size
                val titre = when (n) {
                    0 -> "Choisis au moins une image"
                    1 -> "Afficher l’image"
                    else -> "Afficher les $n images en boucle"
                }
                Principal(titre, libre && n > 0) { avecBluetooth(modele::affichePhotos) }
                if (n > 0) Second("Changer d’images", libre, ouvreGalerie)
            }
            Onglet.HEURE -> Principal("Afficher l’heure", libre) { avecBluetooth(modele::afficheHeure) }
            Onglet.NOUVEL_AN -> {
                Principal("Activer le mode Nouvel An", libre) { avecBluetooth(modele::afficheNouvelAn) }
                Second("Voir un essai de 50 s", libre) { avecBluetooth(modele::essaieNouvelAn) }
            }
        }
    }
}

@Composable
internal fun Principal(titre: String, actif: Boolean, action: () -> Unit) =
    Button(onClick = action, enabled = actif, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(titre) }

@Composable
internal fun Second(titre: String, actif: Boolean, action: () -> Unit) =
    OutlinedButton(onClick = action, enabled = actif, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(titre) }
