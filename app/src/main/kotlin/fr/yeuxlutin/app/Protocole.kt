package fr.yeuxlutin.app

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.zip.CRC32

/** Messages échangés avec la figurine. Mêmes valeurs que dans YeuxLutin.ino : voir docs/PROTOCOLE.md. */
object Protocole {
    private fun uuid(n: Int): UUID = UUID.fromString("7a1c000$n-5b0e-4c1d-9d53-1f6e75a2c001")
    val SERVICE = uuid(1)
    val ORDRE = uuid(2)
    val DONNEES = uuid(3)
    val REPONSE = uuid(4)
    val ETAT = uuid(5)

    const val MAX_PHOTOS = 20
    const val MAX_OCTETS = 24576
    const val COTE = 240

    fun hasard() = byteArrayOf(0x01)

    fun yeux(numeros: List<Int>): ByteArray {
        require(numeros.isNotEmpty() && numeros.all { it in Yeux.noms.indices })
        return byteArrayOf(0x02) + numeros.map(Int::toByte)
    }

    fun heure() = byteArrayOf(0x03)

    /** Heure du téléphone, et attente avant le Nouvel An. */
    fun regleHeure(maintenant: LocalDateTime): ByteArray {
        val fete = NouvelAn(maintenant)
        val ms = maintenant.nano / 1_000_000
        return byteArrayOf(0x04) + entier(maintenant.toLocalTime().toSecondOfDay().toLong()) + entier(fete.secondes.toLong()) +
            byteArrayOf(fete.annee.toByte(), (fete.annee shr 8).toByte(), ms.toByte(), (ms shr 8).toByte())
    }

    fun nouvelAn() = byteArrayOf(0x05)
    fun essaiNouvelAn() = byteArrayOf(0x06)
    fun album(nombre: Int) = byteArrayOf(0x10, nombre.toByte())
    fun photo(jpeg: ByteArray) = byteArrayOf(0x11) + entier(jpeg.size.toLong()) + entier(CRC32().apply { update(jpeg) }.value)
    fun photoFin(numero: Int) = byteArrayOf(0x12, numero.toByte())
    fun albumFin() = byteArrayOf(0x13)

    /** Décalage horaire actuel, prochain changement d'heure, décalage suivant. */
    fun fuseau(zone: ZoneId, maintenant: Instant): ByteArray {
        val regles = zone.rules
        val ecart = regles.getOffset(maintenant).totalSeconds
        val change = regles.nextTransition(maintenant)
        return byteArrayOf(0x07) + entier(ecart.toLong()) + entier(change?.toEpochSecond() ?: 0) +
            entier((change?.offsetAfter?.totalSeconds ?: ecart).toLong())
    }

    /** L'heure entre les yeux. */
    data class Pause(val genre: Genre = Genre.JAMAIS, val tous: Int = 60, val duree: Int = 10) {
        enum class Genre { JAMAIS, CHANGEMENT, REGULIER }
    }

    fun pause(p: Pause) = byteArrayOf(0x08, p.genre.ordinal.toByte()) + court(p.tous) + court(p.duree)

    // Bluetooth seulement : la figurine les refuse s'ils arrivent d'Internet.
    fun chercheWifi() = byteArrayOf(0x20)
    fun listeWifi() = byteArrayOf(0x25)
    fun reseau() = byteArrayOf(0x22)
    fun oublie() = byteArrayOf(0x24)

    fun wifi(nom: String, motDePasse: String): ByteArray {
        val n = nom.toByteArray()
        val m = motDePasse.toByteArray()
        require(n.size in 1..32 && m.size in 8..63)
        return byteArrayOf(0x21, n.size.toByte()) + n + m.size.toByte() + m
    }

    fun internet(cleOrdre: ByteArray, cleReponse: ByteArray, sujet: ByteArray, serveur: String): ByteArray {
        require(cleOrdre.size == 32 && cleReponse.size == 32 && sujet.size == 16)
        return byteArrayOf(0x23) + cleOrdre + cleReponse + sujet + serveur.toByteArray()
    }

    // Internet seulement : l'album attend, chiffré, sur le relais.
    fun albumDistant(photos: List<ByteArray>) =
        photos.fold(byteArrayOf(photos.size.toByte())) { album, jpeg -> album + entier(jpeg.size.toLong()) + jpeg }

    fun ordreAlbum(taille: Int, chemin: String) = byteArrayOf(0x30) + entier(taille.toLong()) + chemin.toByteArray()

    private fun court(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())

    /** Quatre octets, le plus faible d'abord. */
    private fun entier(v: Long) = ByteArray(4) { (v shr (8 * it)).toByte() }

    enum class Mode { HASARD, YEUX, PHOTOS, HEURE, NOUVEL_AN }

    data class Etat(val mode: Mode, val photos: Int, val yeux: List<Int>, val pause: Pause = Pause())

    fun litEtat(o: ByteArray): Etat? {
        if (o.size < 7 || o[0].toInt() != 3) return null
        val mode = Mode.entries.getOrNull(o[1].toInt()) ?: return null
        val nombre = o[6].toInt()
        if (nombre < 0 || o.size < 12 + nombre) return null
        val p = 7 + nombre
        fun court(i: Int) = (o[i].toInt() and 255) or ((o[i + 1].toInt() and 255) shl 8)
        val genre = Pause.Genre.entries.getOrNull(o[p].toInt()) ?: return null
        return Etat(mode, o[2].toInt(), o.slice(7 until p).map(Byte::toInt), Pause(genre, court(p + 1), court(p + 3)))
    }

    data class Reseau(val capable: Boolean, val wifi: Lien, val relais: Lien, val nom: String) {
        enum class Lien { ABSENT, EN_COURS, RELIE, ECHEC }
    }

    fun litReseau(o: ByteArray): Reseau? {
        if (o.size < 4 || o.size < 4 + o[3]) return null
        val wifi = Reseau.Lien.entries.getOrNull(o[1].toInt()) ?: return null
        val relais = Reseau.Lien.entries.getOrNull(o[2].toInt()) ?: return null
        return Reseau(o[0].toInt() == 1, wifi, relais, String(o, 4, o[3].toInt()))
    }

    fun litListeWifi(o: ByteArray): List<String> {
        val noms = mutableListOf<String>()
        var i = 0
        while (i < o.size && o[i] in 1..32 && i + 1 + o[i] <= o.size) {
            noms += String(o, i + 1, o[i].toInt())
            i += 1 + o[i]
        }
        return noms
    }
}
