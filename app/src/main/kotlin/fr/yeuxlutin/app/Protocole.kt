package fr.yeuxlutin.app

import java.time.LocalDateTime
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

    /** Quatre octets, le plus faible d'abord. */
    private fun entier(v: Long) = ByteArray(4) { (v shr (8 * it)).toByte() }

    enum class Mode { HASARD, YEUX, PHOTOS, HEURE, NOUVEL_AN }

    data class Etat(val mode: Mode, val photos: Int, val yeux: List<Int>)

    fun litEtat(o: ByteArray): Etat? {
        if (o.size < 7 || o[0].toInt() !in 1..2) return null
        val mode = Mode.entries.getOrNull(o[1].toInt()) ?: return null
        val nombre = o[6].toInt()
        if (nombre < 0 || o.size < 7 + nombre) return null
        return Etat(mode, o[2].toInt(), o.slice(7 until 7 + nombre).map(Byte::toInt))
    }
}
