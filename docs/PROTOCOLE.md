# Échanges

## Bluetooth

Bluetooth basse consommation. La figurine s'annonce sous le nom `Lutin`. Les identifiants ont la forme `7a1c000N-5b0e-4c1d-9d53-1f6e75a2c001`.

| N | Rôle | Sens |
|---|---|---|
| 1 | Service | |
| 2 | Ordre | téléphone vers figurine, avec accusé |
| 3 | Morceau de photo | téléphone vers figurine, sans accusé |
| 4 | Réponse : code de l'ordre, 1re valeur, résultat | figurine vers téléphone |
| 5 | État : version (3), mode, photos, maximum de photos, taille maximale (2 octets), nombre d'yeux, yeux, puis le réglage de l'ordre `08` | lecture |

Résultats : 0 accepté, 1 refusé, 2 photo abîmée, 3 mémoire, 4 pas encore fini. Modes : 0 hasard, 1 yeux, 2 photos, 3 heure, 4 Nouvel An. Les nombres longs commencent par l'octet le plus faible.

| Ordre | Valeurs |
|---|---|
| `01` | Expressions au hasard |
| `02` | 1 à 10 numéros d'yeux |
| `03` | Afficher l'heure |
| `04` | Secondes depuis minuit (4 octets), secondes avant le Nouvel An (4, négatif le 1er janvier), année fêtée (2), millisecondes (2) |
| `05` | Mode Nouvel An |
| `06` | Essai du mode Nouvel An : 50 secondes, puis retour à l'affichage précédent |
| `07` | Fuseau : décalage (4 octets, secondes), prochain changement (4, heure Unix), décalage suivant (4) |
| `08` | L'heure entre les yeux : 0 jamais, 1 à chaque changement, 2 régulièrement ; toutes les X s (2 octets, 5 à 3600) ; pendant Y s (2, 2 à 600) |
| `10` | Nouvel album : nombre de photos |
| `11` | Photo : taille (4 octets), CRC-32 (4 octets). Aucune réponse |
| `12` | Fin de la photo : numéro |
| `13` | Album complet : l'afficher |
| `20` | Chercher les réseaux Wi-Fi |
| `21` | Wi-Fi : longueur du nom, nom, longueur du mot de passe, mot de passe |
| `22` | État du réseau. Réponse : PSRAM, Wi-Fi, relais (0 absent, 1 en cours, 2 relié, 3 échec), longueur du nom, nom |
| `23` | Internet : clé des ordres (32), clé des réponses (32), sujet (16), nom du relais |
| `24` | Effacer le Wi-Fi et les clés |
| `25` | Liste des réseaux trouvés : longueur, nom, et ainsi de suite |

Une photo est un JPEG simple de 240 x 240 pixels, de 24 576 octets au plus. L'ancien album reste intact jusqu'à l'ordre `13`.

Tout exige une liaison associée par code. Les ordres `20` à `25` n'existent qu'en Bluetooth.

## Internet

La figurine écoute le sujet `lutin<32 chiffres hexadécimaux>o` du relais ntfy. Elle répond sur le même sujet terminé par `r`. Messages chiffrés : voir [SECURITE.md](SECURITE.md). Ordres acceptés : `01`, `02`, `03`, `05`, `06`, `07`, `08` et `30`.

`30` : taille du fichier (4 octets), puis son chemin `/file/...` sur le relais. Le fichier chiffré contient le nombre de photos, puis la taille (4 octets) et le contenu de chacune. Il porte le même compteur que l'ordre.

Réponse : résultat, puis l'état décrit plus haut.
