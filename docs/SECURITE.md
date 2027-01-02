# Sécurité

## Ce qui est protégé, et comment

| Risque | Protection |
|---|---|
| Entrer dans ta box par la figurine | Elle n'ouvre aucun port et aucun serveur. Elle fait seulement des appels sortants vers le relais. |
| Lire ou changer le Wi-Fi à distance | Le nom et le mot de passe du Wi-Fi n'arrivent que par Bluetooth. La liste des ordres acceptés par Internet ne contient rien qui touche au Wi-Fi ou aux clés. Aucun ordre ne renvoie le mot de passe. |
| Commander la figurine à ta place | Chaque ordre est chiffré et scellé (AES-256-GCM) avec une clé tirée au sort, connue du téléphone et de la figurine seulement. |
| Rejouer un ancien message | Chaque ordre porte un numéro croissant. Un numéro déjà vu est refusé. |
| Un relais curieux ou malveillant | Il ne voit ni les textes, ni les images, ni les ordres. Il voit les adresses Internet, les heures et la taille des messages. |
| Un voisin en Bluetooth | L'association demande un code au hasard affiché sur la figurine, dans les 5 minutes après son branchement. La liaison est ensuite chiffrée (Secure Connections obligatoire). |
| Installer un autre programme à distance | Aucune mise à jour à distance n'existe. Il faut le câble USB. |
| Réseau Wi-Fi piégé | La figurine refuse les réseaux ouverts ou protégés plus faiblement qu'en WPA2. |

Sur le téléphone, les clés sont dans le coffre d'Android : même l'application ne peut pas les relire. Le mot de passe du Wi-Fi n'y est pas gardé.

## Ce qui reste possible

- **Quelqu'un qui tient la figurine en main** peut lire sa mémoire avec un câble et y trouver le mot de passe du Wi-Fi. Touche « Tout oublier » avant de la donner. En cas de vol, change le mot de passe du Wi-Fi.
- **Une faille inconnue** dans le programme ou les bibliothèques ne peut jamais être exclue. Le Wi-Fi « invité » de la box limite alors les dégâts : la figurine n'y voit pas tes autres appareils.
- **Le relais peut bloquer** les messages, ou tomber en panne. La figurine continue alors son dernier affichage et reste joignable en Bluetooth.
- **Un voisin peut gêner** la connexion Bluetooth, sans pouvoir rien commander.
- La date de validité du certificat du relais n'est pas contrôlée. Le chiffrement des messages n'en dépend pas.

## Détail des messages

`version 1 | compteur (8) | aléa (12) | contenu | sceau (16)`, en base64url. Données scellées en plus : `lutin1`, l'usage (`o` ordre, `f` fichier, `r` réponse) et le compteur. Deux clés de 256 bits : téléphone vers figurine, et figurine vers téléphone. Le sujet du relais est un nombre de 128 bits tiré au sort.
