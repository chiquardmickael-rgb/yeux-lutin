#!/usr/bin/env python3
"""Essai sur émulateur : les onglets, la page Connexion, une vraie photo de la galerie, l'absence de figurine. Captures à l'appui."""
import base64
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "fr.yeuxlutin.app"
os.makedirs("captures", exist_ok=True)


def adb(*a, binaire=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=90)
    return r.stdout if binaire else r.stdout.decode(errors="replace")


def noeuds():
    for _ in range(6):
        adb("shell", "uiautomator dump /sdcard/ui.xml")
        try:
            tous = list(ET.fromstring(adb("exec-out", "cat /sdcard/ui.xml", binaire=True)).iter("node"))
        except ET.ParseError:
            time.sleep(1)
            continue
        attente = next((n for n in tous if n.get("text") == "Wait"), None)
        if attente is None:
            return tous
        touche(attente)
        time.sleep(5)
    return []


def textes(n):
    return [n.get("text") or "", n.get("content-desc") or ""]


def cherche(texte, essais=15):
    for _ in range(essais):
        tous = noeuds()
        n = next((n for n in tous if texte in textes(n)), None)
        if n is None:
            n = next((n for n in tous if any(texte in t for t in textes(n))), None)
        if n is not None:
            return n
        time.sleep(1)
    capture("echec")
    print(adb("logcat", "-d", "-b", "crash"))
    print("::error::Introuvable :", texte, [t for n in noeuds() for t in textes(n) if t])
    sys.exit(1)


def touche(n):
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
    adb("shell", f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(1.2)


def defile(texte, sens=1):
    """Fait défiler la page jusqu'à ce que le texte soit visible."""
    for _ in range(12):
        n = next((n for n in noeuds() if any(texte in t for t in textes(n))), None)
        if n is not None and "][" in n.get("bounds"):
            y1, y2 = [int(v) for v in re.findall(r"-?\d+", n.get("bounds"))][1::2]
            if y2 - y1 > 60:
                return n
        adb("shell", "input swipe 1060 1400 1060 900 400" if sens > 0 else "input swipe 1060 900 1060 1400 400")
        time.sleep(0.6)
    return cherche(texte, 1)


def capture(nom):
    time.sleep(1)
    with open(f"captures/{nom}.png", "wb") as f:
        f.write(adb("exec-out", "screencap -p", binaire=True))


print(adb("install", "-r", sys.argv[1]))
for p in ("BLUETOOTH_SCAN", "BLUETOOTH_CONNECT"):
    adb("shell", f"pm grant {PKG} android.permission.{p}")
adb("shell", "cmd uimode night yes")
adb("shell", "svc bluetooth disable")
time.sleep(2)

# Une image de contrôle dans la galerie : quatre coins de couleurs différentes.
adb("push", os.path.join(os.path.dirname(__file__), "mire.jpg"), "/sdcard/Pictures/mire.jpg")
adb("shell", "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/mire.jpg")

adb("shell", f"am start -W -n {PKG}/.MainActivity")
cherche("Figurine non connectée")
cherche("Choisis au moins une paire")
capture("1_yeux")
touche(cherche("Colère"))
cherche("Afficher : Colère")
touche(cherche("Joie"))
cherche("Afficher les 2 paires en boucle")
capture("2_yeux_choisis")

touche(defile("L’heure régulièrement"))
defile("Le réglage part")
cherche("Pendant 10 s")
capture("2b_heure_entre_les_yeux")
touche(defile("Texte", -1))
cherche("Aperçu de l’écran rond")
touche(defile("Gâteau d’anniversaire"))
touche(defile("Sapins"))
capture("2c_dessins")
defile("Aperçu de l’écran rond", -1)
capture("2d_texte")
touche(defile("Réglages de connexion", -1))
cherche("Wi-Fi de la figurine")
capture("2e_connexion")
defile("Protéger ta maison")
capture("2f_protection")
touche(cherche("Retour"))

touche(cherche("Images"))
cherche("Aucune image choisie")
capture("3_images")
touche(cherche("Ouvrir la galerie"))
time.sleep(4)
capture("4_galerie")
photo = next((n for n in noeuds() if (n.get("content-desc") or "").startswith("Photo taken")), None)
if photo is not None:
    touche(photo)
    for mot in ("Add", "Done"):
        bouton = next((n for n in noeuds() if any(t.startswith(mot) for t in textes(n))), None)
        if bouton is not None:
            touche(bouton)
            break
    cherche("Afficher l’image")
    capture("5_image_choisie")
    touche(cherche("Image 1"))
    cherche("Cadrer l’image")
    adb("shell", "input swipe 540 900 840 900 500")
    capture("5b_deplacee")
    adb("shell", "input swipe 540 800 540 1050 500")
    capture("5b_descendue")
    touche(cherche("Voir en entier"))
    capture("5c_en_entier")
    touche(cherche("Valider"))
    cherche("Afficher l’image")
    capture("5d_valide")
else:
    print("::warning::Sélecteur de photos sans image : choix d'une photo non essayé.")
    adb("shell", "input keyevent BACK")

touche(cherche("Heure"))
cherche("Afficher l’heure")
capture("6_heure")
touche(cherche("Nouvel An"))
cherche("Activer le mode Nouvel An")
capture("6b_nouvel_an")
touche(cherche("Heure"))
adb("shell", "cmd uimode night no")
time.sleep(3)
cherche("Afficher l’heure")
capture("7_heure_clair")

# Sans figurine, l'application doit l'expliquer, pas se fermer.
adb("shell", "svc bluetooth enable")
time.sleep(6)
touche(cherche("Connecter la figurine"))
cherche("introuvable", 30)
capture("8_introuvable")

panne = adb("logcat", "-d", "-b", "crash")
if PKG in panne:
    print(panne)
    print("::error::L'application s'est fermée.")
    sys.exit(1)
print("Essai réussi.")
