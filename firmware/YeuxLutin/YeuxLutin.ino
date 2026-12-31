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
uint16_t tampon[120 * 240];                // image d'un oeil, ou ecran entier en 256 couleurs
uint16_t fine[FIN][LARGEUR * FIN];         // une ligne en haute definition

// ------------------------------------------- Ce que le telephone a demande
enum { M_HASARD, M_YEUX, M_PHOTOS, M_HEURE, M_NOUVEL_AN };
struct Choix {
  uint8_t mode;
  uint8_t nbYeux;
  uint8_t yeux[NB_EXPRESSIONS];
  uint8_t dossier;                         // album affiche : 0 ou 1
  uint8_t nbPhotos;
};
Choix choix = { M_HASARD, 0, { 0 }, 0, 0 };
Preferences memoire;
struct Fusee { float x, y, vy, but; uint8_t teinte; bool active; };
struct Etincelle { float x, y, vx, vy; float vie; uint8_t teinte; };
struct Lettre { uint8_t code; uint16_t debut; uint8_t l, h; int8_t x, y; uint8_t avance; };   // dessin d'une lettre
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
int64_t heureRecue = 0, compteurRecu = 0;  // en microsecondes
int     chiffreAffiche[4], secondeAffichee;

uint32_t secondesDuJour() {
  return (uint32_t)((heureRecue + esp_timer_get_time() - compteurRecu) / 1000000 % 86400);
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

// Segments a b c d e f g, comme un reveil mais aux bouts ronds
void dessineSegments(int valeur, int px, int py, float larg, float haut, float ep, int marge, uint16_t c) {
  static const uint8_t SEGMENTS[10] = { 0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F };
  static const uint8_t T[7][4] = { {0,0,1,0}, {1,0,1,1}, {1,1,1,2}, {0,2,1,2}, {0,1,0,2}, {0,0,0,1}, {0,1,1,1} };
  const int w = (int)larg + 2 * marge, h = (int)(2 * haut) + 2 * marge;
  for (int y = 0; y < h; y++)
    for (int x = 0; x < w; x++) {
      float d = 99;
      for (int i = 0; i < 7; i++)
        if (SEGMENTS[valeur] >> i & 1)
          d = fminf(d, distanceTrait(x - marge, y - marge, T[i][0] * larg, T[i][1] * haut, T[i][2] * larg, T[i][3] * haut));
      float k = ep + 0.5f - d;
      tampon[y * w + x] = melange(NOIR, c, k < 0 ? 0 : k > 1 ? 1 : k);
    }
  envoieZone(px - marge, py - marge, w, h);
}

void dessineChiffre(int place, int valeur) {
  dessineSegments(valeur, CH_X[place], CH_Y, CH_L, CH_H, CH_E, MARGE, CLAIR);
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

// -------------------------------------------------------------- Nouvel An
// Heure normale, decompte des 30 dernieres secondes, 30 s de feux d'artifice,
// puis le message pendant toute la journee du 1er janvier.
const int DECOMPTE = 30, FEUX = 30;        // secondes
int64_t  minuitRecu = 0;                   // du telephone : microsecondes avant minuit (negatif apres)
int      annee = 0;                        // annee a feter ; 0 : inconnue
bool     essai = false;                    // apercu demande par le telephone
int64_t  essaiDebut = 0;
enum { P_RIEN, P_HEURE, P_DECOMPTE, P_FEUX, P_MESSAGE };
int      phase = P_RIEN, nombreAffiche = -1;

const uint16_t CORAIL = 0xFB8C;

// Lettres du message, tirees de la police Space Grotesk (licence OFL 1.1).
// Transparence sur 4 bits, 8 pixels par nombre.
const Lettre LETTRES[] = {
  { 74, 0, 25, 30, 0, 12, 25 },
  { 111, 94, 25, 22, 0, 20, 25 },
  { 121, 163, 25, 28, 0, 21, 25 },
  { 101, 251, 24, 22, 0, 20, 24 },
  { 117, 317, 25, 21, 0, 21, 25 },
  { 115, 383, 21, 22, 0, 20, 21 },
  { 97, 441, 24, 22, 0, 20, 24 },
  { 110, 507, 25, 21, 0, 20, 25 },
  { 233, 573, 24, 30, 0, 12, 24 },
  { 48, 663, 27, 31, 0, 11, 27 },
  { 49, 768, 19, 29, 0, 12, 19 },
  { 50, 837, 24, 30, 0, 11, 24 },
  { 51, 927, 25, 30, 0, 12, 25 },
  { 52, 1021, 26, 29, 0, 12, 26 },
  { 53, 1116, 25, 30, 0, 12, 25 },
  { 54, 1210, 25, 31, 0, 11, 25 },
  { 55, 1307, 23, 29, 0, 12, 23 },
  { 56, 1391, 25, 31, 0, 11, 25 },
  { 57, 1488, 25, 31, 0, 11, 25 },
};
const uint32_t PIXELS_LETTRES[] = {
  0x0, 0xFFFFFFF0, 0xFFFFFFF, 0x0, 0xFFFFFF00, 0xFFFFFFFF, 0x0, 0xFFFFF000, 0xFFFFFFFF, 0xF, 0xFFFF0000, 0xFFFFFFFF,
  0xFF, 0x99900000, 0xAFFFFF99, 0x999, 0x0, 0xFFFFF000, 0x3, 0x0, 0xFFFF0000, 0x3F, 0x0, 0xFFF00000,
  0x3FF, 0x0, 0xFF000000, 0x3FFF, 0x0, 0xF0000000, 0x3FFFF, 0x0, 0x0, 0x3FFFFF, 0x0, 0x0,
  0x3FFFFF0, 0x0, 0x0, 0x3FFFFF00, 0x0, 0x0, 0xFFFFF000, 0x3, 0x0, 0xFFFF0000, 0x3F, 0x0,
  0xFFF00000, 0x3FF, 0x0, 0xFF000000, 0x3FFF, 0x14444400, 0xF0000000, 0x3FFFF, 0xFFFFF000, 0x3, 0x3FFFFF, 0xFFFF0000,
  0x3F, 0x3FFFFF0, 0xFFF00000, 0x3FF, 0x2FFFFF00, 0xFE000000, 0x4FFF, 0xFFFFF200, 0xC0000001, 0x8FFFF, 0xFFFF5000, 0xE,
  0x2EFFFF8, 0xFFFD0000, 0xBF, 0xEFFFFF30, 0xFFFC5236, 0x6FF, 0xFFFFB000, 0xFFFFFFFF, 0x1EFF, 0xFFD10000, 0xFFFFFFFF, 0x4FFF,
  0xC2000000, 0xFFFFFFFF, 0x5FFF, 0x0, 0xFFFFFD70, 0x2AFF, 0x0, 0x77520000, 0x146, 0x0, 0x0, 0x35777520,
  0x0, 0x0, 0xFFFFFFD6, 0x18DF, 0x30000000, 0xFFFFFFFD, 0x5EFFFF, 0x50000000, 0xFFFFFFFF, 0x7FFFFFFF, 0x30000000, 0xFFFFFFFF,
  0xFFFFFFFF, 0x4F, 0x7EFFFFFC, 0xFFFD6323, 0x1EFF, 0x1CFFFFF4, 0xFA000000, 0x6FFFF, 0x1EFFFF90, 0x0, 0xBFFFFC, 0x8FFFFC00,
  0x0, 0xEFFFF50, 0xFFFFE000, 0x4, 0xFFFFF200, 0xFFFF0001, 0x3F, 0xFFFF0000, 0xFFF0002F, 0x3FF, 0xFFF00000, 0xFE0002FF,
  0x4FFF, 0xFF200000, 0xC0001FFF, 0x8FFFF, 0xF6000000, 0xEFFF, 0x1EFFFF9, 0xC0000000, 0xBFFFF, 0xCFFFFF40, 0xA0000001, 0x6FFFFF,
  0xFFFFC000, 0xD63237EF, 0x1EFFFFF, 0xFFF30000, 0xFFFFFFFF, 0x4FFFFFF, 0xF5000000, 0xFFFFFFFF, 0x7FFFFFF, 0x0, 0xFFFFFFD3, 0x5EFFFFF,
  0x0, 0xFFFD7000, 0x18DFFFF, 0x0, 0x52000000, 0x35777, 0x0, 0xFFFFF000, 0x3, 0xFFFFF30, 0xFFFF0000, 0x3F,
  0xFFFFF300, 0xFFF00000, 0x3FF, 0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF30000, 0xF00000FF, 0x3FFFF, 0xFF300000, 0xFFF, 0x3FFFFF,
  0xF3000000, 0xFFFF, 0x3FFFFF0, 0x30000000, 0xFFFFF, 0x3FFFFF00, 0x0, 0xFFFFF3, 0xFFFFF000, 0x3, 0xFFFFF30, 0xFFFF0000,
  0x3F, 0xFFFFF300, 0xFFF00000, 0x3FF, 0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF40000, 0xE00000FF, 0x4FFFF, 0xFF800000, 0xFFF,
  0x8FFFFD, 0xFE100000, 0xFFFF, 0x3EFFFFA0, 0xFA000000, 0xFFFFF, 0xFFFFF500, 0xFD63238E, 0xFFFFFF, 0xFFFD1000, 0xFFFFFFFF, 0xFFFFFFF,
  0xFF400000, 0xFFFFFFFF, 0xFFFFF7EF, 0x60000000, 0xFFFFFFFF, 0xFFFF34FF, 0xF, 0xFFFFFB30, 0xFFF304DF, 0xFF, 0x77520000, 0xFF300036,
  0xFFF, 0x0, 0xF3000000, 0xFFFF, 0x0, 0x30000000, 0xFFFFF, 0x99960000, 0x99999999, 0xFFFFFD, 0xFF900000, 0xFFFFFFFF,
  0xDFFFFFF, 0xF9000000, 0xFFFFFFFF, 0x9FFFFFFF, 0x90000000, 0xFFFFFFFF, 0xDFFFFFFF, 0x1, 0xFFFFFFF9, 0x9DFFFFFF, 0x1, 0x0,
  0x14677630, 0x0, 0x81000000, 0xEFFFFFFE, 0x2A, 0xFE500000, 0xFFFFFFFF, 0x5EF, 0xFFF60000, 0xFFFFFFFF, 0x7FFF, 0xFFFF3000,
  0xFFFFFFFF, 0x4FFFF, 0xFFFFC000, 0xE942349E, 0xDFFFF, 0xEFFFF400, 0x20000002, 0x5FFFFD, 0x6FFFF900, 0x0, 0xAFFFF6, 0xFFFFFC00,
  0xFFFFFFFF, 0xDFFFFF, 0xFFFFFE00, 0xFFFFFFFF, 0xEFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xFFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xFFFFFF, 0x3FFFFE00,
  0x0, 0x0, 0x6FFFFC00, 0x0, 0x10, 0xCFFFF900, 0x0, 0x17E5, 0xFFFFF400, 0x3000000A, 0x6EFFE, 0xFFFFC000,
  0xE73236DF, 0x2EFFFF, 0xFFFF3000, 0xFFFFFFFF, 0x6FFFF, 0xFFF50000, 0xFFFFFFFF, 0x8FFF, 0xFE400000, 0xFFFFFFFF, 0x8FF, 0x81000000,
  0xFFFFFFFE, 0x3B, 0x0, 0x14677630, 0x0, 0xFFFFF000, 0x3, 0xFFFFF30, 0xFFFF0000, 0x3F, 0xFFFFF300, 0xFFF00000,
  0x3FF, 0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF30000, 0xF00000FF, 0x3FFFF, 0xFF300000, 0xFFF, 0x3FFFFF, 0xF3000000, 0xFFFF,
  0x3FFFFF0, 0x30000000, 0xFFFFF, 0x3FFFFF00, 0x0, 0xFFFFF3, 0xFFFFF000, 0x3, 0xFFFFF30, 0xFFFF0000, 0x3F, 0xFFFFF300,
  0xFFF00000, 0x3FF, 0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF40000, 0xE00000FF, 0x4FFFF, 0xFF800000, 0xFFF, 0x8FFFFD, 0xFE100000,
  0xFFFF, 0x3EFFFFA0, 0xFA000000, 0xFFFFF, 0xFFFFF500, 0xFD63238E, 0xFFFFFF, 0xFFFD1000, 0xFFFFFFFF, 0xFFFFFFF, 0xFF400000, 0xFFFFFFFF,
  0xFFFFF6EF, 0x50000000, 0xFFFFFFFF, 0xFFFF34FF, 0xF, 0xFFFFFB30, 0xFFF304DF, 0xFF, 0x77520000, 0x36, 0x0, 0x41000000,
  0x36776, 0x0, 0xFFFFFA20, 0x7DFF, 0xFF500000, 0xFFFFFFFF, 0x2CF, 0xFFFFFF30, 0xDFFFFFFF, 0xFA000001, 0xFFFFFFFF, 0x9FFFFF,
  0xFFFFE000, 0xFFD6325D, 0x2FFF, 0x4FFFFF, 0x9DFFE100, 0xFFD00002, 0x5FF, 0x266, 0xEFFFF900, 0x27, 0x10000000, 0xEFFFFFFD,
  0x158C, 0xFB100000, 0xFFFFFFFF, 0x3AF, 0xFE940000, 0xFFFFFFFF, 0x7, 0xD9630000, 0x7FFFFFF, 0x15100000, 0xFB200000, 0x5000EFFF,
  0x7FFDA, 0xFFFF1000, 0xFFF8002F, 0x2EF, 0x2FFFFF3, 0xEFFFFF30, 0xFFD63237, 0xB0001FFF, 0xFFFFFFFF, 0xBFFFFFFF, 0xFFD10000, 0xFFFFFFFF,
  0x3FFFF, 0xFFFFC200, 0xEFFFFFFF, 0x5, 0xFFFFFC60, 0x29EFF, 0x0, 0x3677652, 0x0, 0x0, 0x2577651, 0x0,
  0xB3000000, 0xDFFFFFFF, 0x7, 0xFF800000, 0xFFFFFFFF, 0x1CF, 0xFFF80000, 0xFFFFFFFF, 0xCFF, 0xFFFF4000, 0xFFFFFFFF, 0x7FFF,
  0xFFFFC000, 0xFF83237E, 0xCFFF, 0xFFFEA100, 0xF7000004, 0x1FFFF, 0x99400000, 0xF1000000, 0x2FFFF, 0x0, 0xF0000000, 0x3FFFF,
  0xC8300000, 0xFFFFFFFE, 0x3FFFF, 0xFFFA1000, 0xFFFFFFFF, 0x3FFFF, 0xFFFFB000, 0xFFFFFFFF, 0x3FFFF, 0xFFFFF600, 0xFFFFFFFF, 0x3FFFF,
  0xDFFFFC00, 0xF0000014, 0x3FFFF, 0x4FFFFE00, 0xF3000000, 0x3FFFF, 0x5FFFFE00, 0xFC100000, 0x3FFFF, 0xEFFFFC00, 0xFFE74237, 0x99DFFFF,
  0xFFFFF800, 0xEFFFFFFF, 0xFFFFFFF, 0xFFFFE200, 0xCFFFFFF, 0xFFFFFFD, 0xFFFE4000, 0x3FFFFFF, 0xFFFFFF8, 0xFFA20000, 0x4DFFFF, 0xFFFFD70,
  0x51000000, 0x3676, 0x0, 0x0, 0x77630000, 0x25, 0xFFFF0000, 0xFFFD303F, 0x3BFFF, 0xFFF00000, 0xFFFE43FF, 0x6FFFFFF,
  0xFF000000, 0xFFFD6FFF, 0xFFFFFFFF, 0xF0000004, 0xFFFFFFFF, 0xFFFFFFFF, 0x1DF, 0xDFFFFFFF, 0xFFE83236, 0x5FFF, 0xAFFFFFF0, 0xE3000000,
  0xAFFFF, 0xEFFFFF00, 0x1, 0xDFFFF8, 0xFFFFF000, 0x8, 0xEFFFF40, 0xFFFF0000, 0x4F, 0xFFFFF300, 0xFFF00000, 0x3FF,
  0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF30000, 0xF00000FF, 0x3FFFF, 0xFF300000, 0xFFF, 0x3FFFFF, 0xF3000000, 0xFFFF, 0x3FFFFF0,
  0x30000000, 0xFFFFF, 0x3FFFFF00, 0x0, 0xFFFFF3, 0xFFFFF000, 0x3, 0xFFFFF30, 0xFFFF0000, 0x3F, 0xFFFFF300, 0xFFF00000,
  0x3FF, 0xFFFF3000, 0xFF00000F, 0x3FFF, 0xFFF30000, 0xF00000FF, 0x3FFFF, 0xFF300000, 0xFFF, 0x0, 0xFFFF4000, 0x7F,
  0x0, 0xFFFFC000, 0xB, 0x0, 0xEFFFF400, 0x2, 0x0, 0x4FFFFC00, 0x0, 0x0, 0x8FFFF50, 0x0,
  0x0, 0xCFFFC0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x14677630, 0x0,
  0x81000000, 0xEFFFFFFE, 0x2A, 0xFE500000, 0xFFFFFFFF, 0x5EF, 0xFFF60000, 0xFFFFFFFF, 0x7FFF, 0xFFFF3000, 0xFFFFFFFF, 0x4FFFF,
  0xFFFFC000, 0xE942349E, 0xDFFFF, 0xEFFFF400, 0x20000002, 0x5FFFFD, 0x6FFFF900, 0x0, 0xAFFFF6, 0xFFFFFC00, 0xFFFFFFFF, 0xDFFFFF,
  0xFFFFFE00, 0xFFFFFFFF, 0xEFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xFFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xFFFFFF, 0x3FFFFE00, 0x0, 0x0,
  0x6FFFFC00, 0x0, 0x10, 0xCFFFF900, 0x0, 0x17E5, 0xFFFFF400, 0x3000000A, 0x6EFFE, 0xFFFFC000, 0xE73236DF, 0x2EFFFF,
  0xFFFF3000, 0xFFFFFFFF, 0x6FFFF, 0xFFF50000, 0xFFFFFFFF, 0x8FFF, 0xFE400000, 0xFFFFFFFF, 0x8FF, 0x81000000, 0xFFFFFFFE, 0x3B,
  0x0, 0x14677630, 0x0, 0x0, 0x46776410, 0x1, 0x0, 0xFFFFB400, 0x5CFFFF, 0x0, 0xFFFB1000, 0xFFFFFFFF,
  0x2CF, 0xFD200000, 0xFFFFFFFF, 0x4EFFFFF, 0x10000000, 0xFFFFFFFC, 0xFFFFFFFF, 0x2EF, 0xFFFFF800, 0xE842249F, 0xBFFFFF, 0xFFE10000,
  0x3EFF, 0xFFFFC200, 0x6000003F, 0x4FFFFF, 0xE2000000, 0x8FFFF, 0xBFFFF900, 0x0, 0xCFFFF800, 0xFFC00000, 0x6FF, 0xFF400000,
  0xFFF, 0x4FFFFE, 0x0, 0x1FFFFF1, 0xFFFFF000, 0x3, 0xFFFF0000, 0xFF00002F, 0x3FFF, 0xF0000000, 0x3FFFF, 0x3FFFFF0,
  0x0, 0x3FFFFF00, 0xFFFF0000, 0x3F, 0xFFF00000, 0xF00003FF, 0x3FFFF, 0x0, 0x3FFFFF, 0x3FFFFF00, 0x0, 0xFFFFF000,
  0xFFF00003, 0x3FF, 0xFF000000, 0x3FFF, 0x3FFFFF, 0x0, 0x3FFFFF0, 0xFFFFF000, 0x3, 0xFFFF0000, 0xFE00002F, 0x4FFF,
  0xF1000000, 0x1FFFF, 0x6FFFFD0, 0x0, 0xFFFFF30, 0xFFFA0000, 0xAF, 0xFFF80000, 0x600000CF, 0x2FFFFF, 0xE1000000, 0x9FFFF,
  0xFFFFF100, 0x2D, 0x4FFFFFB1, 0xF9000000, 0x248EFFFF, 0xFFFFE742, 0xBF, 0xFFFFFD10, 0xFFFFFFFF, 0x3EFFF, 0xFE300000, 0xFFFFFFFF,
  0x5FFFFFF, 0x0, 0xFFFFFC20, 0xDFFFFFFF, 0x3, 0xB5000000, 0xFFFFFFFF, 0x6C, 0x0, 0x77641000, 0x156, 0x0,
  0xF7000000, 0xFFFFFFFF, 0x3, 0xFFFFFFD0, 0x3FFF, 0xFFFF5000, 0x3FFFFFF, 0xFC000000, 0xFFFFFFFF, 0x3F, 0xF1FFFFF3, 0x3FFFF,
  0xFFFFA000, 0x3FFFFF0A, 0xFF200000, 0xFFF03FFF, 0x3FF, 0xCFFFF9, 0x3FFFFF, 0xFFFFE100, 0xFFFFF006, 0xFF700003, 0xFF000EFF, 0x3FFF,
  0x8FFFFD, 0x3FFFFF0, 0xFFFFF500, 0xFFFF0002, 0xFFC0003F, 0xF0000AFF, 0x3FFFF, 0x122222, 0x3FFFFF00, 0x0, 0xFFF00000, 0x3FF,
  0x0, 0x3FFFFF, 0x0, 0xFFFFF000, 0x3, 0xFF000000, 0x3FFF, 0x0, 0x3FFFFF0, 0x0, 0xFFFF0000, 0x3F,
  0xF0000000, 0x3FFFF, 0x0, 0x3FFFFF00, 0x0, 0xFFF00000, 0x3FF, 0x0, 0x3FFFFF, 0x0, 0xFFFFF000, 0x3,
  0xFF000000, 0x3FFF, 0x0, 0x3FFFFF0, 0x0, 0xFFFF0000, 0x3F, 0xF0000000, 0x3FFFF, 0x0, 0x25777520, 0x0,
  0x71000000, 0xFFFFFFFD, 0x17D, 0xFE400000, 0xFFFFFFFF, 0x4DFF, 0xFFF60000, 0xFFFFFFFF, 0x6FFFF, 0xFFFF4000, 0xFFFFFFFF, 0x5FFFFF,
  0xFFFFD000, 0xB63236DF, 0x1EFFFFF, 0xFFFFF500, 0x9, 0x6FFFFF7, 0xCFFFFA00, 0x0, 0xBFFFFA0, 0x6FFFFD00, 0x0, 0xEFFFF50,
  0x3FFFFE00, 0x0, 0xFFFFF30, 0x3FFFFF00, 0x0, 0xFFFFF40, 0x0, 0x0, 0xEFFFF70, 0x0, 0x0, 0xBFFFFD1,
  0x0, 0x10000000, 0x7FFFFFB, 0x0, 0xE6100000, 0x1EFFFFF, 0x0, 0xFFEA5100, 0x6FFFFF, 0x0, 0xFFFFFEA4, 0x9FFFF,
  0xC3000000, 0xFFFFFFFF, 0x7FFF, 0xFF800000, 0xFFFFFFFF, 0x3BF, 0xFFF90000, 0xAFFFFFFF, 0x4, 0xFFFF6000, 0x15AEFFF, 0x0,
  0xFFFFE100, 0x15CF, 0x0, 0xFFFFF600, 0x7, 0x0, 0x9FFFFA00, 0x0, 0x0, 0x4FFFFD00, 0x0, 0x0,
  0xAFFFFE00, 0x99999999, 0x7999999, 0xFFFFFF00, 0xFFFFFFFF, 0xBFFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xBFFFFFF, 0xFFFFFF00, 0xFFFFFFFF, 0xBFFFFFF,
  0xFFFFFF00, 0xFFFFFFFF, 0xBFFFFFF, 0xFFFFFF40, 0xFFFFFFFF, 0xFFFFFF, 0xFFFFF400, 0xFFFFFFFF, 0xFFFFFFF, 0xFFFF4000, 0xFFFFFFFF, 0xFFFFFFFF,
  0xFFF40000, 0xFFFFFFFF, 0xFFFFFFFF, 0x9930000F, 0x99999999, 0xFFFF9999, 0xFF, 0x0, 0xFFF71000, 0xFFF, 0x0, 0xFFFE6000,
  0xFFFF, 0x0, 0xFFFFD500, 0x29FFF, 0x0, 0xFFFFFC40, 0x29FF, 0x0, 0xFFFFFFB3, 0x29F, 0x0, 0xFFFFFFF0,
  0x29, 0x0, 0xFFFFFF00, 0x2, 0x0, 0xFFFFF000, 0x38CEFFF, 0x0, 0xFFFF0000, 0xFFFFFFFF, 0x1A, 0xFFF00000,
  0xFFFFFFFF, 0x2DFF, 0xFF000000, 0xFFFFFFFF, 0xDFFFF, 0x0, 0x73100000, 0x6FFFFFE, 0x0, 0x0, 0xBFFFFE20, 0x0,
  0x0, 0xFFFF6000, 0xEEEE000E, 0x2E, 0xFFF30000, 0xFFE000FF, 0x4FF, 0xFF300000, 0xFD000FFF, 0x7FFF, 0xF5000000, 0xA000DFFF,
  0x1EFFFF, 0xC0000000, 0xBFFFF, 0x1CFFFFF5, 0x90000000, 0x6FFFFF, 0xFFFFFD00, 0xD732248E, 0x1EFFFFF, 0xFFFF3000, 0xFFFFFFFF, 0x5FFFFFF,
  0xFF500000, 0xFFFFFFFF, 0x7FFFFFF, 0x30000000, 0xFFFFFFFD, 0x5EFFFFF, 0x0, 0xFFFFC600, 0x17DFFFF, 0x0, 0x64100000, 0x25777,
  0x0, 0x0, 0xFFFFF500, 0x3FFFF, 0x0, 0xFFFD1000, 0x3FFFFFF, 0x0, 0xFF800000, 0xFFFFFFFF, 0x3, 0xF2000000,
  0xFFF1EFFF, 0x3FF, 0x0, 0xF07FFFFB, 0x3FFFF, 0x0, 0xDFFFF40, 0x3FFFFF0, 0x0, 0xFFFFD000, 0xFFFFF005, 0x3,
  0xFFF70000, 0xFFF000CF, 0x3FF, 0xFE100000, 0xF0004FFF, 0x3FFFF, 0xA0000000, 0xAFFFF, 0x3FFFFF0, 0x0, 0x2FFFFF3, 0xFFFFF000,
  0x3, 0x9FFFFC00, 0xFFF00000, 0x3FF, 0xFFFF6000, 0xF000001E, 0x3FFFF, 0xFFE10000, 0x7FF, 0x3FFFFF0, 0xF9000000, 0x1DFFF,
  0xFFFFF000, 0x30000003, 0x6FFFFF, 0xFFF00000, 0x3FF, 0xCFFFFB0, 0xF0000000, 0x3FFFF, 0xFFFFF000, 0x5, 0x3FFFFF0, 0xFFF00000,
  0x99999AFF, 0xFFFFF999, 0xF009999A, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFF, 0xFFFFFFF0, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFF00F, 0xFFFFFFFF, 0xFFFFFFFF,
  0xFFF00FFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFF, 0x0, 0xFFF00000, 0x3FF, 0x0, 0xF0000000, 0x3FFFF, 0x0, 0x0,
  0x3FFFFF0, 0x0, 0x0, 0xFFFFF000, 0x3, 0x0, 0xFFF00000, 0x3FF, 0x0, 0xF0000000, 0x3FFFF, 0x0,
  0xFFFFF000, 0xFFFFFFFF, 0xDFFFFFF, 0xFFFF0000, 0xFFFFFFFF, 0xDFFFFFFF, 0xFFF00000, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF00000D, 0xFFFFFFFF, 0xFFFFFFFF,
  0xF00000DF, 0x999AFFFF, 0x99999999, 0x899, 0x3FFFFF, 0x0, 0x0, 0x3FFFFF0, 0x0, 0x0, 0x3FFFFF00, 0x0,
  0x0, 0xFFFFF000, 0x3, 0x0, 0xFFFF0000, 0x9851003F, 0x368, 0xFFF00000, 0xFFF803FF, 0x6DFFFF, 0xFF000000, 0xFFFA3FFF,
  0xBFFFFFFF, 0xF0000001, 0xFFFFFFFF, 0xFFFFFFFF, 0x1CF, 0xFFFFFFFF, 0xFFFFFFFF, 0x9FFF, 0xFFFFFFF0, 0xFC51027E, 0x2FFFFF, 0xFFFFFF00,
  0x3E, 0x8FFFFF9, 0x99999000, 0x59, 0xBFFFFC00, 0x0, 0x0, 0xFFFF6000, 0xE, 0x0, 0xFFF30000, 0x444000FF,
  0x144, 0xFF300000, 0xFF000FFF, 0x3FFF, 0xF4000000, 0xE000EFFF, 0x6FFFF, 0x80000000, 0xCFFFF, 0xDFFFFB, 0x10000000, 0x9FFFFE,
  0xAFFFFF60, 0x10000000, 0x4FFFFFC, 0xFFFFE100, 0x842237DF, 0xCFFFFFE, 0xFFF50000, 0xFFFFFFFF, 0x3FFFFFFF, 0xF7000000, 0xFFFFFFFF, 0x5FFFFFFF,
  0x0, 0xFFFFFFE5, 0x4DFFFFFF, 0x0, 0xFFFD7100, 0x17CFFFFF, 0x0, 0x52000000, 0x256776, 0x0, 0x0, 0x46776520,
  0x1, 0x10000000, 0xFFFFFFC7, 0x5BFF, 0x40000000, 0xFFFFFFFD, 0x2CFFFFF, 0x50000000, 0xFFFFFFFF, 0xEFFFFFFF, 0x30000002, 0xFFFFFFFF,
  0xFFFFFFFF, 0xCF, 0x7DFFFFFC, 0xFFE84224, 0x6FFF, 0x1BFFFFF4, 0xE2000000, 0xCFFFF, 0x1DFFFF90, 0x0, 0xFFFFF6, 0x7FFFFC00,
  0x0, 0x2FFFFF10, 0xFFFFE000, 0x4, 0x44444000, 0xFFFF0001, 0x3F, 0x0, 0xFFF00000, 0xEB6003FF, 0x5ADFF, 0xFF000000,
  0xFFC23FFF, 0x4DFFFFFF, 0xF0000000, 0xFFE8FFFF, 0xFFFFFFFF, 0x7F, 0xFFFFFFFF, 0xFFFFFFFF, 0x4FFF, 0xFFFFFFF0, 0xFFDBABEF, 0x1EFFFF,
  0xFFFFFF00, 0x4000006E, 0x7FFFFFD, 0xFFFFF000, 0x3F, 0xCFFFFE20, 0xFFFF0000, 0x9F, 0xFFFF7000, 0xFFF0001F, 0x5FF, 0xFFF20000,
  0xFF0002FF, 0x3FFF, 0xFF000000, 0xE0003FFF, 0x3FFFF, 0xF1000000, 0x2FFFF, 0x6FFFFD, 0x40000000, 0xFFFFF, 0xCFFFFA0, 0x0,
  0xCFFFFA, 0xFFFFF500, 0x9, 0x7FFFFF7, 0xFFFD0000, 0x63236DFF, 0x1EFFFFFB, 0xFF400000, 0xFFFFFFFF, 0x5FFFFFFF, 0x70000000, 0xFFFFFFFF,
  0x8FFFFFFF, 0x0, 0xFFFFFE50, 0x6EFFFFFF, 0x0, 0xFFE81000, 0x18EFFFFF, 0x0, 0x30000000, 0x357775, 0x0, 0xFFFFFF80,
  0xFFFFFFFF, 0x3FFFFFF, 0xFFFFFFF8, 0xFFFFFFFF, 0x803FFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xF803FFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x99503FFF, 0x99999999,
  0xFFF99999, 0x3FF, 0x0, 0xFFFF2000, 0x3F, 0x0, 0xEFFFFA00, 0x1, 0x0, 0x7FFFFF4, 0x0, 0xC0000000,
  0xDFFFF, 0x0, 0xFF600000, 0x5FFF, 0x0, 0xFFFD1000, 0xCF, 0x0, 0xFFFFF700, 0x4, 0x0, 0xBFFFFE1,
  0x0, 0x90000000, 0x3FFFFF, 0x0, 0xFF300000, 0x9FFF, 0x0, 0xFFFB0000, 0x2FF, 0x0, 0xFFFFF400, 0x8,
  0x0, 0x1EFFFFD0, 0x0, 0x60000000, 0x7FFFFF, 0x0, 0xFE100000, 0xDFFF, 0x0, 0xFFF80000, 0x5FF, 0x0,
  0xFFFFF200, 0xC, 0x0, 0x4FFFFFA0, 0x0, 0x20000000, 0xBFFFFF, 0x0, 0xF8000000, 0x3FFFF, 0x0, 0xFFC00000,
  0xAFF, 0x0, 0xFFFE0000, 0x5F, 0x0, 0xFFFFF000, 0x3, 0x0, 0x3FFFFF00, 0x0, 0x0, 0x0,
  0x35676540, 0x0, 0x50000000, 0xFFFFFFEB, 0x4AEF, 0xC3000000, 0xFFFFFFFF, 0x2BFFFFF, 0xE4000000, 0xFFFFFFFF, 0xDFFFFFFF, 0xE2000002,
  0xFFFFFFFF, 0xFFFFFFFF, 0x900000CF, 0x49EFFFFF, 0xFFFA5322, 0x6FFF, 0x2DFFFFE, 0xE4000000, 0xCFFFF, 0x4FFFFF2, 0x0, 0xEFFFF7,
  0x1FFFFF20, 0x0, 0xFFFFF30, 0xFFFFF200, 0x0, 0xEFFFF300, 0xFFFE0000, 0x4F, 0xFFFF6000, 0xFF90000C, 0x1CFF, 0xFFFE2000,
  0xE200007F, 0x137DFFFF, 0xFFFE8310, 0x1DF, 0xFFFFFFE4, 0xFFFFFFFF, 0x3EF, 0xFFFF9100, 0xFFFFFFFF, 0x19F, 0xFFF40000, 0xFFFFFFFF,
  0x4FF, 0xFFFC4000, 0xFFFFFFFF, 0x1AFFFF, 0xFFFF5000, 0xDB9ABEFF, 0xCFFFFFF, 0xFFFF2000, 0x4CF, 0xFFFFFB30, 0xFFF90007, 0x1DF,
  0xFFFB0000, 0xFFD000CF, 0x5FF, 0xFF300000, 0xFF001FFF, 0x3FFF, 0xF0000000, 0xF002FFFF, 0x4FFFF, 0x10000000, 0x2FFFFF, 0x9FFFFE,
  0x0, 0x1FFFFF6, 0x6FFFFFA0, 0x0, 0xDFFFFE4, 0xFFFFF400, 0x632236CF, 0x7FFFFFFA, 0xFFFB0000, 0xFFFFFFFF, 0xDFFFFFFF, 0xFC100000,
  0xFFFFFFFF, 0xDFFFFFFF, 0x2, 0xFFFFFFF9, 0xAFFFFFFF, 0x1, 0xFFFD8200, 0x39DFFFFF, 0x0, 0x42000000, 0x256776, 0x0,
  0x0, 0x36777520, 0x0, 0x10000000, 0xFFFFFFD7, 0x29EF, 0x40000000, 0xFFFFFFFD, 0x7FFFFF, 0x50000000, 0xFFFFFFFF, 0x9FFFFFFF,
  0x30000000, 0xFFFFFFFF, 0xFFFFFFFF, 0x7F, 0x6CFFFFFD, 0xFFFB6323, 0x1EFF, 0x9FFFFF5, 0xF7000000, 0x8FFFF, 0xCFFFFA0, 0x0,
  0xCFFFFA, 0x6FFFFD00, 0x0, 0x1FFFFF30, 0xFFFFE000, 0x3, 0xFFFFF100, 0xFFFF0002, 0x3F, 0xFFFF0000, 0xFFE0003F, 0x4FF,
  0xFFF20000, 0xFD0003FF, 0x9FFF, 0xFF700000, 0xA0003FFF, 0x3FFFFF, 0xFE200000, 0x3FFFF, 0x6EFFFFF5, 0xFD400000, 0x3FFFFF, 0xFFFFFD00,
  0xFFDAABEF, 0x3FFFFFF, 0xFFFE3000, 0xFFFFFFFF, 0x3FFFFFFF, 0xFE400000, 0xFFFFFFFF, 0xFFFFF8FF, 0x20000003, 0xFFFFFFFC, 0xFFFF04EF, 0x3F,
  0xEFFDA400, 0xFFF0017C, 0x3FF, 0x0, 0xFF000000, 0x40002FFF, 0x14444, 0xF1000000, 0x1FFFF, 0x4FFFFE, 0x50000000, 0xEFFFF,
  0x9FFFFD0, 0x0, 0xBFFFFC, 0xFFFFF900, 0x4, 0x6FFFFF9, 0xFFFF3000, 0x632249FF, 0x1EFFFFFC, 0xFFA00000, 0xFFFFFFFF, 0x5FFFFFFF,
  0xC1000000, 0xFFFFFFFF, 0x7FFFFFFF, 0x0, 0xFFFFFFA1, 0x6EFFFFFF, 0x0, 0xFFFB4000, 0x18DFFFFF, 0x0, 0x41000000, 0x257776,
  0x0,
};

float largeurTexte(const char *t) {
  float w = 0;
  for (; *t; t++) for (const Lettre &l : LETTRES) if (l.code == (uint8_t)*t) w += l.avance;
  return w;
}

// Texte centre, dont le haut est a la ligne y. Accents en code Latin-1 (\xE9 = e aigu)
void ecritCentre(const char *t, int y, uint16_t c) {
  float x = 120 - largeurTexte(t) / 2;
  for (; *t; t++)
    for (const Lettre &l : LETTRES) {
      if (l.code != (uint8_t)*t) continue;
      for (int i = 0; i < l.l * l.h; i++)
        tampon[i] = melange(NOIR, c, (PIXELS_LETTRES[l.debut + i / 8] >> (4 * (i % 8)) & 15) / 15.0f);
      envoieZone((int)x + l.x, y + l.y, l.l, l.h);
      x += l.avance;
    }
}

void afficheDecompte(int n) {
  if (n != nombreAffiche) {
    const float larg = 50, haut = 52, ep = 11;
    const int marge = 12, y = 68;
    uint16_t c = n > 10 ? CLAIR : CORAIL;
    int recul = n == 1 || n / 10 == 1 ? (int)larg / 2 : 0;   // le chiffre 1 est cale a droite : on recentre
    if (nombreAffiche == 20 || nombreAffiche == 10 || nombreAffiche == 2)
      tft.fillRect(43, y - marge, 154, 2 * (int)haut + 2 * marge, NOIR);
    if (n >= 10) {
      dessineSegments(n / 10, 120 - 15 - (int)larg - recul, y, larg, haut, ep, marge, c);
      dessineSegments(n % 10, 120 + 15 - recul, y, larg, haut, ep, marge, c);
    } else dessineSegments(n, 120 - (int)larg / 2 - recul, y, larg, haut, ep, marge, c);
    // le tour se remplit : plein a minuit
    int s = 60 - 2 * n;
    for (int i = nombreAffiche < 0 ? 0 : 60 - 2 * nombreAffiche; i < 60; i++) pointSeconde(i, i <= s + 1 ? MENTHE : DISCRET);
    nombreAffiche = n;
  }
  delay(5);
}

// Feux d'artifice : ecran en 256 couleurs, 3 bits de teinte et 5 bits d'eclat.
// L'eclat baisse a chaque image, ce qui laisse des trainees.
const int NB_ETINCELLES = 420, NB_FUSEES = 4;
Etincelle etincelles[NB_ETINCELLES];
Fusee     fusees[NB_FUSEES];
uint16_t  palette[256];
int       prochaineEtincelle = 0;
uint32_t  prochaineFusee = 0, imageFeux = 0;

float hasard(float a, float b) { return a + (b - a) * random(10000) / 10000.0f; }

void ouvreFeux(uint32_t t) {
  static const uint16_t TEINTES[8] = { 0xFECA, 0x3FB8, 0x3E5F, 0xFB8C, 0xA59F, 0xFFFF, 0xF9B4, 0x9FE6 };
  for (int i = 0; i < 256; i++) {
    float e = (i & 31) / 31.0f;
    // tres vif : presque blanc ; ensuite la teinte s'eteint
    palette[i] = e > 0.85f ? melange(TEINTES[i >> 5], BLANC, (e - 0.85f) * 5) : melange(NOIR, TEINTES[i >> 5], e / 0.85f);
  }
  memset(tampon, 0, sizeof(tampon));
  for (Etincelle &e : etincelles) e.vie = 0;
  for (Fusee &f : fusees) f.active = false;
  prochaineFusee = t;
  imageFeux = t;
}

void allume(float fx, float fy, uint8_t teinte, int eclat) {
  uint8_t *ecran = (uint8_t *)tampon;
  int x = (int)fx, y = (int)fy;
  for (int j = 0; j < 2; j++)
    for (int i = 0; i < 2; i++) {
      if (x + i < 0 || x + i > 239 || y + j < 0 || y + j > 239) continue;
      uint8_t &p = ecran[(y + j) * 240 + x + i];
      if ((p & 31) <= eclat) p = teinte << 5 | eclat;
    }
}

void explose(const Fusee &f) {
  int nombre = random(60, 100);
  float force = hasard(55, 95);
  bool anneau = random(3) == 0, bicolore = random(2);
  uint8_t teinte2 = random(8);
  for (int i = 0; i < nombre; i++) {
    float a = i * 2 * (float)M_PI / nombre, v = force * (anneau ? hasard(0.93f, 1) : sqrtf(hasard(0.02f, 1)));
    Etincelle &e = etincelles[prochaineEtincelle];
    prochaineEtincelle = (prochaineEtincelle + 1) % NB_ETINCELLES;
    e = { f.x, f.y, v * cosf(a), v * sinf(a), hasard(0.9f, 1.7f), bicolore && i % 2 ? teinte2 : f.teinte };
  }
}

void afficheFeux(uint32_t t, bool lance) {
  if (t - imageFeux < 25) { delay(1); return; }
  float dt = fminf((t - imageFeux) / 1000.0f, 0.1f);
  imageFeux = t;

  uint8_t *ecran = (uint8_t *)tampon;
  for (int i = 0; i < 240 * 240; i++) {              // les trainees palissent
    int e = ecran[i] & 31;
    if (e) ecran[i] -= e > 2 ? 2 : e;
  }
  if (lance && (int32_t)(t - prochaineFusee) >= 0) {
    prochaineFusee = t + random(250, 750);
    for (Fusee &f : fusees)
      if (!f.active) {
        f = { hasard(55, 185), 236, -hasard(150, 200), hasard(45, 120), (uint8_t)random(8), true };
        break;
      }
  }
  for (Fusee &f : fusees) {
    if (!f.active) continue;
    f.y += f.vy * dt;
    allume(f.x, f.y, f.teinte, 26);
    if (f.y <= f.but) { f.active = false; explose(f); }
  }
  for (Etincelle &e : etincelles) {
    if (e.vie <= 0) continue;
    e.vie -= dt;
    e.vx *= 1 - 1.1f * dt;
    e.vy = e.vy * (1 - 1.1f * dt) + 38 * dt;         // frottement de l'air, puis chute
    e.x += e.vx * dt;
    e.y += e.vy * dt;
    int eclat = e.vie > 0.6f ? 31 : (int)(31 * e.vie / 0.6f);
    if (eclat > 3 && (e.vie > 0.5f || random(3))) allume(e.x, e.y, e.teinte, eclat);   // scintille en fin de vie
  }

  static uint16_t bande[240 * 8];
  tft.startWrite();
  tft.setAddrWindow(0, 0, 240, 240);
  for (int y = 0; y < 240; y += 8) {
    for (int i = 0; i < 240 * 8; i++) bande[i] = palette[ecran[y * 240 + i]];
    tft.writePixels(bande, 240 * 8);
  }
  tft.endWrite();
}

void ouvreMessage() {
  char a[8];
  snprintf(a, sizeof(a), "%d", annee);
  tft.fillScreen(NOIR);
  ecritCentre("Joyeuse", 50, CLAIR);
  ecritCentre("ann\xE9" "e", 92, CLAIR);
  ecritCentre(a, 136, MENTHE);
}

void animeMessage(uint32_t t) {                      // guirlande tout autour
  static const uint16_t G[5] = { MENTHE, 0xFECA, CORAIL, 0x3E5F, DISCRET };
  static uint32_t prochaine = 0;
  if ((int32_t)(t - prochaine) < 0) { delay(5); return; }
  prochaine = t + 60;
  pointSeconde(random(60), G[random(5)]);
}

// Microsecondes avant minuit ; negatif apres.
int64_t avantMinuit() {
  if (essai) return 10000000LL - (esp_timer_get_time() - essaiDebut);
  return minuitRecu - (esp_timer_get_time() - compteurRecu);
}

void afficheNouvelAn(uint32_t t) {
  int64_t reste = avantMinuit();
  if (essai && reste < -(FEUX + 10) * 1000000LL) {   // fin de l'apercu
    essai = false;
    modeAffiche = -1;
    return;
  }
  int p = reste > DECOMPTE * 1000000LL ? P_HEURE
        : reste > 0 ? P_DECOMPTE
        : reste > -FEUX * 1000000LL ? P_FEUX
        : reste > -86400 * 1000000LL ? P_MESSAGE : P_HEURE;
  if (p != phase) {
    phase = p;
    if (p == P_HEURE) ouvreHeure();
    if (p == P_DECOMPTE) { tft.fillScreen(NOIR); nombreAffiche = -1; }
    if (p == P_FEUX) ouvreFeux(t);
    if (p == P_MESSAGE) ouvreMessage();
  }
  if (p == P_HEURE) afficheHeure();
  if (p == P_DECOMPTE) afficheDecompte((int)((reste + 999999) / 1000000));
  if (p == P_FEUX) afficheFeux(t, reste > -(FEUX - 2) * 1000000LL);
  if (p == P_MESSAGE) animeMessage(t);
}

// -------------------------------------------------------------- Bluetooth
// Un ordre = 1 octet de code, puis ses valeurs. Voir docs/PROTOCOLE.md
#define UUID_SERVICE "7a1c0001-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_ORDRE   "7a1c0002-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_DONNEES "7a1c0003-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_REPONSE "7a1c0004-5b0e-4c1d-9d53-1f6e75a2c001"
#define UUID_ETAT    "7a1c0005-5b0e-4c1d-9d53-1f6e75a2c001"

enum { O_HASARD = 0x01, O_YEUX = 0x02, O_HEURE = 0x03, O_REGLE_HEURE = 0x04, O_NOUVEL_AN = 0x05, O_ESSAI = 0x06,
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
    if (n == 0 || recueOccupee || n > recueTaille - recuePos) return;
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
  uint8_t e[7 + NB_EXPRESSIONS] = { 2, choix.mode, choix.nbPhotos, MAX_PHOTOS,
                                    (uint8_t)(MAX_OCTETS & 255), (uint8_t)(MAX_OCTETS >> 8), choix.nbYeux };
  memcpy(e + 7, choix.yeux, choix.nbYeux);
  carEtat->setValue(e, 7 + choix.nbYeux);
}

void retient() {                           // a relire au prochain demarrage
  memoire.putBytes("choix", &choix, sizeof(choix));
  publieEtat();
  essai = false;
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
    case O_REGLE_HEURE: {
      // secondes depuis minuit (4), secondes avant le Nouvel An (4, signe), annee (2), millisecondes (2)
      if (x.taille < 5 || lit32(x.o + 1) >= 86400) return REP_REFUS;
      int ms = x.taille >= 13 ? x.o[11] | x.o[12] << 8 : 0;
      if (ms > 999) return REP_REFUS;
      heureRecue = lit32(x.o + 1) * 1000000LL + ms * 1000;
      if (x.taille >= 13) {
        minuitRecu = (int32_t)lit32(x.o + 5) * 1000000LL - ms * 1000;
        annee = x.o[9] | x.o[10] << 8;
      }
      compteurRecu = esp_timer_get_time();
      heureConnue = true;
      return REP_OK;
    }
    case O_NOUVEL_AN:
      if (!heureConnue || annee == 0) return REP_REFUS;
      choix.mode = M_NOUVEL_AN;
      retient();
      return REP_OK;
    case O_ESSAI:                          // 10 s de decompte, les feux, 10 s de message
      if (annee == 0) return REP_REFUS;
      essai = true;
      essaiDebut = esp_timer_get_time();
      modeAffiche = -1;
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
  if (memoire.getBytes("choix", &lu, sizeof(lu)) == sizeof(lu) && lu.mode <= M_NOUVEL_AN &&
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
  if ((voulu == M_HEURE && !heureConnue) || (voulu == M_NOUVEL_AN && annee == 0) || (voulu == M_PHOTOS && choix.nbPhotos == 0) ||
      (voulu == M_YEUX && choix.nbYeux == 0)) voulu = M_HASARD;

  if (essai) voulu = M_NOUVEL_AN;

  if (voulu != modeAffiche) {
    modeAffiche = voulu;
    if (voulu == M_PHOTOS) { tft.fillScreen(NOIR); photoAffichee = -1; }
    else if (voulu == M_HEURE) ouvreHeure();
    else if (voulu == M_NOUVEL_AN) phase = P_RIEN;
    else ouvreYeux(t);
  }
  if (voulu == M_PHOTOS) affichePhotos(t);
  else if (voulu == M_HEURE) afficheHeure();
  else if (voulu == M_NOUVEL_AN) afficheNouvelAn(t);
  else afficheYeux(t);
}
