# Échanges Bluetooth

Bluetooth basse consommation. La figurine s'annonce sous le nom `Lutin`. Les identifiants ont la forme `7a1c000N-5b0e-4c1d-9d53-1f6e75a2c001`.

| N | Rôle | Sens |
|---|---|---|
| 1 | Service | |
| 2 | Ordre | téléphone vers figurine, avec accusé |
| 3 | Morceau de photo | téléphone vers figurine, sans accusé |
| 4 | Réponse : code de l'ordre, 1re valeur, résultat | figurine vers téléphone |
| 5 | État : version (2), mode, photos, maximum de photos, taille maximale (2 octets), nombre d'yeux, yeux | lecture |

Résultats : 0 accepté, 1 refusé, 2 photo abîmée, 3 mémoire. Modes : 0 hasard, 1 yeux, 2 photos, 3 heure, 4 Nouvel An. Les nombres longs commencent par l'octet le plus faible.

| Ordre | Valeurs |
|---|---|
| `01` | Expressions au hasard |
| `02` | 1 à 10 numéros d'yeux |
| `03` | Afficher l'heure |
| `04` | Secondes depuis minuit (4 octets), secondes avant le Nouvel An (4, négatif le 1er janvier), année fêtée (2), millisecondes (2) |
| `05` | Mode Nouvel An |
| `06` | Essai du mode Nouvel An : 50 secondes, puis retour à l'affichage précédent |
| `10` | Nouvel album : nombre de photos |
| `11` | Photo : taille (4 octets), CRC-32 (4 octets). Aucune réponse |
| `12` | Fin de la photo : numéro |
| `13` | Album complet : l'afficher |

Une photo est un JPEG simple de 240 x 240 pixels, de 24 576 octets au plus. L'ancien album reste intact jusqu'à l'ordre `13`.
