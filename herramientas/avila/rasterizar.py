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
FAROLA, ARBOL, BANCO, PUERTA, ESCALERA, ARCO = 1, 2, 3, 4, 5, 6
GRANITO, LADRILLO, GOTELE, HORMIGON, TERRACOTA, CRISTAL, INDUS, CALENA, MADERA = range(9)
PLANO, TEJA = 0, 1

suelo = np.full((AL, AN), CAMPO, np.uint8)
ids = np.zeros((AL, AN), np.int32)
obj = np.zeros((AL, AN), np.uint8)
vial = np.zeros((AL, AN), bool)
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
    return (capa is not None and capa < 0) or t.get("tunnel") in ("yes", "culvert") or t.get("location") == "underground"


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
            and not bajo_tierra(t):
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
    if el["type"] != "way" or h not in ANCHO or not el.get("geometry") or bajo_tierra(t) or t.get("area") == "yes":
        continue
    vias.append((el, h, t))

for el, h, t in vias:  # aceras
    if h in CON_ACERA and t.get("sidewalk") not in ("no", "none") and not en_casco(el):
        w = num(t.get("width")) or ANCHO[h]
        m = mascara_linea(puntos(el["geometry"]), w + 4)
        pintar(suelo, m, ACERA)
        pintar(vial, m, True)

for el, h, t in vias:  # calzadas y caminos
    w = num(t.get("width")) or ANCHO[h]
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

for el, h, t in vias:  # línea discontinua central
    if h in CON_LINEA and t.get("oneway") not in ("yes", "1", "-1") and (num(t.get("lanes")) or 2) >= 2:
        pintar(suelo, mascara_linea(puntos(el["geometry"]), 1), LINEA, solo=(suelo == CALLE))
print("Calles pintadas:", len(vias), flush=True)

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
    mat, estilo, nave = material_de(t, b, casco, a, azar(el["type"], el["id"]))
    bid = len(p_alto)
    p_alto.append(a)
    p_mat.append(mat | (estilo << 4) | (int(nave) << 6))
    p_padre.append(bid)
    pintar(ids, m, bid)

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
    bid = len(p_alto)
    p_alto.append(alto_de(t, "yes", False))
    p_mat.append(p_mat[padre])
    p_padre.append(padre)
    pintar(ids, m, bid, solo=(ids > 0))
print("Edificios: %d (+%d partes)" % (len(edificios), len(partes)), flush=True)

p_alto = np.array(p_alto, np.int32)
p_mat = np.array(p_mat, np.int32)
p_padre = np.array(p_padre, np.int32)
hay = ids > 0
suelo[hay] = EDIFICIO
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
ALT = np.clip(np.round(elev - emin), 0, 255).astype(np.uint8)
print("Relieve: %.0f m (y=62) a %.0f m" % (emin, emin + int(ALT.max())), flush=True)


def vecino(a, d, relleno=0):
    dz, dx = ((-1, 0), (0, 1), (1, 0), (0, -1))[d]
    out = np.full_like(a, relleno)
    zs = slice(max(0, -dz), a.shape[0] - max(0, dz))
    zd = slice(max(0, dz), a.shape[0] - max(0, -dz))
    xs = slice(max(0, -dx), a.shape[1] - max(0, dx))
    xd = slice(max(0, dx), a.shape[1] - max(0, -dx))
    out[zs, xs] = a[zd, xd]
    return out


borde = np.zeros((AL, AN), bool)
for d in range(4):
    borde |= hay & (vecino(ids, d, -1) != ids)
    borde |= es_m & (vecino(suelo, d, 255) != MURALLA)
mat |= (borde.astype(np.int32) << 7)

estilo_teja = hay & (((mat >> 4) & 3) == TEJA)
dist = ndimage.distance_transform_cdt(hay & ~borde, metric="chessboard")
tejado = np.where(estilo_teja, np.minimum((dist + 1) // 2, 4), 0).astype(np.uint8)
del dist

# ---------------------------------------------------------------- puertas y escaleras
CALLEJERO = np.isin(suelo, [ACERA, EMPEDRADO, PLAZA, CALLE, PATIO, APARC, CAMPO, PARQUE, TIERRA, ESCALONES, LINEA, BICI])
PREFERIDO = np.isin(suelo, [ACERA, EMPEDRADO, PLAZA])
objetos = ndimage.find_objects(ids)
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

# ---------------------------------------------------------------- farolas, árboles y bancos
def poner(x, z, o, validos):
    i, j = int(z), int(x)
    if 0 <= i < AL and 0 <= j < AN and obj[i, j] == 0 and suelo[i, j] in validos:
        obj[i, j] = o
        return True
    return False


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

# ---------------------------------------------------------------- escritura
os.makedirs(SALIDA, exist_ok=True)
for f in os.listdir(SALIDA):
    if f.startswith("t_") and f.endswith(".bin"):
        os.remove(os.path.join(SALIDA, f))
alto8 = np.clip(alto, 0, 255).astype(np.uint8)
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
            (delta & 255).astype(np.uint8), suelo[zs, xs], alto8[zs, xs], mat8[zs, xs], tejado[zs, xs], obj[zs, xs]))
        datos = gzip.compress(cuerpo, 9)
        total += len(datos)
        with open(os.path.join(SALIDA, "t_%d_%d.bin" % (X0 // TESELA + tj, Z0 // TESELA + ti)), "wb") as f:
            f.write(datos)
with open(os.path.join(SALIDA, "info.txt"), "w") as f:
    f.write("%d %d %d %d %d\n" % (X0, Z0, AN, AL, int(round(emin))))
print("Teselas: %d · %.1f MB" % ((AL // TESELA) * (AN // TESELA), total / 1e6), flush=True)

# ---------------------------------------------------------------- vista previa
COLOR = {CAMPO: (122, 160, 80), CALLE: (60, 60, 64), ACERA: (170, 170, 165), EMPEDRADO: (150, 140, 125),
         PLAZA: (190, 180, 160), PARQUE: (80, 150, 60), AGUA: (50, 110, 200), BOSQUE: (40, 100, 40),
         CULTIVO: (190, 170, 90), VIA: (110, 100, 90), APARC: (90, 90, 100), TIERRA: (150, 120, 80),
         DEPORTE: (60, 170, 80), MURALLA: (120, 70, 40), EDIFICIO: (200, 120, 90), INDUSTRIAL: (130, 130, 140),
         PATIO: (185, 185, 185), LINEA: (240, 240, 240), CEMENTERIO: (100, 130, 90), BICI: (160, 60, 60),
         ESCALONES: (160, 150, 140), MATORRAL: (100, 140, 70), ROCA: (140, 140, 140), PISTA: (180, 90, 60)}
paleta = np.zeros((256, 3), np.uint8)
for k, c in COLOR.items():
    paleta[k] = c
img = paleta[suelo].astype(np.float32)
sombra = np.clip(0.55 + ALT.astype(np.float32) / max(1, ALT.max()) * 0.6, 0, 1.2)[..., None]
img *= sombra
ed = hay[..., None]
tono = np.clip(alto / 40.0, 0, 1)[..., None]
img = np.where(ed, np.array([235, 210, 190]) * (1 - tono) + np.array([120, 70, 60]) * tono, img)
img = np.where(borde[..., None] & ed, img * 0.6, img)
img[(obj & 15) == FAROLA] = (255, 230, 0)
img[(obj & 15) == PUERTA] = (255, 0, 255)
img = np.clip(img, 0, 255).astype(np.uint8)
Image.fromarray(img).resize((AN // 2, AL // 2), Image.BILINEAR).save(VISTA)
# recorte del casco histórico a escala real
cx, cz = -X0, -Z0
Image.fromarray(img[max(0, cz - 450):cz + 450, max(0, cx - 600):cx + 600]).save(VISTA.replace(".png", "_casco.png"))
print("Vista previa guardada", flush=True)
