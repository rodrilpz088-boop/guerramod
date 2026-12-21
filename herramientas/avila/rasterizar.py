"""Convierte OpenStreetMap + relieve de Ávila en teselas de datos para el mod (1 bloque = 1 m).

Uso: python rasterizar.py <carpeta_descargas> <carpeta_datos_mod> <vista_previa.png>

Cada columna del mundo guarda 6 bytes (en planos separados, comprimidos por teselas de 256x256):
  altura del terreno · tipo de suelo · altura del edificio · material/estilo/borde · tejado · objeto
"""
import gzip
import hashlib
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

sys.path.insert(0, os.path.dirname(__file__))
from zona import TESELA, a_bloque, a_lonlat, rejilla  # noqa: E402

ENTRADA, SALIDA, VISTA = sys.argv[1], sys.argv[2], sys.argv[3]
X0, Z0, AN, AL = rejilla()
print("Rejilla: origen (%d, %d), %d x %d bloques" % (X0, Z0, AN, AL), flush=True)

# ---- códigos (deben coincidir con MapaAvila.java / PintorCiudad.java) ----
(CAMPO, CALLE, ACERA, EMPEDRADO, PLAZA, PARQUE, AGUA, BOSQUE, CULTIVO, VIA, APARC, TIERRA, DEPORTE, MURALLA,
 EDIFICIO, INDUSTRIAL, PATIO, LINEA, CEMENTERIO, BICI, ESCALONES, MATORRAL, ROCA, PISTA) = range(24)
FAROLA, ARBOL, BANCO, PUERTA, ESCALERA, ARCO, CARRIL, CATENARIA = 1, 2, 3, 4, 5, 6, 7, 8
VIA_TREN = 25  # solo en los planos de túnel y puente: vía con carriles
LINEA_CONT, BORDILLO, CEBRA = 26, 27, 24
SEMAFORO, PARADA, GUARDARRAIL, MURO, VALLA, SETO = 9, 10, 11, 12, 13, 14
MONO_CREMA, MONO_SALMON, MONO_GRIS, LADRILLO_ROJO, MAMPOSTERIA, SILLAR, CHAPA = 9, 10, 11, 12, 13, 14, 15
T_CASA, T_PISOS, T_NAVE, T_COMERCIO, T_MONUMENTO = 1, 2, 3, 4, 5
GRANITO, LADRILLO, GOTELE, HORMIGON, TERRACOTA, CRISTAL, INDUS, CALENA, MADERA = range(9)
PLANO, TEJA = 0, 1

suelo = np.full((AL, AN), CAMPO, np.uint8)
ids = np.zeros((AL, AN), np.int32)
obj = np.zeros((AL, AN), np.uint8)
vial = np.zeros((AL, AN), bool)
tunel_m = np.zeros((AL, AN), np.float32)   # cota del suelo del túnel (m), 0 = no hay
tunel_t = np.zeros((AL, AN), np.uint8)
puente_m = np.zeros((AL, AN), np.float32)  # cota del tablero del puente (m), 0 = no hay
puente_t = np.zeros((AL, AN), np.uint8)
carril = np.zeros((AL, AN), bool)
dsuelo = np.zeros((AL, AN), np.uint8)  # orientación de líneas, cebras y bordillos (0 = norte-sur, 1 = este-oeste...)
muralla_alto = np.zeros((AL, AN), np.uint8)


def num(v):
    if v is None:
        return None
    try:
        return float(str(v).split(";")[0].replace(",", ".").replace("m", "").strip())
    except ValueError:
        return None


def azar(*cosas):
    h = hashlib.md5(("|".join(map(str, cosas))).encode()).digest()
    return int.from_bytes(h[:4], "little") / 2 ** 32


def px(lon, lat):
    x, z = a_bloque(lon, lat)
    return x - X0, z - Z0


def puntos(geom):
    return [px(p["lon"], p["lat"]) for p in geom if p]


# ---------------------------------------------------------------- geometría
def recorte(pts, margen):
    xs = [p[0] for p in pts]
    zs = [p[1] for p in pts]
    bx0 = max(0, int(math.floor(min(xs) - margen)))
    bz0 = max(0, int(math.floor(min(zs) - margen)))
    bx1 = min(AN, int(math.ceil(max(xs) + margen)) + 1)
    bz1 = min(AL, int(math.ceil(max(zs) + margen)) + 1)
    if bx1 <= bx0 or bz1 <= bz0:
        return None
    return bx0, bz0, bx1, bz1


def mascara_poligono(exteriores, interiores=()):
    todos = [p for r in exteriores for p in r]
    if len(todos) < 3:
        return None
    c = recorte(todos, 1)
    if c is None:
        return None
    bx0, bz0, bx1, bz1 = c
    im = Image.new("1", (bx1 - bx0, bz1 - bz0), 0)
    d = ImageDraw.Draw(im)
    for r in exteriores:
        if len(r) >= 3:
            d.polygon([(x - bx0, z - bz0) for x, z in r], fill=1, outline=1)
    for r in interiores:
        if len(r) >= 3:
            d.polygon([(x - bx0, z - bz0) for x, z in r], fill=0, outline=0)
    return (slice(bz0, bz1), slice(bx0, bx1)), np.asarray(im, dtype=bool)


def mascara_linea(pts, ancho):
    if len(pts) < 2:
        return None
    c = recorte(pts, ancho / 2 + 2)
    if c is None:
        return None
    bx0, bz0, bx1, bz1 = c
    im = Image.new("1", (bx1 - bx0, bz1 - bz0), 0)
    d = ImageDraw.Draw(im)
    loc = [(x - bx0, z - bz0) for x, z in pts]
    w = max(1, int(round(ancho)))
    d.line(loc, fill=1, width=w, joint="curve")
    if w > 2:
        r = ancho / 2
        for x, z in (loc[0], loc[-1]):
            d.ellipse((x - r, z - r, x + r, z + r), fill=1)
    return (slice(bz0, bz1), slice(bx0, bx1)), np.asarray(im, dtype=bool)


def pintar(arr, m, valor, solo=None):
    if m is None:
        return
    sl, k = m
    if solo is not None:
        k = k & solo[sl]
    arr[sl][k] = valor


def anillos(miembros, roles):
    segs = []
    for m in miembros:
        if m.get("type") == "way" and m.get("role", "") in roles and m.get("geometry"):
            s = [(p["lon"], p["lat"]) for p in m["geometry"] if p]
            if len(s) >= 2:
                segs.append(s)
    res = []
    while segs:
        cur = segs.pop(0)
        cambio = True
        while cur[0] != cur[-1] and cambio:
            cambio = False
            for i, s in enumerate(segs):
                if s[0] == cur[-1]:
                    cur = cur + s[1:]
                elif s[-1] == cur[-1]:
                    cur = cur + s[::-1][1:]
                elif s[-1] == cur[0]:
                    cur = s + cur[1:]
                elif s[0] == cur[0]:
                    cur = s[::-1] + cur[1:]
                else:
                    continue
                segs.pop(i)
                cambio = True
                break
        if len(cur) >= 3:
            res.append([px(lon, lat) for lon, lat in cur])
    return res


def mascara_area(el):
    if el["type"] == "way":
        g = el.get("geometry")
        if not g or len(g) < 3:
            return None
        return mascara_poligono([puntos(g)])
    if el["type"] == "relation":
        ext = anillos(el.get("members", []), ("outer", ""))
        inn = anillos(el.get("members", []), ("inner",))
        if not ext:
            return None
        return mascara_poligono(ext, inn)
    return None


def es_area(el):
    if el["type"] == "relation":
        return True
    g = el.get("geometry") or []
    return len(g) >= 4 and g[0] == g[-1]


# ---------------------------------------------------------------- datos
with open(os.path.join(ENTRADA, "osm.json"), encoding="utf-8") as f:
    ELEMENTOS = json.load(f)["elements"]
print("Elementos OSM:", len(ELEMENTOS), flush=True)


def tags(el):
    return el.get("tags", {})


def bajo_tierra(t):
    capa = num(t.get("layer"))
    return (capa is not None and capa < 0) or t.get("tunnel") not in (None, "no") or t.get("location") == "underground"


def es_puente(t):
    return t.get("bridge") not in (None, "no") or t.get("man_made") == "bridge"


def linea4(pts):
    """Celdas de una línea con conectividad 4 (para que los carriles enlacen)."""
    celdas = []
    for (xa, za), (xb, zb) in zip(pts, pts[1:]):
        x, z = int(math.floor(xa)), int(math.floor(za))
        x1, z1 = int(math.floor(xb)), int(math.floor(zb))
        dx, dz = abs(x1 - x), abs(z1 - z)
        sx, sz = (1 if x1 > x else -1), (1 if z1 > z else -1)
        err = dx - dz
        celdas.append((x, z))
        while (x, z) != (x1, z1):
            e2 = 2 * err
            if e2 > -dz:
                err -= dz
                x += sx
                celdas.append((x, z))
                if (x, z) == (x1, z1):
                    break
            if e2 < dx:
                err += dx
                z += sz
                celdas.append((x, z))
    return celdas


def recorrer(pts, paso=1.0):
    """Puntos cada «paso» metros a lo largo de la línea: (x, z, fracción recorrida, dirección x, dirección z)."""
    tramos = [(a, b, math.hypot(b[0] - a[0], b[1] - a[1])) for a, b in zip(pts, pts[1:])]
    total = sum(L for _, _, L in tramos) or 1.0
    hecho = 0.0
    for (xa, za), (xb, zb), L in tramos:
        if L < 1e-6:
            continue
        ux, uz = (xb - xa) / L, (zb - za) / L
        d = 0.0
        while d < L:
            yield xa + ux * d, za + uz * d, (hecho + d) / total, ux, uz
            d += paso
        hecho += L
    xb, zb = pts[-1]
    yield xb, zb, 1.0, 0.0, 0.0


def cota(x, z):
    i = min(AL - 1, max(0, int(z)))
    j = min(AN - 1, max(0, int(x)))
    return float(DEM[i, j])


def vecino(a, d, relleno=0):
    dz, dx = ((-1, 0), (0, 1), (1, 0), (0, -1))[d]
    out = np.full_like(a, relleno)
    zs = slice(max(0, -dz), a.shape[0] - max(0, dz))
    zd = slice(max(0, dz), a.shape[0] - max(0, -dz))
    xs = slice(max(0, -dx), a.shape[1] - max(0, dx))
    xd = slice(max(0, dx), a.shape[1] - max(0, -dx))
    out[zs, xs] = a[zd, xd]
    return out


# ---------------------------------------------------------------- relieve
def relieve():
    ruta = os.path.join(ENTRADA, "relieve.npy")
    if not os.path.exists(ruta):
        print("Sin relieve: terreno llano", flush=True)
        return np.full((AL, AN), 1100.0, np.float32)
    mos = np.load(ruta)
    with open(os.path.join(ENTRADA, "relieve.json")) as f:
        meta = json.load(f)
    n = 2 ** meta["z"]
    xs = X0 + np.arange(AN) + 0.5
    zs = Z0 + np.arange(AL) + 0.5
    lons, _ = a_lonlat(xs, 0)
    _, lats = a_lonlat(0, zs)
    px_x = ((lons + 180.0) / 360.0 * n - meta["tx0"]) * 256 - 0.5
    r = np.radians(lats)
    px_y = ((1.0 - np.log(np.tan(r) + 1.0 / np.cos(r)) / math.pi) / 2.0 * n - meta["ty0"]) * 256 - 0.5

    def lineal(a, pos, eje):
        k = a.shape[eje]
        i0 = np.clip(np.floor(pos).astype(int), 0, k - 2)
        f = np.clip(pos - i0, 0, 1).astype(np.float32)
        a0 = np.take(a, i0, axis=eje)
        a1 = np.take(a, i0 + 1, axis=eje)
        forma = [1, 1]
        forma[eje] = -1
        f = f.reshape(forma)
        return a0 * (1 - f) + a1 * f

    filas = lineal(mos, px_y, 0)
    dem = lineal(filas, px_x, 1).astype(np.float32)
    return ndimage.gaussian_filter(dem, 2.0)


DEM = relieve()

# ---------------------------------------------------------------- recinto amurallado
def es_muralla(t):
    return t.get("barrier") == "city_wall" or t.get("historic") in ("citywalls", "city_wall")


muros = [el for el in ELEMENTOS if el["type"] == "way" and es_muralla(tags(el)) and el.get("geometry")]
print("Tramos de muralla:", len(muros), flush=True)
dentro = np.zeros((AL, AN), bool)
pts_muro = [p for el in muros for p in puntos(el["geometry"])]
if len(pts_muro) >= 3:
    from scipy.spatial import ConvexHull
    arr = np.array(pts_muro)
    casco = arr[ConvexHull(arr).vertices]
    pintar(dentro, mascara_poligono([[tuple(p) for p in casco]]), True)
    CENTRO_MURO = arr.mean(axis=0)
else:
    CENTRO_MURO = np.array([-X0, -Z0], float)


def en_casco(el):
    g = el.get("geometry")
    if not g:
        b = el.get("bounds")
        if not b:
            return False
        x, z = px((b["minlon"] + b["maxlon"]) / 2, (b["minlat"] + b["maxlat"]) / 2)
    else:
        p = g[len(g) // 2]
        if not p:
            return False
        x, z = px(p["lon"], p["lat"])
    i, j = int(z), int(x)
    return 0 <= i < AL and 0 <= j < AN and bool(dentro[i, j])


# ---------------------------------------------------------------- superficies
LANDUSE = {"farmland": CULTIVO, "orchard": CULTIVO, "vineyard": CULTIVO, "allotments": CULTIVO, "plant_nursery": CULTIVO,
           "meadow": CAMPO, "grass": CAMPO, "greenfield": CAMPO, "farmyard": TIERRA, "forest": BOSQUE,
           "residential": CAMPO, "commercial": PATIO, "retail": PATIO, "industrial": INDUSTRIAL,
           "construction": TIERRA, "brownfield": TIERRA, "railway": INDUSTRIAL, "garages": INDUSTRIAL,
           "cemetery": CEMENTERIO, "religious": PATIO, "recreation_ground": PARQUE, "village_green": PARQUE,
           "quarry": ROCA, "landfill": TIERRA, "military": INDUSTRIAL, "education": PATIO, "institutional": PATIO,
           "flowerbed": PARQUE, "basin": AGUA, "reservoir": AGUA}
NATURAL = {"wood": BOSQUE, "scrub": MATORRAL, "heath": MATORRAL, "grassland": CAMPO, "bare_rock": ROCA,
           "scree": ROCA, "rock": ROCA, "sand": TIERRA, "beach": TIERRA, "wetland": CAMPO}
LEISURE = {"park": PARQUE, "garden": PARQUE, "pitch": DEPORTE, "playground": TIERRA, "track": PISTA,
           "dog_park": PARQUE, "golf_course": CAMPO, "common": PARQUE, "schoolyard": PATIO, "fitness_station": TIERRA}
AMENITY = {"parking": APARC, "school": PATIO, "university": PATIO, "college": PATIO, "hospital": PATIO,
           "kindergarten": PATIO, "marketplace": PLAZA, "grave_yard": CEMENTERIO, "bus_station": PATIO,
           "fuel": PATIO, "townhall": PATIO, "place_of_worship": PATIO, "clinic": PATIO}

capas = [[] for _ in range(6)]
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] == "node" or not es_area(el) or "building" in t or "building:part" in t:
        continue
    v = None
    nivel = 0
    if t.get("landuse") in LANDUSE:
        v, nivel = LANDUSE[t["landuse"]], 0
        if t["landuse"] == "residential" and en_casco(el):
            v = PATIO
    if t.get("natural") in NATURAL:
        v, nivel = NATURAL[t["natural"]], 1
    if t.get("leisure") in LEISURE:
        v, nivel = LEISURE[t["leisure"]], 2
    if t.get("amenity") in AMENITY:
        v, nivel = AMENITY[t["amenity"]], 2 if t["amenity"] != "parking" else 3
    if (t.get("natural") == "water" or t.get("waterway") in ("riverbank", "dock") or "water" in t
            or t.get("leisure") == "swimming_pool" or t.get("amenity") == "fountain"):
        v, nivel = AGUA, 4
    if t.get("highway") in ("pedestrian", "footway") and t.get("area") == "yes" or t.get("place") == "square":
        v, nivel = PLAZA, 5
    if "area:highway" in t:
        ah = t["area:highway"]
        v, nivel = (PLAZA if ah in ("pedestrian", "footway") else ACERA if ah == "sidewalk" else CALLE), 5
    if v is not None and not bajo_tierra(t):
        capas[nivel].append((el, v))

for nivel, lista in enumerate(capas[:4]):
    for el, v in lista:
        pintar(suelo, mascara_area(el), v)
print("Usos del suelo pintados", flush=True)

# agua (polígonos y cauces)
for el, v in capas[4]:
    pintar(suelo, mascara_area(el), AGUA)
CAUCE = {"river": 14, "stream": 3, "canal": 5, "drain": 1.5, "ditch": 1.5, "brook": 2}
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] == "way" and t.get("waterway") in CAUCE and el.get("geometry") and not bajo_tierra(t):
        pintar(suelo, mascara_linea(puntos(el["geometry"]), num(t.get("width")) or CAUCE[t["waterway"]]), AGUA)

# ferrocarril
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] == "way" and t.get("railway") in ("rail", "light_rail", "siding", "spur", "yard") and el.get("geometry") \
            and not bajo_tierra(t) and not es_puente(t):
        pintar(suelo, mascara_linea(puntos(el["geometry"]), 4), VIA)

# ---------------------------------------------------------------- calles
ANCHO = {"motorway": 14, "trunk": 12, "primary": 11, "secondary": 9, "tertiary": 8, "unclassified": 6, "residential": 6,
         "living_street": 5, "service": 4, "pedestrian": 5, "footway": 2, "path": 2, "cycleway": 2, "track": 3,
         "steps": 2, "bridleway": 2, "motorway_link": 7, "trunk_link": 7, "primary_link": 7, "secondary_link": 6,
         "tertiary_link": 6, "road": 6, "busway": 6, "platform": 2, "sidewalk": 2, "crossing": 2}
CON_ACERA = {"trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "primary_link",
             "secondary_link", "tertiary_link", "road", "busway"}
CON_LINEA = {"trunk", "primary", "secondary", "tertiary"}
PIEDRA = {"sett", "cobblestone", "paving_stones", "unhewn_cobblestone", "granite", "stone", "cobblestone:flattened"}
TIERRA_T = {"unpaved", "dirt", "gravel", "ground", "compacted", "fine_gravel", "grass", "earth", "sand", "mud", "pebblestone"}

vias = []
for el in ELEMENTOS:
    t = tags(el)
    h = t.get("highway")
    if el["type"] != "way" or h not in ANCHO or not el.get("geometry") or bajo_tierra(t) or t.get("area") == "yes" \
            or es_puente(t):
        continue
    vias.append((el, h, t))

COCHES = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street", "service",
          "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link", "road", "busway"}


def ancho_via(h, t):
    w = num(t.get("width"))
    if w:
        return w
    carriles = num(t.get("lanes"))
    if carriles and h in COCHES:
        return max(ANCHO[h], carriles * 3.3 + (1.0 if h in ("motorway", "trunk") else 0))
    return ANCHO[h]


EJES = []  # puntos del eje de las calzadas: x, z, dirección x, dirección z, ancho, ¿interurbana?
for el, h, t in vias:
    if h in COCHES:
        for x, z, f, ux, uz in recorrer(puntos(el["geometry"]), 1.0):
            if ux or uz:
                EJES.append((x, z, ux, uz, ancho_via(h, t), h in ("motorway", "trunk", "motorway_link", "trunk_link")))
EJES = np.array(EJES, np.float32) if EJES else np.zeros((0, 6), np.float32)

for el, h, t in vias:  # aceras
    if h in CON_ACERA and t.get("sidewalk") not in ("no", "none") and not en_casco(el):
        w = ancho_via(h, t)
        m = mascara_linea(puntos(el["geometry"]), w + 4)
        pintar(suelo, m, ACERA)
        pintar(vial, m, True)

for el, h, t in vias:  # calzadas y caminos
    w = ancho_via(h, t)
    sup = t.get("surface", "")
    casco = en_casco(el)
    if h == "steps":
        v = ESCALONES
    elif h in ("living_street", "pedestrian"):
        v = EMPEDRADO
    elif h in ("footway", "platform", "sidewalk", "crossing"):
        v = TIERRA if sup in TIERRA_T else (EMPEDRADO if casco or sup in PIEDRA else ACERA)
    elif h in ("path", "track", "bridleway"):
        v = (EMPEDRADO if sup in PIEDRA else ACERA) if sup and sup not in TIERRA_T else TIERRA
    elif h == "cycleway":
        v = BICI
    elif sup in PIEDRA or (casco and h in ("residential", "unclassified", "service") and sup not in ("asphalt",)):
        v = EMPEDRADO
    elif sup in TIERRA_T:
        v = TIERRA
    elif h == "service" and t.get("service") == "parking_aisle":
        v = APARC
    else:
        v = CALLE
    m = mascara_linea(puntos(el["geometry"]), w)
    pintar(suelo, m, v)
    pintar(vial, m, True)

for el, v in capas[5]:  # plazas y zonas peatonales
    m = mascara_area(el)
    pintar(suelo, m, v)
    pintar(vial, m, True)

def marcar(pts, codigo, solo_de):
    """Pinta una línea de 1 bloque guardando su orientación (para las líneas y bordes de la carretera)."""
    for a, b in zip(pts, pts[1:]):
        d = 0 if abs(b[1] - a[1]) >= abs(b[0] - a[0]) else 1
        for cx, cz in linea4([a, b]):
            if 0 <= cz < AL and 0 <= cx < AN and suelo[cz, cx] in solo_de:
                suelo[cz, cx] = codigo
                dsuelo[cz, cx] = d


for el, h, t in vias:  # línea central: discontinua en doble sentido
    if h in CON_LINEA | {"motorway", "trunk"} and t.get("oneway") not in ("yes", "1", "-1") and (num(t.get("lanes")) or 2) >= 2:
        marcar(puntos(el["geometry"]), LINEA, (CALLE,))
for el, h, t in vias:  # carreteras: líneas continuas en los bordes de la calzada
    if h in ("motorway", "trunk", "motorway_link", "trunk_link", "primary", "secondary") and not en_casco(el) \
            and (t.get("sidewalk") in ("no", "none") or h in ("motorway", "trunk", "motorway_link", "trunk_link")):
        w = ancho_via(h, t)
        pts = puntos(el["geometry"])
        for lado in (-1, 1):
            borde_pts = []
            for x, z, f, ux, uz in recorrer(pts, 2.0):
                if ux or uz:
                    borde_pts.append((x - uz * lado * (w / 2 - 0.8), z + ux * lado * (w / 2 - 0.8)))
            if len(borde_pts) > 1:
                marcar(borde_pts, LINEA_CONT, (CALLE,))

# glorietas: el centro es un jardín
for el, h, t in vias:
    if t.get("junction") in ("roundabout", "circular") and es_area(el):
        m = mascara_area(el)
        if m is not None:
            sl, k = m
            sub = suelo[sl]
            sub[k & ~np.isin(sub, [CALLE, LINEA, LINEA_CONT, ACERA, AGUA])] = PARQUE

# pasos de cebra, semáforos y paradas de autobús (nodos de OpenStreetMap)
from scipy.spatial import cKDTree as _Arbol  # noqa: E402

n_cebra = n_sem = n_bus = 0
if len(EJES):
    arbol_ejes = _Arbol(EJES[:, :2])
    for el in ELEMENTOS:
        t = tags(el)
        if el["type"] != "node" or t.get("highway") not in ("crossing", "traffic_signals", "bus_stop"):
            continue
        x, z = px(el["lon"], el["lat"])
        dist, i = arbol_ejes.query((x, z))
        if dist > 14:
            continue
        ex_, ez_, ux, uz, w, _ = EJES[i]
        nx_, nz_ = -uz, ux
        d_vial = 0 if abs(uz) >= abs(ux) else 1
        if t["highway"] == "crossing" and t.get("crossing") not in ("unmarked", "no", "informal") and dist < 4:
            r = int(w / 2 + 3)
            for cz in range(int(ez_) - r, int(ez_) + r + 1):
                for cx in range(int(ex_) - r, int(ex_) + r + 1):
                    if not (0 <= cz < AL and 0 <= cx < AN) or suelo[cz, cx] not in (CALLE, LINEA, LINEA_CONT):
                        continue
                    a = (cx + .5 - ex_) * ux + (cz + .5 - ez_) * uz
                    b = (cx + .5 - ex_) * nx_ + (cz + .5 - ez_) * nz_
                    if abs(a) <= 2.0 and abs(b) <= w / 2:
                        suelo[cz, cx] = CEBRA
                        dsuelo[cz, cx] = d_vial
            n_cebra += 1
        elif t["highway"] == "traffic_signals":
            for lado in (-1, 1):
                sx_, sz_ = ex_ + nx_ * lado * (w / 2 + 1.3), ez_ + nz_ * lado * (w / 2 + 1.3)
                hacia = (0 if -lado * nz_ < 0 else 2) if abs(nz_) >= abs(nx_) else (1 if -lado * nx_ > 0 else 3)
                i_, j_ = int(sz_), int(sx_)
                if 0 <= i_ < AL and 0 <= j_ < AN and obj[i_, j_] == 0 and suelo[i_, j_] in (ACERA, EMPEDRADO, PLAZA, CAMPO, PARQUE):
                    obj[i_, j_] = SEMAFORO | (hacia << 4)
                    n_sem += 1
        else:
            lado = 1 if (x - ex_) * nx_ + (z - ez_) * nz_ >= 0 else -1
            sx_, sz_ = ex_ + nx_ * lado * (w / 2 + 1.6), ez_ + nz_ * lado * (w / 2 + 1.6)
            hacia = (0 if -lado * nz_ < 0 else 2) if abs(nz_) >= abs(nx_) else (1 if -lado * nx_ > 0 else 3)
            i_, j_ = int(sz_), int(sx_)
            if 0 <= i_ < AL and 0 <= j_ < AN and obj[i_, j_] == 0 and suelo[i_, j_] in (ACERA, EMPEDRADO, PLAZA, CAMPO, PARQUE, PATIO):
                obj[i_, j_] = PARADA | (hacia << 4)
                n_bus += 1

# guardarraíles en autovías y nacionales (fuera de la ciudad)
n_guarda = 0
for x, z, ux, uz, w, interurbana in EJES[::2]:
    if not interurbana:
        continue
    for lado in (-1, 1):
        cx, cz = x - uz * lado * (w / 2 + 0.7), z + ux * lado * (w / 2 + 0.7)
        i_, j_ = int(cz), int(cx)
        if 0 <= i_ < AL and 0 <= j_ < AN and obj[i_, j_] == 0 and suelo[i_, j_] in (CAMPO, MATORRAL, BOSQUE, TIERRA, CULTIVO, PARQUE):
            hacia = (0 if lado * ux > 0 else 2) if abs(ux) >= abs(uz) else (1 if lado * uz < 0 else 3)
            obj[i_, j_] = GUARDARRAIL | (hacia << 4)
            n_guarda += 1

# bordillos: la acera que toca la calzada
CALZADA = np.isin(suelo, [CALLE, LINEA, LINEA_CONT, CEBRA, APARC])
for d in range(4):
    toca = (suelo == ACERA) & vecino(CALZADA, d, False)
    suelo[toca] = BORDILLO
    dsuelo[toca] = d
print("Calles: %d · pasos de cebra %d · semáforos %d · paradas %d · guardarraíles %d · bordillos %d" % (
    len(vias), n_cebra, n_sem, n_bus, n_guarda, int((suelo == BORDILLO).sum())), flush=True)

# muros, vallas y setos (OpenStreetMap)
n_valla = 0
for el in ELEMENTOS:
    t = tags(el)
    b = t.get("barrier")
    if el["type"] != "way" or b not in ("wall", "retaining_wall", "fence", "hedge", "guard_rail") or not el.get("geometry"):
        continue
    o = MURO if b in ("wall", "retaining_wall") else SETO if b == "hedge" else GUARDARRAIL if b == "guard_rail" else VALLA
    for cx, cz in linea4(puntos(el["geometry"])):
        if 0 <= cz < AL and 0 <= cx < AN and obj[cz, cx] == 0 and suelo[cz, cx] in (CAMPO, PARQUE, PATIO, TIERRA, CULTIVO, MATORRAL, BOSQUE, ACERA, CEMENTERIO):
            obj[cz, cx] = o
            n_valla += 1
print("Muros, vallas y setos: %d bloques" % n_valla, flush=True)

# ---------------------------------------------------------------- muralla, puertas y cubos
for el in muros:
    t = tags(el)
    alto_m = int(num(t.get("height")) or 12)
    m = mascara_linea(puntos(el["geometry"]), num(t.get("width")) or 3.2)
    pintar(suelo, m, MURALLA)
    pintar(muralla_alto, m, max(6, min(alto_m, 20)))
cerca_muro = ndimage.binary_dilation(suelo == MURALLA, iterations=9)


def es_torre(t):
    return (t.get("building") == "tower" or t.get("man_made") == "tower" or t.get("historic") in ("tower", "fort")
            or t.get("defensive") or t.get("fortification_type") or t.get("tower:type") == "defensive")


torres = 0
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] in ("way", "relation") and es_torre(t) and es_area(el):
        m = mascara_area(el)
        if m is None:
            continue
        sl, k = m
        if (cerca_muro[sl] & k).any():
            pintar(suelo, m, MURALLA)
            pintar(muralla_alto, m, 15)
            torres += 1
if muros and torres < 30:  # Ávila tiene 87 cubos: si OSM no los trae, se levantan a lo largo del lienzo
    for el in muros:
        p = puntos(el["geometry"])
        acum = 11.0
        for (xa, za), (xb, zb) in zip(p, p[1:]):
            L = math.hypot(xb - xa, zb - za)
            if L < 1e-6:
                continue
            ux, uz = (xb - xa) / L, (zb - za) / L
            nx, nz = -uz, ux
            while acum < L:
                cx, cz = xa + ux * acum, za + uz * acum
                if (cx - CENTRO_MURO[0]) * nx + (cz - CENTRO_MURO[1]) * nz < 0:
                    nx, nz = -nx, -nz
                cx, cz = cx + nx * 2.6, cz + nz * 2.6
                anillo = [(cx + 4.2 * math.cos(a / 10 * math.pi), cz + 4.2 * math.sin(a / 10 * math.pi)) for a in range(20)]
                m = mascara_poligono([anillo])
                pintar(suelo, m, MURALLA)
                pintar(muralla_alto, m, 15)
                torres += 1
                acum += 23.0
            acum -= L
print("Cubos de la muralla:", torres, flush=True)
puertas_muralla = (suelo == MURALLA) & vial

# ---------------------------------------------------------------- edificios
CASA = {"house", "detached", "semidetached_house", "terrace", "bungalow", "farm", "cabin", "villa"}
NAVE = {"industrial", "warehouse", "retail", "commercial", "supermarket", "manufacture", "hangar", "barn",
        "sports_hall", "stable", "cowshed", "greenhouse", "riding_hall", "train_station", "transportation", "stadium"}
CHICO = {"garage", "garages", "shed", "hut", "carport", "roof", "kiosk", "toilets", "service", "transformer_tower",
         "container", "shelter", "bunker"}
PUBLICO = {"school", "university", "college", "hospital", "public", "civic", "government", "office", "hotel",
           "kindergarten", "fire_station", "sports_centre", "dormitory"}
RELIGIOSO = {"cathedral", "church", "chapel", "basilica", "monastery", "convent", "temple", "mosque", "shrine",
             "religious", "presbytery"}
HISTORICO = {"castle", "palace", "tower", "fortress", "city_gate", "ruins"}


def eleccion(r, opciones):
    acc = 0.0
    for v, p in opciones:
        acc += p
        if r < acc:
            return v
    return opciones[-1][0]


p_alto = [0]
p_mat = [0]
p_padre = [0]


def alto_de(t, b, casco):
    h = num(t.get("height"))
    lv = num(t.get("building:levels"))
    if h:
        return int(max(3, min(150, round(h))))
    if lv is not None and lv >= 1:
        return int(max(3, min(150, round(lv) * 3 + 1)))
    if b == "cathedral":
        return 30
    if b in ("church", "basilica"):
        return 18
    if b in ("chapel", "shrine"):
        return 10
    if b in ("monastery", "convent", "castle", "palace"):
        return 13
    if b in ("tower", "city_gate"):
        return 15
    if b in CASA:
        return 7
    if b in CHICO:
        return 4
    if b in NAVE:
        return 8
    if b in PUBLICO:
        return 13
    if b in ("apartments", "residential"):
        return 10 if casco else 16
    return 10 if casco else 13


def material_de(t, b, casco, alto, r):
    nave = b in NAVE or b in CHICO or b in RELIGIOSO or t.get("amenity") == "place_of_worship"
    if b in RELIGIOSO or b in HISTORICO or t.get("amenity") == "place_of_worship" or "historic" in t:
        return GRANITO, TEJA, nave
    if casco:
        return eleccion(r, [(GRANITO, .55), (CALENA, .15), (GOTELE, .2), (LADRILLO, .1)]), TEJA, nave
    if b in CASA:
        return eleccion(r, [(GOTELE, .45), (LADRILLO, .35), (CALENA, .1), (GRANITO, .1)]), TEJA, nave
    if b in NAVE:
        return INDUS, PLANO, True
    if b in CHICO:
        return eleccion(r, [(HORMIGON, .6), (LADRILLO, .4)]), PLANO, True
    if b in PUBLICO:
        return eleccion(r, [(LADRILLO, .45), (HORMIGON, .3), (GOTELE, .15), (CRISTAL, .1)]), PLANO, nave
    if alto <= 8:
        return eleccion(r, [(GOTELE, .45), (LADRILLO, .4), (CALENA, .15)]), TEJA, nave
    estilo = PLANO if alto >= 16 and azar("e", r) < .7 or azar("e2", r) < .4 else TEJA
    return eleccion(r, [(LADRILLO, .45), (GOTELE, .25), (TERRACOTA, .15), (HORMIGON, .1), (CALENA, .05)]), estilo, nave


edificios = []
partes = []
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] not in ("way", "relation") or bajo_tierra(t):
        continue
    if "building" in t and t["building"] not in ("no", "entrance") and es_area(el):
        edificios.append(el)
    elif "building:part" in t and t["building:part"] not in ("no", "roof") and es_area(el):
        partes.append(el)

ruta_cat = os.path.join(ENTRADA, "catastro.json")
CATASTRO = json.load(open(ruta_cat, encoding="utf-8")) if os.path.exists(ruta_cat) else None
ESPECIAL = RELIGIOSO | HISTORICO | {"tower", "cathedral"}


p_tipo = [0]


def nuevo_id(a, m_, estilo, nave, padre=None, tipo=None):
    bid = len(p_alto)
    p_alto.append(int(max(3, min(150, a))))
    p_mat.append(m_ | (estilo << 4) | (int(nave) << 6))
    p_padre.append(bid if padre is None else padre)
    p_tipo.append(tipo if tipo is not None else (p_tipo[padre] if padre is not None else 0))
    return bid


def poligono_ll(ext, inn):
    return mascara_poligono([[px(lon, lat) for lon, lat in r] for r in ext], [[px(lon, lat) for lon, lat in r] for r in inn])


n_cat = n_partes = n_osm = 0
if CATASTRO:
    # 1) Catastro: huella exacta de cada edificio y plantas reales de cada parte
    uso_de = {}
    ref_bid = {}
    USO_BID = {}
    for e in CATASTRO["edificios"]:
        m = poligono_ll(e["ext"], e["int"])
        if m is None:
            continue
        sl, k = m
        casco = bool((dentro[sl] & k).any())
        uso = (e.get("uso") or "1_residential").lower()
        viv = int(num(e.get("viv")) or 0)
        anio = int(num(e.get("anio")) or 1980)
        r = azar("cat", e.get("id"))
        # fachada según época y uso (como se construía en Ávila en cada década)
        tipo = 0
        if casco or anio < 1900:
            mt, est, nave = eleccion(r, [(GRANITO, .4), (MAMPOSTERIA, .25), (CALENA, .15), (GOTELE, .2)]), TEJA, False
            tipo = T_PISOS if viv > 1 else T_CASA
        elif uso.startswith("1"):
            if viv <= 1:  # chalé o casa unifamiliar
                tipo = T_CASA
                if anio < 1970:
                    mt = eleccion(r, [(MAMPOSTERIA, .3), (GOTELE, .4), (LADRILLO_ROJO, .3)])
                elif anio < 2000:
                    mt = eleccion(r, [(LADRILLO, .4), (MONO_CREMA, .3), (GOTELE, .2), (GRANITO, .1)])
                else:
                    mt = eleccion(r, [(MONO_CREMA, .35), (MONO_GRIS, .25), (GOTELE, .25), (LADRILLO, .15)])
                est, nave = TEJA, False
            else:  # bloque de pisos (el tejado se decide por la altura de cada parte)
                tipo = T_PISOS
                if anio < 1960:
                    mt = eleccion(r, [(GOTELE, .4), (MONO_SALMON, .3), (LADRILLO_ROJO, .3)])
                elif anio < 1986:
                    mt = eleccion(r, [(LADRILLO_ROJO, .5), (LADRILLO, .3), (MONO_SALMON, .2)])
                elif anio < 2006:
                    mt = eleccion(r, [(LADRILLO, .45), (MONO_CREMA, .3), (MONO_SALMON, .25)])
                else:
                    mt = eleccion(r, [(MONO_CREMA, .3), (MONO_GRIS, .3), (GOTELE, .2), (HORMIGON, .1), (CRISTAL, .1)])
                est, nave = -1, False
        elif uso.startswith("3"):
            mt, est, nave, tipo = CHAPA, PLANO, True, T_NAVE
        elif uso.startswith("2"):
            mt, est, nave, tipo = eleccion(r, [(LADRILLO, .6), (MADERA, .4)]), TEJA, True, T_NAVE
        elif uso.startswith("4_1"):
            mt, est, nave = eleccion(r, [(CRISTAL, .45), (HORMIGON, .25), (MONO_GRIS, .3)]), PLANO, False
        elif uso.startswith("4_2"):
            mt, est, nave, tipo = eleccion(r, [(CHAPA, .45), (HORMIGON, .3), (MONO_GRIS, .25)]), PLANO, True, T_COMERCIO
        else:
            mt, est, nave = eleccion(r, [(LADRILLO, .4), (HORMIGON, .3), (MONO_CREMA, .3)]), PLANO, False
        if (e.get("estado") or "").lower() in ("ruin", "ruina"):
            mt, est = LADRILLO, PLANO
        bid = nuevo_id(4, mt, max(est, 0), nave, tipo=tipo)
        uso_de[bid] = est
        USO_BID[bid] = uso
        ref_bid[(e.get("id") or "")[:14]] = bid
        pintar(ids, m, bid)
        n_cat += 1
    con_partes = set()
    for q in CATASTRO["partes"]:
        pl = int(num(q.get("plantas")) or 0)
        if pl < 1:
            continue
        padre = ref_bid.get((q.get("id") or "")[:14])
        m = poligono_ll(q["ext"], q["int"])
        if m is None:
            continue
        sl, k = m
        if padre is None:
            debajo = ids[sl][k]
            debajo = debajo[debajo > 0]
            if debajo.size == 0:
                continue
            padre = int(np.bincount(debajo).argmax())
        a = pl * 3 + 1
        est = uso_de.get(padre, 0)
        if est < 0:
            est = PLANO if pl >= 5 and azar("p", q.get("id")) < .75 or azar("p2", q.get("id")) < .35 else TEJA
        bid = nuevo_id(a, p_mat[padre] & 15, est, (p_mat[padre] >> 6) & 1, padre)
        pintar(ids, m, bid, solo=(ids > 0))
        con_partes.add(padre)
        n_partes += 1
    # lo que queda de la huella sin ninguna parte encima son patios interiores
    huella = np.array([(b in con_partes) for b in range(len(p_alto))])
    patio = huella[ids] & (ids > 0)
    ids[patio] = 0
    suelo[patio] = PATIO
    # piscinas
    for o in CATASTRO.get("otras", []):
        if "pool" in (o.get("tipo") or "").lower():
            pintar(suelo, poligono_ll(o["ext"], o["int"]), AGUA)
    print("Catastro: %d edificios, %d partes con plantas" % (n_cat, n_partes), flush=True)

# 2) OpenStreetMap: monumentos (catedral, iglesias, torres) y edificios que faltan en el Catastro
for el in edificios:
    t = tags(el)
    b = t["building"]
    m = mascara_area(el)
    if m is None:
        continue
    casco = en_casco(el)
    sl, k = m
    if es_torre(t) and (cerca_muro[sl] & k).any():
        continue  # ya es un cubo de la muralla
    a = alto_de(t, b, casco)
    mat_, estilo, nave = material_de(t, b, casco, a, azar(el["type"], el["id"]))
    debajo = ids[sl][k]
    cubierto = (debajo > 0).mean() if debajo.size else 0
    if CATASTRO and cubierto > 0.3:
        especial = b in ESPECIAL or t.get("amenity") == "place_of_worship" or "historic" in t or "height" in t
        if especial:  # el Catastro no sabe que es una iglesia: se sube su altura y se hace de granito
            for bid in set(debajo[debajo > 0].tolist()):
                p_alto[bid] = max(p_alto[bid], a)
                p_mat[bid] = (SILLAR if mat_ == GRANITO else mat_) | (estilo << 4) | (int(nave) << 6)
                p_tipo[bid] = T_MONUMENTO
        continue
    pintar(ids, m, nuevo_id(a, mat_, estilo, nave), solo=(ids == 0) if CATASTRO else None)
    n_osm += 1

if not CATASTRO:
    for el in partes:
        t = tags(el)
        if num(t.get("height")) is None and (num(t.get("building:levels")) or 0) < 1:
            continue
        m = mascara_area(el)
        if m is None:
            continue
        sl, k = m
        debajo = ids[sl][k]
        debajo = debajo[debajo > 0]
        if debajo.size == 0:
            continue
        padre = int(np.bincount(debajo).argmax())
        pintar(ids, m, nuevo_id(alto_de(t, "yes", False), p_mat[padre] & 15, (p_mat[padre] >> 4) & 3, (p_mat[padre] >> 6) & 1, padre),
               solo=(ids > 0))
print("Edificios de OpenStreetMap añadidos: %d" % n_osm, flush=True)

p_alto = np.array(p_alto, np.int32)
p_mat = np.array(p_mat, np.int32)
p_padre = np.array(p_padre, np.int32)
p_tipo = np.array(p_tipo, np.int32)
hay = ids > 0
suelo[hay] = EDIFICIO
obj[hay & np.isin(obj & 15, [MURO, VALLA, SETO, GUARDARRAIL, SEMAFORO, PARADA, FAROLA, ARBOL, BANCO])] = 0
alto = np.where(hay, p_alto[ids], 0).astype(np.int32)
mat = np.where(hay, p_mat[ids], 0).astype(np.int32)
es_m = suelo == MURALLA
alto[es_m] = muralla_alto[es_m]
mat[es_m] = GRANITO

# ---------------------------------------------------------------- terreno
emin = float(np.percentile(DEM, 0.2))
grupo = np.where(hay, p_padre[ids], 0)
sumas = np.bincount(grupo.ravel(), weights=DEM.ravel())
cuentas = np.bincount(grupo.ravel())
base = sumas / np.maximum(cuentas, 1)
elev = np.where(hay, base[grupo], DEM)
elev[suelo == AGUA] -= 1.0
medios = np.clip(np.floor((elev - emin) * 2 + 0.5), 0, 511).astype(np.int32)
ALT = (medios // 2).astype(np.uint8)
MEDIO = ((medios & 1) == 1) & ~hay & (suelo != AGUA)
del medios
print("Relieve: %.0f m (y=62) a %.0f m" % (emin, emin + int(ALT.max())), flush=True)



borde = np.zeros((AL, AN), bool)
for d in range(4):
    borde |= hay & (vecino(ids, d, -1) != ids)
    borde |= es_m & (vecino(suelo, d, 255) != MURALLA)
mat |= (borde.astype(np.int32) << 7)

estilo_teja = hay & (((mat >> 4) & 3) == TEJA)
dist = ndimage.distance_transform_cdt(hay & ~borde, metric="chessboard")
tejado = np.where(estilo_teja, np.minimum((dist + 1) // 2, 4), 0).astype(np.uint8)
dist8 = np.minimum(dist, 255).astype(np.uint8)
del dist
# tejados de verdad: en cada escalón va una teja en escalera mirando hacia donde sube el tejado
nivel = np.where(estilo_teja, tejado.astype(np.int16), -1)
sube = np.full((AL, AN), -1, np.int8)
for d in range(4):
    nv = vecino(nivel, d, -1)
    mismo = vecino(ids, d, -1) == ids
    sube[(sube < 0) & estilo_teja & mismo & (nv > nivel)] = d
tejado |= np.where(sube >= 0, (0x40 | (np.maximum(sube, 0).astype(np.uint8) << 4)), 0).astype(np.uint8)
del nivel, sube
# fachadas: hacia dónde da cada pared y si da a la calle
CALLE_FACHADA = np.isin(suelo, [ACERA, BORDILLO, EMPEDRADO, PLAZA, CALLE, LINEA, CEBRA, APARC])
fachada_dir = np.zeros((AL, AN), np.uint8)
a_calle = np.zeros((AL, AN), bool)
for d in range(4):
    sale = hay & (vecino(ids, d, -1) != ids) & (vecino(ids, d, -1) <= 0)
    da = sale & vecino(CALLE_FACHADA, d, False)
    fachada_dir[sale & ~a_calle] = d
    fachada_dir[da] = d
    a_calle |= da
tipo_c = np.where(hay, p_tipo[ids], 0)
plantas_c = np.where(hay, p_alto[ids], 0)
comercial = a_calle & (((tipo_c == T_PISOS) & (plantas_c >= 10)) | (tipo_c == T_COMERCIO))
del tipo_c, plantas_c

# ---------------------------------------------------------------- puertas y escaleras
CALLEJERO = np.isin(suelo, [ACERA, EMPEDRADO, PLAZA, CALLE, PATIO, APARC, CAMPO, PARQUE, TIERRA, ESCALONES, LINEA, BICI])
PREFERIDO = np.isin(suelo, [ACERA, EMPEDRADO, PLAZA])
objetos = ndimage.find_objects(ids)
chimenea = np.zeros((AL, AN), bool)
n_puertas = n_escaleras = 0
for i, sl in enumerate(objetos):
    if sl is None:
        continue
    bid = i + 1
    zs = slice(max(0, sl[0].start - 1), min(AL, sl[0].stop + 1))
    xs = slice(max(0, sl[1].start - 1), min(AN, sl[1].stop + 1))
    m = ids[zs, xs] == bid
    e = m & borde[zs, xs]
    cal = CALLEJERO[zs, xs]
    pre = PREFERIDO[zs, xs]
    mejor = None
    for d in range(4):
        fuera = vecino(cal, d, False) & ~vecino(m, d, False)
        cand = np.argwhere(e & fuera)
        if len(cand) == 0:
            continue
        puntos_pref = (e & fuera & vecino(pre, d, False))
        if puntos_pref.any():
            cand = np.argwhere(puntos_pref)
        c = cand[len(cand) // 2]
        valor = (2 if puntos_pref.any() else 1, len(cand))
        if mejor is None or valor > mejor[0]:
            mejor = (valor, c, d)
    if ((p_mat[bid] >> 4) & 3) == TEJA and p_tipo[bid] in (T_CASA, T_PISOS) and m.sum() >= 30:
        dd = np.where(m, dist8[zs, xs], 0)
        cz, cx = np.unravel_index(int(dd.argmax()), dd.shape)
        if dd[cz, cx] >= 2:
            chimenea[zs.start + cz, xs.start + cx] = True
    if mejor is not None:
        _, (cz, cx), d = mejor
        obj[zs.start + cz, xs.start + cx] = PUERTA | (d << 4)
        n_puertas += 1
    if p_alto[bid] >= 7 and not (p_mat[bid] >> 6) & 1:
        interior = m & ~e
        for d in range(4):
            c = np.argwhere(interior & vecino(e, d, False))
            if len(c):
                cz, cx = c[len(c) // 2]
                if obj[zs.start + cz, xs.start + cx] == 0:
                    obj[zs.start + cz, xs.start + cx] = ESCALERA | (((d + 2) % 4) << 4)
                    n_escaleras += 1
                break
print("Puertas: %d · escaleras: %d" % (n_puertas, n_escaleras), flush=True)
obj[puertas_muralla] = ARCO

# ---------------------------------------------------------------- túneles, puentes y vías del tren
def poner(x, z, o, validos):
    i, j = int(z), int(x)
    if 0 <= i < AL and 0 <= j < AN and obj[i, j] == 0 and suelo[i, j] in validos:
        obj[i, j] = o
        return True
    return False


def estampar(arr_m, arr_t, x, z, radio, valor_m, tipo):
    r = int(math.ceil(radio)) + 1
    i0, i1 = max(0, int(z) - r), min(AL, int(z) + r + 1)
    j0, j1 = max(0, int(x) - r), min(AN, int(x) + r + 1)
    if i0 >= i1 or j0 >= j1:
        return
    yy, xx = np.ogrid[i0:i1, j0:j1]
    m = (xx + 0.5 - x) ** 2 + (yy + 0.5 - z) ** 2 <= max(radio, 0.7) ** 2
    sm, st = arr_m[i0:i1, j0:j1], arr_t[i0:i1, j0:j1]
    m &= sm == 0
    sm[m] = valor_m
    st[m] = tipo


RIELES = ("rail", "light_rail", "siding", "spur", "yard", "narrow_gauge", "subway")
n_tun = n_pue = n_rail = 0
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] != "way" or not el.get("geometry"):
        continue
    es_rail = t.get("railway") in RIELES
    h = t.get("highway")
    if not es_rail and h not in ANCHO:
        continue
    pts = puntos(el["geometry"])
    if len(pts) < 2:
        continue
    tun, pue = t.get("tunnel") not in (None, "no"), es_puente(t)
    if not (tun or pue):
        if es_rail and t.get("railway") != "subway":
            for cx, cz in linea4(pts):
                if 0 <= cz < AL and 0 <= cx < AN:
                    carril[cz, cx] = True
            for x, z, f, ux, uz in recorrer(pts, 55.0):
                poner(x - uz * 3.2, z + ux * 3.2, CATENARIA, (VIA, CAMPO, MATORRAL, TIERRA)) if 0 < f < 1 else None
            n_rail += 1
        continue
    w = num(t.get("width")) or (4 if es_rail else ANCHO[h] + (4 if h in CON_ACERA else 0))
    tipo = VIA if es_rail else (EMPEDRADO if h in ("footway", "pedestrian", "steps", "path", "living_street", "cycleway") else CALLE)
    za, zb = cota(*pts[0]), cota(*pts[-1])
    if tun:
        pasaje = t.get("tunnel") == "building_passage" or t.get("covered") == "yes"
        for x, z, f, _, _ in recorrer(pts):
            estampar(tunel_m, tunel_t, x, z, w / 2, -5.0 if pasaje else za + (zb - za) * f, tipo)
        n_tun += 1
    else:
        for x, z, f, _, _ in recorrer(pts):
            estampar(puente_m, puente_t, x, z, w / 2, za + (zb - za) * f, tipo)
        for x, z, f, _, _ in recorrer(pts, 14.0):
            if 0.05 < f < 0.95 and 0 <= int(z) < AL and 0 <= int(x) < AN:
                puente_t[int(z), int(x)] |= 0x80
        n_pue += 1
    if es_rail:
        destino = tunel_t if tun else puente_t
        for cx, cz in linea4(pts):
            if 0 <= cz < AL and 0 <= cx < AN:
                destino[cz, cx] = (destino[cz, cx] & 0xC0) | VIA_TREN
hay_p = puente_m != 0
borde_p = np.zeros_like(hay_p)
for d in range(4):
    borde_p |= hay_p & ~vecino(hay_p, d, False)
puente_t[borde_p] |= 0x40
obj[carril & (suelo == VIA) & (obj == 0)] = CARRIL
print("Vías de tren: %d tramos (%d celdas de carril) · túneles y pasajes: %d · puentes: %d" % (
    n_rail, int((obj == CARRIL).sum()), n_tun, n_pue), flush=True)

# ---------------------------------------------------------------- farolas, árboles y bancos
ANDABLE = (ACERA, PLAZA, EMPEDRADO, PARQUE, CAMPO, PATIO, APARC, TIERRA)
n_far = 0
for el, h, t in vias:
    if h not in CON_ACERA or t.get("sidewalk") in ("no", "none") or en_casco(el):
        continue
    w = num(t.get("width")) or ANCHO[h]
    p = puntos(el["geometry"])
    acum, lado = 8.0, 1
    for (xa, za), (xb, zb) in zip(p, p[1:]):
        L = math.hypot(xb - xa, zb - za)
        if L < 1e-6:
            continue
        ux, uz = (xb - xa) / L, (zb - za) / L
        while acum < L:
            off = (w / 2 + 1.3) * lado
            if poner(xa + ux * acum - uz * off, za + uz * acum + ux * off, FAROLA, (ACERA,)):
                n_far += 1
            lado = -lado
            acum += 26.0
        acum -= L
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] != "node":
        continue
    x, z = px(el["lon"], el["lat"])
    if t.get("highway") == "street_lamp":
        n_far += poner(x, z, FAROLA, ANDABLE)
    elif t.get("natural") == "tree":
        poner(x, z, ARBOL, ANDABLE + (CEMENTERIO, BOSQUE, MATORRAL))
    elif t.get("amenity") == "bench":
        poner(x, z, BANCO, ANDABLE)
for el in ELEMENTOS:
    t = tags(el)
    if el["type"] == "way" and t.get("natural") == "tree_row" and el.get("geometry"):
        p = puntos(el["geometry"])
        acum = 0.0
        for (xa, za), (xb, zb) in zip(p, p[1:]):
            L = math.hypot(xb - xa, zb - za)
            while acum < L:
                poner(xa + (xb - xa) * acum / max(L, 1e-6), za + (zb - za) * acum / max(L, 1e-6), ARBOL,
                      ANDABLE + (BOSQUE, MATORRAL))
                acum += 7.0
            acum -= L
print("Farolas:", n_far, flush=True)

# ---------------------------------------------------------------- rótulos de comercios, fábricas y monumentos
from scipy.spatial import cKDTree  # noqa: E402

puertas = np.argwhere((obj & 15) == PUERTA)
rotulos = {}
CON_NOMBRE = ("shop", "amenity", "office", "tourism", "craft", "industrial", "historic", "leisure", "healthcare",
              "building", "railway", "man_made", "landuse")
if len(puertas):
    arbol_p = cKDTree(puertas[:, ::-1] + 0.5)
    for el in ELEMENTOS:
        t = tags(el)
        nm = t.get("name") or t.get("brand")
        if not nm or "highway" in t or not any(k in t for k in CON_NOMBRE) or t.get("amenity") in ("bench", "parking", "waste_basket"):
            continue
        if el["type"] == "node":
            x, z = px(el["lon"], el["lat"])
        else:
            g = el.get("geometry") or next((m.get("geometry") for m in el.get("members", []) if m.get("geometry")), None)
            if not g:
                continue
            pp = puntos(g)
            x, z = sum(a for a, _ in pp) / len(pp), sum(b for _, b in pp) / len(pp)
        d, i = arbol_p.query((x, z))
        lim = 120 if t.get("landuse") == "industrial" or "industrial" in t else 35
        if d > lim:
            continue
        pz, pxx = puertas[i]
        prio = 3 if ("brand" in t or "shop" in t) else 2 if ("industrial" in t or t.get("landuse") == "industrial" or "office" in t) else 1
        if (pxx, pz) in rotulos and rotulos[(pxx, pz)][0] >= prio:
            continue
        rotulos[(pxx, pz)] = (prio, nm.replace("|", " ").replace("\n", " "), int((obj[pz, pxx] >> 4) & 3))
# lugares que faltan en OpenStreetMap (herramientas/avila/extras.json)
import unicodedata  # noqa: E402


def sin_tildes(x):
    return "".join(c for c in unicodedata.normalize("NFD", x.lower()) if unicodedata.category(c) != "Mn")


ruta_extra = os.path.join(os.path.dirname(__file__), "extras.json")
if os.path.exists(ruta_extra) and len(puertas):
    tam = np.bincount(ids.ravel())
    usos = globals().get("USO_BID", {})
    for ex in json.load(open(ruta_extra, encoding="utf-8")).get("rotulos", []):
        if "calle" in ex:
            pts_c = [p for el in ELEMENTOS if el["type"] == "way" and "highway" in tags(el)
                     and ex["calle"] in sin_tildes(tags(el).get("name", "")) for p in puntos(el["geometry"])]
            if not pts_c:
                print("  extra: no encuentro la calle", ex["calle"], flush=True)
                continue
            x, z = pts_c[len(pts_c) // 2]
        else:
            x, z = px(ex["lon"], ex["lat"])
        cerca = arbol_p.query_ball_point((x, z), ex.get("radio", 150))
        mejor, valor = None, -1
        for i in cerca:
            pz, pxx = puertas[i]
            bid = int(ids[pz, pxx])
            if bid <= 0:
                continue
            v = tam[p_padre[bid]] if p_padre[bid] < len(tam) else tam[bid]
            if str(usos.get(int(p_padre[bid]), "")).startswith("4_2"):
                v *= 3  # los edificios comerciales del Catastro primero
            if v > valor:
                mejor, valor = (pxx, pz), v
        if mejor:
            rotulos[mejor] = (9, ex["nombre"], int((obj[mejor[1], mejor[0]] >> 4) & 3))
            print("  extra:", ex["nombre"], "→", X0 + mejor[0], Z0 + mejor[1], "(" + ex.get("fuente", "") + ")", flush=True)
with open(os.path.join(SALIDA, "nombres.txt"), "w", encoding="utf-8") as f:
    for (pxx, pz), (_, nm, d) in rotulos.items():
        f.write("%d %d %d|%s\n" % (X0 + pxx, Z0 + pz, d, nm))
print("Rótulos: %d" % len(rotulos), flush=True)
for el in ELEMENTOS:
    t = tags(el)
    n = (t.get("name", "") + " " + t.get("brand", "")).lower()
    if any(k in n for k in ("nissan", "mercadona", "renfe", "estación", "catedral", "lidl", "carrefour")):
        print("  lugar:", el["type"], t.get("name") or t.get("brand"), t.get("shop") or t.get("landuse") or t.get("building") or t.get("railway"), flush=True)

# ---------------------------------------------------------------- escritura
os.makedirs(SALIDA, exist_ok=True)
for f in os.listdir(SALIDA):
    if f.startswith("t_") and f.endswith(".bin"):
        os.remove(os.path.join(SALIDA, f))
alto8 = np.clip(alto, 0, 255).astype(np.uint8)
tun_v = np.where(tunel_m == -5.0, ALT.astype(np.int32) + 1, np.clip(np.round(tunel_m - emin) + 1, 1, 255)) * (tunel_m != 0)
tun_v = tun_v.astype(np.uint8)
pue_v = (np.clip(np.round(puente_m - emin) + 1, 1, 255) * (puente_m != 0)).astype(np.uint8)
banderas = (MEDIO.astype(np.uint8) | (np.where(hay, fachada_dir, dsuelo).astype(np.uint8) << 1) | (a_calle.astype(np.uint8) << 3)
            | (comercial.astype(np.uint8) << 4) | (chimenea.astype(np.uint8) << 5))
mat8 = (mat & 255).astype(np.uint8)
total = 0
for ti in range(AL // TESELA):
    for tj in range(AN // TESELA):
        zs = slice(ti * TESELA, (ti + 1) * TESELA)
        xs = slice(tj * TESELA, (tj + 1) * TESELA)
        e = ALT[zs, xs].astype(np.int16)
        delta = np.empty_like(e)
        delta[:, 0] = e[:, 0]
        delta[:, 1:] = e[:, 1:] - e[:, :-1]
        cuerpo = b"".join(a.tobytes() for a in (
            (delta & 255).astype(np.uint8), suelo[zs, xs], alto8[zs, xs], mat8[zs, xs], tejado[zs, xs], obj[zs, xs],
            tun_v[zs, xs], tunel_t[zs, xs], pue_v[zs, xs], puente_t[zs, xs], banderas[zs, xs]))
        datos = gzip.compress(cuerpo, 9)
        total += len(datos)
        with open(os.path.join(SALIDA, "t_%d_%d.bin" % (X0 // TESELA + tj, Z0 // TESELA + ti)), "wb") as f:
            f.write(datos)
with open(os.path.join(SALIDA, "info.txt"), "w") as f:
    f.write("%d %d %d %d %d 11\n" % (X0, Z0, AN, AL, int(round(emin))))
print("Teselas: %d · %.1f MB" % ((AL // TESELA) * (AN // TESELA), total / 1e6), flush=True)

# ---------------------------------------------------------------- vista previa
COLOR = {CAMPO: (122, 160, 80), CALLE: (60, 60, 64), ACERA: (170, 170, 165), EMPEDRADO: (150, 140, 125),
         PLAZA: (190, 180, 160), PARQUE: (80, 150, 60), AGUA: (50, 110, 200), BOSQUE: (40, 100, 40),
         CULTIVO: (190, 170, 90), VIA: (110, 100, 90), APARC: (90, 90, 100), TIERRA: (150, 120, 80),
         DEPORTE: (60, 170, 80), MURALLA: (120, 70, 40), EDIFICIO: (200, 120, 90), INDUSTRIAL: (130, 130, 140),
         PATIO: (185, 185, 185), LINEA: (240, 240, 240), CEMENTERIO: (100, 130, 90), BICI: (160, 60, 60),
         ESCALONES: (160, 150, 140), MATORRAL: (100, 140, 70), ROCA: (140, 140, 140), PISTA: (180, 90, 60)}
COLOR.update({LINEA_CONT: (240, 240, 240), BORDILLO: (120, 120, 118), 24: (250, 250, 250)})
paleta = np.zeros((256, 3), np.uint8)
for k, c in COLOR.items():
    paleta[k] = c
amax = max(1, int(ALT.max()))


def pintar_vista(zs, xs):
    img = paleta[suelo[zs, xs]].astype(np.float32)
    img *= np.clip(0.55 + ALT[zs, xs].astype(np.float32) / amax * 0.6, 0, 1.2)[..., None]
    ed = hay[zs, xs][..., None]
    tono = np.clip(alto[zs, xs] / 40.0, 0, 1)[..., None]
    img = np.where(ed, np.array([235, 210, 190]) * (1 - tono) + np.array([120, 70, 60]) * tono, img)
    img = np.where(borde[zs, xs][..., None] & ed, img * 0.6, img)
    img[puente_m[zs, xs] != 0] = (90, 90, 95)
    o = obj[zs, xs] & 15
    img[o == CARRIL] = (20, 20, 20)
    img[o == FAROLA] = (255, 230, 0)
    img[o == PUERTA] = (255, 0, 255)
    img[(o == GUARDARRAIL) | (o == VALLA) | (o == MURO)] = (200, 30, 30)
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


pintar_vista(slice(0, AL, 4), slice(0, AN, 4)).save(VISTA)
cx, cz = -X0, -Z0
pintar_vista(slice(max(0, cz - 450), cz + 450), slice(max(0, cx - 600), cx + 600)).save(VISTA.replace(".png", "_casco.png"))
ex, ez = a_bloque(-4.6795, 40.6615)  # Las Hervencias (Nissan y Mercadona)
ex, ez = int(ex - X0), int(ez - Z0)
pintar_vista(slice(max(0, ez - 450), ez + 450), slice(max(0, ex - 600), ex + 600)).save(VISTA.replace(".png", "_hervencias.png"))
print("Vista previa guardada", flush=True)
