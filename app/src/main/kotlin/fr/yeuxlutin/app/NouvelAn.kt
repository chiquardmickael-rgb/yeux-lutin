package fr.yeuxlutin.app

import java.time.Duration
import java.time.LocalDateTime

/** Prochain passage à minuit. Le 1er janvier, celui qui vient d'avoir lieu : la fête dure toute la journée. */
class NouvelAn(maintenant: LocalDateTime) {
    val annee: Int = if (maintenant.dayOfYear == 1) maintenant.year else maintenant.year + 1

    /** Secondes à attendre, la seconde entamée comprise. Négatif le 1er janvier. */
    val secondes: Int = Duration.between(maintenant.withNano(0), LocalDateTime.of(annee, 1, 1, 0, 0)).seconds.toInt()

    /** « 9 h 10 min », « 3 jours », ou rien si c'est passé. */
    val attente: String?
        get() = when {
            secondes <= 0 -> null
            secondes < 60 -> "moins d’une minute"
            secondes < 3600 -> "${secondes / 60} min"
            secondes < 86400 -> "${secondes / 3600} h ${secondes / 60 % 60} min"
            secondes < 2 * 86400 -> "1 jour"
            else -> "${secondes / 86400} jours"
        }
}
