# Yeux du lutin

Une figurine imprimée en 3D, dont l'écran rond affiche des yeux, un texte, tes images ou l'heure. Tu choisis depuis ton téléphone Android, en Bluetooth ou par Internet.

## 1. Programmer la figurine

**Câblage** (carte ESP32-S3 SuperMini, USB-C en haut, tout est sur le bord droit) :

| Écran GC9A01 | Carte |
|---|---|
| VCC | 3V3 (surtout pas 5V) |
| GND | GND |
| SCL | 12 |
| SDA | 11 |
| CS | 10 |
| DC | 9 |
| RST | 8 |

**Dans l'IDE Arduino :**

1. Gestionnaire de cartes : installe `esp32` d'Espressif, version 3.3 ou plus.
2. Gestionnaire de bibliothèques : installe `Adafruit GC9A01A`, `Adafruit GFX Library`, `Adafruit BusIO` et `JPEGDEC`.
3. Ouvre `firmware/YeuxLutin/YeuxLutin.ino`.
4. Menu Outils : carte `ESP32S3 Dev Module`, USB CDC On Boot `Enabled`, Flash Size `4MB`, Partition Scheme `No OTA (2MB APP/2MB SPIFFS)`, PSRAM `QSPI PSRAM`.
5. Téléverse. Si le port n'apparaît pas : maintiens BOOT, appuie sur RESET, relâche BOOT.

## 2. Installer l'application

1. Sur le téléphone, télécharge [YeuxLutin.apk](https://github.com/chiquardmickael-rgb/yeux-lutin/releases/latest/download/YeuxLutin.apk).
2. Ouvre le fichier. Si Android refuse, touche **Paramètres**, autorise cette source, puis reviens en arrière.
3. Touche **Installer**, puis confirme le contrôle de sécurité s'il apparaît.
4. À la première connexion, accepte **Appareils à proximité**, puis recopie le code à 6 chiffres affiché par la figurine. Le code ne s'affiche que dans les 5 minutes après son branchement.

Il faut Android 13 ou plus. Pour une mise à jour, installe la nouvelle version par-dessus l'ancienne.

## 3. Utiliser

- **Yeux** : une paire reste affichée. Plusieurs paires défilent en boucle, 10 secondes chacune.
- **L'heure entre les yeux** : à chaque changement d'humeur, ou toutes les X secondes pendant Y secondes.
- **Texte** : ton message, agrandi au maximum dans le rond, avec dessins, décor et couleurs. Il remplace les images.
- **Images** : une image reste affichée. Jusqu'à 20 images défilent, 4 secondes chacune.
- **Cadrage** : touche une image pour la déplacer et zoomer, ou choisis « Voir en entier ».
- **Heure** : l'heure du téléphone.
- **Nouvel An** : l'heure, le décompte des 30 dernières secondes, les feux d'artifice, puis « Joyeuse année ».

La figurine garde ses images et son dernier affichage après une coupure. Sans Wi-Fi, elle oublie l'heure : ouvre l'application pour la lui redonner.

## 4. Commander à distance

1. À côté de la figurine, touche l'engrenage.
2. Touche **Chercher les réseaux**, choisis le tien (2,4 GHz, WPA2 ou WPA3), tape son mot de passe. Le Wi-Fi « invité » de la box est le plus sûr.
3. Touche **Activer la commande à distance**.
4. Choisis **Par Internet**.

Les messages passent par un relais public gratuit, [ntfy.sh](https://ntfy.sh), qui ne peut pas les lire. Il limite le nombre de messages par jour. Tu peux indiquer ton propre serveur ntfy. Un seul téléphone commande à distance : le dernier qui a fait ce réglage.

Ce qui est protégé et ce qui ne l'est pas : [docs/SECURITE.md](docs/SECURITE.md).

## Limites

- Pour associer à nouveau un téléphone déjà connu, oublie d'abord « Lutin » dans ses réglages Bluetooth.
- Un seul téléphone à la fois.

## Compiler

GitHub compile tout à chaque modification. `signature/lutin.p12` est la clé de signature, chiffrée. Son mot de passe est dans le secret `KEYSTORE_PASSWORD` du dépôt. Sans lui, rien n'est publié. Garde une copie de ce mot de passe hors de GitHub : sans elle, plus aucune mise à jour possible.

Échanges Bluetooth : [docs/PROTOCOLE.md](docs/PROTOCOLE.md). Licences : [LICENSES.md](LICENSES.md).
