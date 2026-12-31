/*
  YEUX DU LUTIN - ESP32-S3 SuperMini + TFT rond 1.28" 240x240 GC9A01
  Pilote en Bluetooth par l'application Android "Yeux du lutin".

  Cablage (USB-C en haut, tout est sur le bord droit de la carte) :
     VCC -> 3V3 (surtout pas 5V)    GND -> GND
     SCL -> 12    SDA -> 11    CS -> 10    DC -> 9    RST -> 8

  Bibliotheques a installer (gestionnaire de bibliotheques) :
     Adafruit GC9A01A, Adafruit GFX Library, Adafruit BusIO, JPEGDEC
  Deja fournies avec la carte "esp32" d'Espressif (version 3.3 ou plus) :
     SPI, BLE, LittleFS, Preferences

  Menu Outils :
     Carte            : ESP32S3 Dev Module
     USB CDC On Boot  : Enabled
     Flash Size       : 4MB
     Partition Scheme : Default 4MB with spiffs (1.2MB APP/1.5MB SPIFFS)

  Sans telephone, la figurine reprend toute seule son dernier affichage.
*/

#include <SPI.h>
#include <Adafruit_GFX.h>
#include <Adafruit_GC9A01A.h>
#include <JPEGDEC.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <LittleFS.h>
#include <Preferences.h>

// ---------------------------------------------------------------- Broches
#define TFT_RST  8
#define TFT_DC   9
#define TFT_CS   10
#define TFT_SDA  11
#define TFT_SCL  12
const uint32_t VITESSE_SPI = 40000000;   // a baisser (20000000) si l'image est parasitee

Adafruit_GC9A01A tft(TFT_CS, TFT_DC, TFT_RST);

// --------------------------------------------------------------- Reglages
const uint32_t DUREE_MIN     = 2000;   // duree mini d'une expression (ms)
const uint32_t DUREE_MAX     = 8000;   // duree maxi (ms)
const float    TRANSITION    = 350;    // passage d'une expression a l'autre (ms)
const float    LARME_GROSSIT = 1300;   // formation de la larme (ms)
const float    LARME_RAYON   = 11;     // taille finale de la larme (px)
const uint32_t IMAGE_MS      = 20;     // une image toutes les 20 ms au mieux
const uint32_t BOUCLE_YEUX   = 10000;  // yeux choisis : 10 s chacun
const uint32_t BOUCLE_PHOTO  = 4000;   // photos : 4 s chacune

const int OEIL_Y    = 112;             // centre vertical des yeux
const int OEIL_X[2] = { 71, 169 };     // centre horizontal gauche / droit
const int DEMI      = 48;              // demi-largeur de la zone d'un oeil
const int LARGEUR   = DEMI * 2;
const int FIN       = 3;               // finesse du lissage (3 x 3 echantillons)

// --------------------------------------------------- Couleurs (RGB 5-6-5)
#define NOIR       0x0000
#define BLANC      0xFFFF
#define BLEU       0x2C9F
#define BLEU_NUIT  0x1A74
#define ROUGE      0xE082
#define VERT       0x2D8B
#define VIOLET     0x91DC
#define AMBRE      0xD460
#define EAU        0x4E1F

// ------------------------------------------------------------ Expressions
enum { NEUTRE, HEUREUX, JOIE, COLERE, TRISTE, PETILLANT, SURPRIS,
       ENDORMI, MEFIANT, CLIN_OEIL, NB_EXPRESSIONS };

// Hauteurs relatives au centre de l'oeil (negatif = vers le haut).
// haut / bas : paupieres (-64 et 64 = ouvertes)
// pente : + = colere, - = tristesse.  courbe : arrondi de la paupiere du bas
enum { DEMI_L, DEMI_H, HAUT, PENTE, BAS, COURBE, IRIS, PUPILLE, NB_PARAM };

const float FORMES[NB_EXPRESSIONS][NB_PARAM] = {
  // rx  ry haut pente bas courbe iris pupille
  {  42, 54, -64,   0,  64, 30,   25, 13 },  // NEUTRE
  {  45, 52, -64,   0,  20, 13,   27, 16 },  // HEUREUX
  {  44, 48, -64,   0, -22, 52,    0,  0 },  // JOIE (yeux en arc ^ ^)
  {  45, 50, -20,  20,  40, 20,   20,  9 },  // COLERE
  {  42, 50, -24, -16,  64, 30,   26, 17 },  // TRISTE
  {  46, 58, -64,   0,  64, 30,   36, 28 },  // PETILLANT
  {  46, 62, -64,   0,  64, 30,   15,  7 },  // SURPRIS
  {  44, 46,   6,   0,  64, 30,   24, 13 },  // ENDORMI
  {  45, 48, -14,   5,  18,  8,   20, 10 },  // MEFIANT
  {  44, 54, -64,   0,  40, 40,   26, 15 },  // CLIN_OEIL (l'autre oeil = JOIE)
};
const uint16_t COULEURS[NB_EXPRESSIONS] = {
  BLEU, VERT, VERT, ROUGE, BLEU_NUIT, VIOLET, BLEU, BLEU_NUIT, AMBRE, VERT
};

// ------------------------------------------------------------------- Etat
float    depart[2][NB_PARAM], courant[2][NB_PARAM];
int      expression = NEUTRE, oeilClin = 0;
uint16_t couleurAvant = BLEU, couleurIris = BLEU;
uint32_t debutExpr, dureeExpr, debutCligne, prochainCligne, prochainRegard;
uint32_t derniereImage = 0;
bool     cligne = false;
float    gx = 0, gy = 0, cibleX = 0, cibleY = 0;

enum { L_AUCUNE, L_GROSSIT, L_TOMBE };
int      larmePhase = L_AUCUNE, larmeOeil = 0;
float    larmeR = 0, larmeY = 0, larmeY0 = 0;
uint32_t larmeDebut = 0;

int      ancienHaut[2] = { 240, 240 }, ancienBas[2] = { -1, -1 };
uint16_t tampon[LARGEUR * 240];            // image d'un oeil (46 Ko)
uint16_t fine[FIN][LARGEUR * FIN];         // une ligne en haute definition

// ------------------------------------------- Ce que le telephone a demande
enum { M_HASARD, M_YEUX, M_PHOTOS, M_HEURE };
struct Choix {
  uint8_t mode;
  uint8_t nbYeux;
  uint8_t yeux[NB_EXPRESSIONS];
  uint8_t dossier;                         // album affiche : 0 ou 1
  uint8_t nbPhotos;
};
Choix choix = { M_HASARD, 0, { 0 }, 0, 0 };
Preferences memoire;
struct Ordre { uint8_t taille; uint8_t o[24]; };   // message recu du telephone
int modeAffiche = -1;                      // -1 : ecran a refaire
int rang = 0;                              // position dans la boucle

// ----------------------------------------------------------- Outils dessin
uint16_t melange(uint16_t a, uint16_t b, float k) {
  int r = (a >> 11) + ((b >> 11) - (a >> 11)) * k;
  int v = ((a >> 5) & 63) + (((b >> 5) & 63) - ((a >> 5) & 63)) * k;
  int u = (a & 31) + ((b & 31) - (a & 31)) * k;
  return (r << 11) | (v << 5) | u;
}

// Remplit de x0 a x1 (relatifs au centre de l'oeil), limite a [a, b]
void segment(uint16_t *l, float x0, float x1, float a, float b, uint16_t c) {
  x0 = fmaxf(fmaxf(x0, a), -DEMI);
  x1 = fminf(fminf(x1, b), DEMI);
  int i0 = (int)ceilf((x0 + DEMI) * FIN - 0.5f);
  int i1 = (int)ceilf((x1 + DEMI) * FIN - 0.5f);
  for (int i = i0; i < i1; i++) l[i] = c;
}

void disque(uint16_t *l, float cx, float dy, float r, float a, float b, uint16_t c) {
  if (r <= 0 || fabsf(dy) >= r) return;
  float w = sqrtf(r * r - dy * dy);
  segment(l, cx - w, cx + w, a, b, c);
}

void etoile4(uint16_t *l, float cx, float dy, float r, float a, float b) {
  dy = fabsf(dy);
  if (dy >= r) return;
  float k = 1 - dy / r;
  segment(l, cx - r * k * k * k * k, cx + r * k * k * k * k, a, b, BLANC);
}

// Dessine une ligne haute definition de l'oeil n. dy : hauteur / centre
void ligneOeil(uint16_t *l, int n, const float *p, float dy, float etoile) {
  memset(l, 0, sizeof(uint16_t) * LARGEUR * FIN);
  const float rx = p[DEMI_L], ry = p[DEMI_H], iris = p[IRIS];
  const float pente = n ? -p[PENTE] : p[PENTE];     // symetrie par rapport au nez

  if (fabsf(dy) < ry) {
    float w = rx * sqrtf(1 - dy * dy / (ry * ry));
    float a = -w, b = w;
    float d = (dy - p[HAUT]) * 32;                  // paupiere du haut
    if (fabsf(pente) < 0.1f) { if (d < 0) b = a; }
    else if (pente > 0) b = fminf(b, d / pente);
    else                a = fmaxf(a, d / pente);

    if (a < b) {
      segment(l, a, b, a, b, BLANC);
      float ey = dy - gy;
      disque(l, gx, ey, iris, a, b, couleurIris);
      disque(l, gx, ey, p[PUPILLE], a, b, NOIR);
      if (etoile > 0) {
        etoile4(l, gx - 10, ey + 9, etoile, a, b);
        etoile4(l, gx + 12, ey - 11, 16 - etoile, a, b);
        disque(l, gx + 13, ey + 13, 3, a, b, BLANC);
      } else if (iris > 6) {
        disque(l, gx - iris / 3, ey + iris / 3, iris / 5 + 1, a, b, BLANC);
        disque(l, gx + iris / 3, ey - iris / 3, iris / 10 + 1, a, b, BLANC);
      }
      float db = dy - p[BAS];                       // paupiere du bas
      if (db >= 0) {
        float h = db >= p[COURBE] ? DEMI : rx * sqrtf(db / p[COURBE]);
        segment(l, -h, h, -DEMI, DEMI, NOIR);
      }
    }
  }
  if (larmePhase != L_AUCUNE && larmeOeil == n) {   // larme par-dessus tout
    float t = dy + OEIL_Y - larmeY;
    if (t >= 0) disque(l, 0, t, larmeR, -DEMI, DEMI, EAU);
    else if (t > -2 * larmeR) {
      float w = larmeR + t / 2;
      segment(l, -w, w, -DEMI, DEMI, EAU);
    }
    disque(l, -larmeR / 3, t, larmeR / 4, -DEMI, DEMI, BLANC);
  }
}

void dessineOeil(int n, const float *p, float etoile) {
  // zone utile, reunie avec celle de l'image precedente pour tout effacer
  int haut = OEIL_Y - (int)ceilf(p[DEMI_H]), bas = OEIL_Y + (int)ceilf(p[DEMI_H]);
  if (larmePhase != L_AUCUNE && larmeOeil == n) {
    int lh = (int)(larmeY - 2 * larmeR) - 1, lb = (int)(larmeY + larmeR) + 1;
    if (lh < haut) haut = lh;
    if (lb > bas)  bas = lb;
  }
  int y0 = haut < ancienHaut[n] ? haut : ancienHaut[n];
  int y1 = bas > ancienBas[n] ? bas : ancienBas[n];
  ancienHaut[n] = haut;
  ancienBas[n] = bas;
  if (y0 < 0) y0 = 0;
  if (y1 > 239) y1 = 239;

  uint16_t *q = tampon;
  for (int y = y0; y <= y1; y++) {
    for (int s = 0; s < FIN; s++)
      ligneOeil(fine[s], n, p, y - OEIL_Y + (s + 0.5f) / FIN - 0.5f, etoile);
    for (int x = 0; x < LARGEUR; x++) {             // moyenne = bords lisses
      int r = 0, v = 0, b = 0;
      for (int s = 0; s < FIN; s++)
        for (int k = 0; k < FIN; k++) {
          uint16_t c = fine[s][x * FIN + k];
          r += c >> 11; v += (c >> 5) & 63; b += c & 31;
        }
      const int nb = FIN * FIN;
      *q++ = ((r / nb) << 11) | ((v / nb) << 5) | (b / nb);
    }
  }
  tft.startWrite();
  tft.setAddrWindow(OEIL_X[n] - DEMI, y0, LARGEUR, y1 - y0 + 1);
  tft.writePixels(tampon, (uint32_t)LARGEUR * (y1 - y0 + 1));
  tft.endWrite();
}

// -------------------------------------------------------------- Animations
float cible(int n, int i) {
  int e = (expression == CLIN_OEIL && n == oeilClin) ? (int)JOIE : expression;
  return FORMES[e][i];
}

void commenceExpression(int e, uint32_t t) {
  expression = e;
  oeilClin = random(2);
  memcpy(depart, courant, sizeof(depart));
  couleurAvant = couleurIris;
  debutExpr = t;
  dureeExpr = modeAffiche == M_YEUX ? BOUCLE_YEUX : random(DUREE_MIN, DUREE_MAX + 1);
  prochainRegard = t;
}

void expressionSuivante(uint32_t t) {
  if (modeAffiche == M_YEUX) {
    if (choix.nbYeux < 2) { debutExpr = t - (uint32_t)TRANSITION - 1; return; }  // un seul choix : il reste
    rang = (rang + 1) % choix.nbYeux;
    commenceExpression(choix.yeux[rang], t);
    return;
  }
  int e;
  do e = random(NB_EXPRESSIONS); while (e == expression);   // jamais 2 de suite
  commenceExpression(e, t);
}

void animeForme(uint32_t t) {
  float k = fminf((t - debutExpr) / TRANSITION, 1);
  k = k * k * (3 - 2 * k);                          // depart et arrivee en douceur
  couleurIris = melange(couleurAvant, COULEURS[expression], k);
  for (int n = 0; n < 2; n++)
    for (int i = 0; i < NB_PARAM; i++)
      courant[n][i] = depart[n][i] + (cible(n, i) - depart[n][i]) * k;
}

void animeRegard(uint32_t t, float dt) {
  if ((int32_t)(t - prochainRegard) >= 0) {
    prochainRegard = t + random(600, 2200);
    cibleX = random(-9, 10);
    cibleY = random(-7, 8);
    switch (expression) {
      case COLERE:    cibleX /= 2; cibleY = 6; break;
      case TRISTE:    cibleX /= 2; cibleY = 9; break;
      case PETILLANT:
      case SURPRIS:   cibleX /= 4; cibleY /= 4; break;
      case ENDORMI:   cibleY = 14; break;
      case MEFIANT:   cibleX = cibleX < 0 ? -14 : 14; cibleY = 2; break;
    }
  }
  float k = 1 - expf(-dt / 60);                     // mouvement vif puis amorti
  gx += (cibleX - gx) * k;
  gy += (cibleY - gy) * k;
}

float ouverture(uint32_t t) {                       // 1 = ouvert, 0 = ferme
  if (!cligne) {
    if ((int32_t)(t - prochainCligne) < 0) return 1;
    cligne = true;
    debutCligne = t;
  }
  float duree = expression == ENDORMI ? 450 : 110;  // demi-clignement (ms)
  float e = (t - debutCligne) / duree;
  if (e >= 2) {
    cligne = false;
    prochainCligne = t + random(1500, 5000);
    return 1;
  }
  return fabsf(1 - e);
}

void animeLarme(uint32_t t) {
  bool triste = expression == TRISTE;
  float e = t - larmeDebut;
  switch (larmePhase) {
    case L_AUCUNE:
      if (triste && t - debutExpr > TRANSITION) {
        larmeOeil = !larmeOeil;                     // un oeil puis l'autre
        larmePhase = L_GROSSIT;
        larmeDebut = t;
        larmeR = 1;
        larmeY = OEIL_Y + 47;
      }
      break;
    case L_GROSSIT:
      larmeR = 1 + (LARME_RAYON - 1) * fminf(e / LARME_GROSSIT, 1);
      larmeY = OEIL_Y + 46 + larmeR;
      if (e >= LARME_GROSSIT || !triste) {          // trop lourde : elle tombe
        larmePhase = L_TOMBE;
        larmeDebut = t;
        larmeY0 = larmeY;
      }
      break;
    case L_TOMBE:
      larmeY = larmeY0 + e * e / 6000;              // chute acceleree
      if (larmeY > 240 + 2 * larmeR) larmePhase = L_AUCUNE;
      break;
  }
}

// ------------------------------------------------------------------- Yeux
void ouvreYeux(uint32_t t) {
  tft.fillScreen(NOIR);
  for (int n = 0; n < 2; n++) { ancienHaut[n] = 240; ancienBas[n] = -1; }
  larmePhase = L_AUCUNE;
  cligne = false;
  prochainCligne = t + 1500;
  rang = 0;
  commenceExpression(modeAffiche == M_YEUX ? choix.yeux[0] : (int)NEUTRE, t);
}

void afficheYeux(uint32_t t) {
  if (t - derniereImage < IMAGE_MS) { delay(1); return; }
  float dt = t - derniereImage;
  derniereImage = t;

  if (t - debutExpr >= dureeExpr) expressionSuivante(t);
  animeForme(t);
  animeRegard(t, dt);
  animeLarme(t);
  float ouvert = ouverture(t);

  float etoile = 0;
  if (expression == PETILLANT && t - debutExpr > TRANSITION)
    etoile = 8 + 5 * sinf(t / 190.0f);              // scintillement

  for (int n = 0; n < 2; n++) {
    float p[NB_PARAM];
    memcpy(p, courant[n], sizeof(p));
    if (ouvert < 1 && p[IRIS] > 8) {                // clignement : oeil ecrase
      p[DEMI_H] = fmaxf(p[DEMI_H] * ouvert, 2.5f);
      p[HAUT] *= ouvert;
      if (p[BAS] < 64) p[BAS] = 3 + (p[BAS] - 3) * ouvert;
    }
    dessineOeil(n, p, etoile);
  }
}

// ----------------------------------------------------------------- Photos
const int      MAX_PHOTOS = 20;
const uint32_t MAX_OCTETS = 24576;         // taille maxi d'une photo JPEG
uint8_t  lue[MAX_OCTETS];                  // photo a afficher
JPEGDEC  jpeg;
uint32_t debutPhoto = 0;
int      photoAffichee = -1;

int dessineBloc(JPEGDRAW *b) {
  if (b->x < 0 || b->y < 0 || b->x + b->iWidth > 240 || b->y + b->iHeight > 240) return 0;
  tft.startWrite();
  tft.setAddrWindow(b->x, b->y, b->iWidth, b->iHeight);
  tft.writePixels(b->pPixels, (uint32_t)b->iWidth * b->iHeight);
  tft.endWrite();
  return 1;
}

String chemin(int dossier, int numero) {
  return String(dossier ? "/b/" : "/a/") + numero + ".jpg";
}

bool affichePhoto(int numero) {
  File f = LittleFS.open(chemin(choix.dossier, numero), "r");
  if (!f) return false;
  size_t n = f.size() <= MAX_OCTETS ? f.read(lue, MAX_OCTETS) : 0;
  f.close();
  if (n == 0 || !jpeg.openRAM(lue, n, dessineBloc)) return false;
  jpeg.setPixelType(RGB565_LITTLE_ENDIAN);
  bool ok = jpeg.decode(0, 0, 0);
  jpeg.close();
  return ok;
}

void affichePhotos(uint32_t t) {
  if (photoAffichee >= 0 && (choix.nbPhotos < 2 || t - debutPhoto < BOUCLE_PHOTO)) { delay(5); return; }
  photoAffichee = (photoAffichee + 1) % choix.nbPhotos;
  debutPhoto = t;
  if (!affichePhoto(photoAffichee)) Serial.printf("Photo %d illisible\n", photoAffichee);
}

// ------------------------------------------------------------------ Heure
// Le telephone envoie son heure locale a chaque connexion. Le compteur de
// l'ESP32 la fait avancer ensuite ; elle est perdue a la coupure du courant.
bool    heureConnue = false;
int64_t heureRecue = 0, compteurRecu = 0;
int     chiffreAffiche[4], secondeAffichee;

uint32_t secondesDuJour() {
  return (uint32_t)((heureRecue + (esp_timer_get_time() - compteurRecu) / 1000000) % 86400);
}

float distanceTrait(float x, float y, float ax, float ay, float bx, float by) {
  float dx = bx - ax, dy = by - ay;
  float k = dx || dy ? ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy) : 0;
  k = k < 0 ? 0 : k > 1 ? 1 : k;
  return hypotf(x - ax - k * dx, y - ay - k * dy);
}

void envoieZone(int x, int y, int w, int h) {
  tft.startWrite();
  tft.setAddrWindow(x, y, w, h);
  tft.writePixels(tampon, (uint32_t)w * h);
  tft.endWrite();
}

const float CH_L = 28, CH_H = 32, CH_E = 5.5;      // chiffre : largeur, demi-hauteur, demi-epaisseur
const int   CH_X[4] = { 28, 76, 136, 184 }, CH_Y = 88, MARGE = 7;
const uint16_t CLAIR = 0xEFBF, MENTHE = 0x3FB8, DISCRET = 0x1968;

void dessineChiffre(int place, int valeur) {
  // segments a b c d e f g, comme un reveil mais aux bouts ronds
  static const uint8_t SEGMENTS[10] = { 0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F };
  static const uint8_t T[7][4] = { {0,0,1,0}, {1,0,1,1}, {1,1,1,2}, {0,2,1,2}, {0,1,0,2}, {0,0,0,1}, {0,1,1,1} };
  const int w = (int)CH_L + 2 * MARGE, h = (int)(2 * CH_H) + 2 * MARGE;
  for (int y = 0; y < h; y++)
    for (int x = 0; x < w; x++) {
      float d = 99;
      for (int i = 0; i < 7; i++)
        if (SEGMENTS[valeur] >> i & 1)
          d = fminf(d, distanceTrait(x - MARGE, y - MARGE, T[i][0] * CH_L, T[i][1] * CH_H, T[i][2] * CH_L, T[i][3] * CH_H));
      float k = CH_E + 0.5f - d;
      tampon[y * w + x] = melange(NOIR, CLAIR, k < 0 ? 0 : k > 1 ? 1 : k);
    }
  envoieZone(CH_X[place] - MARGE, CH_Y - MARGE, w, h);
}

void dessinePoint(float cx, float cy, float r, uint16_t c) {
  int x0 = (int)(cx - r) - 1, y0 = (int)(cy - r) - 1, w = (int)(2 * r) + 4;
  for (int y = 0; y < w; y++)
    for (int x = 0; x < w; x++) {
      float k = r + 0.5f - hypotf(x0 + x - cx, y0 + y - cy);
      tampon[y * w + x] = melange(NOIR, c, k < 0 ? 0 : k > 1 ? 1 : k);
    }
  envoieZone(x0, y0, w, w);
}

void pointSeconde(int s, uint16_t c) {
  float a = s * (float)M_PI / 30;
  dessinePoint(119.5f + 111 * sinf(a), 119.5f - 111 * cosf(a), s % 5 ? 1.8f : 3.2f, c);
}

void ouvreHeure() {
  tft.fillScreen(NOIR);
  for (int &c : chiffreAffiche) c = -1;
  secondeAffichee = -1;
  dessinePoint(119.5f, CH_Y + 20, 4.5f, MENTHE);
  dessinePoint(119.5f, CH_Y + 44, 4.5f, MENTHE);
}

void afficheHeure() {
  uint32_t t = secondesDuJour();
  int s = t % 60, m = t / 60 % 60, h = t / 3600;
  if (s == secondeAffichee) { delay(10); return; }
  const int v[4] = { h / 10, h % 10, m / 10, m % 10 };
  for (int i = 0; i < 4; i++)
    if (v[i] != chiffreAffiche[i]) dessineChiffre(i, chiffreAffiche[i] = v[i]);
  if (secondeAffichee < 0 || s < secondeAffichee)   // nouvelle minute : tour complet
    for (int i = 0; i < 60; i++) pointSeconde(i, i <= s ? MENTHE : DISCRET);
  else
    for (int i = secondeAffichee + 1; i <= s; i++) pointSeconde(i, MENTHE);
  secondeAffichee = s;
}

// -------------------------------------------------------------- Bluetooth
// Un ordre = 1 octet de code, puis ses valeurs. Voir docs/PROTOCOLE.md
#define UUID_SERVICE "7a1c0001-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_ORDRE   "7a1c0002-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_DONNEES "7a1c0003-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_REPONSE "7a1c0004-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_ETAT    "7a1c0005-5b0e-4c1d-9d53-1f6e75a2c001"

enum { O_HASARD = 0x01, O_YEUX = 0x02, O_HEURE = 0x03, O_REGLE_HEURE = 0x04,
       O_ALBUM = 0x10, O_PHOTO = 0x11, O_PHOTO_FIN = 0x12, O_ALBUM_FIN = 0x13 };
enum { REP_OK = 0, REP_REFUS = 1, REP_ABIMEE = 2, REP_MEMOIRE = 3 };

QueueHandle_t      ordres;                 // du Bluetooth vers la boucle principale
BLECharacteristic *carReponse, *carEtat;
volatile bool      relancePub = false;

uint8_t           recue[MAX_OCTETS];       // photo en cours de reception
volatile uint32_t recueTaille = 0, recuePos = 0, recueCrc = 0;
volatile bool     recueOccupee = false;    // la boucle l'enregistre : ne pas y toucher
int               albumPrevu = 0, albumRecu = 0;

uint32_t lit32(const uint8_t *o) {
  return o[0] | (uint32_t)o[1] << 8 | (uint32_t)o[2] << 16 | (uint32_t)o[3] << 24;
}

class RecoitOrdre : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    Ordre x;
    size_t n = c->getLength();
    if (n < 1 || n > sizeof(x.o)) return;
    x.taille = n;
    memcpy(x.o, c->getData(), n);
    if (x.o[0] == O_PHOTO) {               // a preparer avant l'arrivee des donnees
      if (n < 9 || recueOccupee) return;
      uint32_t taille = lit32(x.o + 1);
      recueTaille = taille <= MAX_OCTETS ? taille : 0;
      recueCrc = lit32(x.o + 5);
      recuePos = 0;
      return;
    }
    if (x.o[0] == O_PHOTO_FIN) recueOccupee = true;
    if (xQueueSend(ordres, &x, 0) != pdTRUE && x.o[0] == O_PHOTO_FIN) recueOccupee = false;
  }
};

class RecoitDonnees : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    size_t n = c->getLength();
    if (recueOccupee || n > recueTaille - recuePos) return;
    memcpy(recue + recuePos, c->getData(), n);
    recuePos = recuePos + n;
  }
};

class SuitConnexion : public BLEServerCallbacks {
  void onDisconnect(BLEServer *) override { relancePub = true; }
};

uint32_t crc32(const uint8_t *o, size_t n) {
  uint32_t c = 0xFFFFFFFF;
  while (n--) {
    c ^= *o++;
    for (int i = 0; i < 8; i++) c = c >> 1 ^ (c & 1 ? 0xEDB88320 : 0);
  }
  return ~c;
}

void videDossier(int dossier) {
  for (int i = 0; i < MAX_PHOTOS; i++)
    if (LittleFS.exists(chemin(dossier, i))) LittleFS.remove(chemin(dossier, i));
}

int enregistrePhoto(int numero) {
  if (numero != albumRecu || numero >= albumPrevu) return REP_REFUS;
  if (recueTaille == 0 || recuePos != recueTaille || crc32(recue, recueTaille) != recueCrc) return REP_ABIMEE;
  // la photo doit etre un JPEG simple de 240 x 240
  if (!jpeg.openRAM(recue, recueTaille, dessineBloc)) return REP_ABIMEE;
  bool bonne = jpeg.getWidth() == 240 && jpeg.getHeight() == 240;
  jpeg.close();
  if (!bonne) return REP_ABIMEE;
  File f = LittleFS.open(chemin(!choix.dossier, numero), "w", true);
  if (!f) return REP_MEMOIRE;
  size_t n = f.write(recue, recueTaille);
  f.close();
  if (n != recueTaille) return REP_MEMOIRE;
  albumRecu++;
  return REP_OK;
}

void publieEtat() {
  uint8_t e[7 + NB_EXPRESSIONS] = { 1, choix.mode, choix.nbPhotos, MAX_PHOTOS,
                                    (uint8_t)(MAX_OCTETS & 255), (uint8_t)(MAX_OCTETS >> 8), choix.nbYeux };
  memcpy(e + 7, choix.yeux, choix.nbYeux);
  carEtat->setValue(e, 7 + choix.nbYeux);
}

void retient() {                           // a relire au prochain demarrage
  memoire.putBytes("choix", &choix, sizeof(choix));
  publieEtat();
  modeAffiche = -1;
}

int execute(const Ordre &x) {
  switch (x.o[0]) {
    case O_HASARD:
      choix.mode = M_HASARD;
      retient();
      return REP_OK;
    case O_YEUX: {
      int n = x.taille - 1;
      if (n < 1 || n > NB_EXPRESSIONS) return REP_REFUS;
      for (int i = 0; i < n; i++) if (x.o[1 + i] >= NB_EXPRESSIONS) return REP_REFUS;
      choix.mode = M_YEUX;
      choix.nbYeux = n;
      memcpy(choix.yeux, x.o + 1, n);
      retient();
      return REP_OK;
    }
    case O_HEURE:
      if (!heureConnue) return REP_REFUS;
      choix.mode = M_HEURE;
      retient();
      return REP_OK;
    case O_REGLE_HEURE:                    // secondes depuis minuit
      if (x.taille < 5 || lit32(x.o + 1) >= 86400) return REP_REFUS;
      heureRecue = lit32(x.o + 1);
      compteurRecu = esp_timer_get_time();
      if (!heureConnue && choix.mode == M_HEURE) modeAffiche = -1;
      heureConnue = true;
      return REP_OK;
    case O_ALBUM:                          // l'album affiche reste intact jusqu'a la fin
      if (x.taille < 2 || x.o[1] < 1 || x.o[1] > MAX_PHOTOS) return REP_REFUS;
      albumPrevu = x.o[1];
      albumRecu = 0;
      videDossier(!choix.dossier);
      return REP_OK;
    case O_PHOTO_FIN: {
      int r = x.taille < 2 ? (int)REP_REFUS : enregistrePhoto(x.o[1]);
      recueTaille = 0;
      recuePos = 0;
      recueOccupee = false;
      return r;
    }
    case O_ALBUM_FIN:
      if (albumPrevu == 0 || albumRecu != albumPrevu) return REP_REFUS;
      choix.dossier = !choix.dossier;
      choix.nbPhotos = albumPrevu;
      choix.mode = M_PHOTOS;
      albumPrevu = 0;
      retient();
      videDossier(!choix.dossier);         // l'ancien album
      return REP_OK;
  }
  return REP_REFUS;
}

void ouvreBluetooth() {
  ordres = xQueueCreate(8, sizeof(Ordre));
  BLEDevice::init("Lutin");
  BLEDevice::setMTU(517);
  BLEServer *serveur = BLEDevice::createServer();
  serveur->setCallbacks(new SuitConnexion());
  BLEService *service = serveur->createService(BLEUUID(UUID_SERVICE), 20);
  service->createCharacteristic(UUID_ORDRE, BLECharacteristic::PROPERTY_WRITE)->setCallbacks(new RecoitOrdre());
  service->createCharacteristic(UUID_DONNEES, BLECharacteristic::PROPERTY_WRITE_NR)->setCallbacks(new RecoitDonnees());
  carReponse = service->createCharacteristic(UUID_REPONSE, BLECharacteristic::PROPERTY_NOTIFY);
  carEtat = service->createCharacteristic(UUID_ETAT, BLECharacteristic::PROPERTY_READ);
  publieEtat();
  service->start();
  BLEAdvertising *pub = BLEDevice::getAdvertising();
  pub->addServiceUUID(UUID_SERVICE);
  pub->setScanResponse(true);
  BLEDevice::startAdvertising();
}

void traiteBluetooth() {
  Ordre x;
  while (xQueueReceive(ordres, &x, 0) == pdTRUE) {
    uint8_t r[3] = { x.o[0], (uint8_t)(x.taille > 1 ? x.o[1] : 0), (uint8_t)execute(x) };
    carReponse->setValue(r, 3);
    carReponse->notify();
  }
  if (relancePub) {                        // telephone parti : se rendre a nouveau visible
    relancePub = false;
    delay(200);
    BLEDevice::startAdvertising();
  }
}

// ------------------------------------------------------------- Programme
void setup() {
  Serial.begin(115200);
  SPI.begin(TFT_SCL, -1, TFT_SDA, -1);     // l'ecran ne renvoie rien : pas de MISO
  tft.begin(VITESSE_SPI);
  tft.setRotation(0);                      // 0 a 3 selon le sens de montage
  tft.fillScreen(NOIR);

  if (!LittleFS.begin(true)) Serial.println("Memoire des photos indisponible");
  memoire.begin("lutin", false);
  Choix lu;
  if (memoire.getBytes("choix", &lu, sizeof(lu)) == sizeof(lu) && lu.mode <= M_HEURE &&
      lu.nbYeux <= NB_EXPRESSIONS && lu.nbPhotos <= MAX_PHOTOS && lu.dossier <= 1) {
    choix = lu;
    for (uint8_t &y : choix.yeux) if (y >= NB_EXPRESSIONS) y = NEUTRE;
  }

  for (int n = 0; n < 2; n++)
    for (int i = 0; i < NB_PARAM; i++) depart[n][i] = courant[n][i] = cible(n, i);
  derniereImage = millis();
  ouvreBluetooth();
}

void loop() {
  traiteBluetooth();
  uint32_t t = millis();

  // demande impossible pour l'instant (heure inconnue, album vide) : yeux au hasard
  int voulu = choix.mode;
  if ((voulu == M_HEURE && !heureConnue) || (voulu == M_PHOTOS && choix.nbPhotos == 0) ||
      (voulu == M_YEUX && choix.nbYeux == 0)) voulu = M_HASARD;

  if (voulu != modeAffiche) {
    modeAffiche = voulu;
    if (voulu == M_PHOTOS) { tft.fillScreen(NOIR); photoAffichee = -1; }
    else if (voulu == M_HEURE) ouvreHeure();
    else ouvreYeux(t);
  }
  if (voulu == M_PHOTOS) affichePhotos(t);
  else if (voulu == M_HEURE) afficheHeure();
  else afficheYeux(t);
}
