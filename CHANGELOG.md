# Versions

## 1.2.1 (02/01/2027)

- Les dessins s'ajoutent à la fin du texte, plus au début.
- Tout ce qui suit, arrivé avec la 1.2.0 :
- L'heure entre les yeux : jamais, à chaque changement d'humeur, ou toutes les X secondes pendant Y secondes.
- Onglet Texte : ton message mis en forme dans le rond, avec emoticônes, dessins, décor et couleurs.
- Page Connexion : Wi-Fi de la figurine, et commande à distance par Internet.
- Sécurité : association Bluetooth par code, messages Internet chiffrés de bout en bout. Détails dans `docs/SECURITE.md`.
- Avec le Wi-Fi, la figurine retrouve l'heure toute seule après une coupure.
- **Le programme de la carte change**, et deux réglages de l'IDE Arduino aussi : PSRAM `QSPI PSRAM` et Partition Scheme `No OTA (2MB APP/2MB SPIFFS)`. Les images enregistrées sur la carte sont effacées une fois.

## 1.1.0 (31/12/2026)

- Images : déplace et zoome chaque image dans le rond, ou affiche-la en entier.
- Mode Nouvel An : l'heure, un décompte à partir de 30 secondes, 30 secondes de feux d'artifice à minuit, puis « Joyeuse année ».
- Essai du mode Nouvel An, en 50 secondes.
- Le programme de la carte change aussi : téléverse `YeuxLutin.ino` avec cette version.

## 1.0.0 (31/12/2026)

- Une paire d'yeux au choix, parmi dix.
- Plusieurs paires en boucle, 10 secondes chacune, dans l'ordre choisi.
- Une image de la galerie, ou jusqu'à 20 en boucle, 4 secondes chacune.
- L'heure du téléphone.
- La figurine garde son dernier affichage, même sans le téléphone.
