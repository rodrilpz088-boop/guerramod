"""Descarga los datos reales de Ávila: OpenStreetMap (Overpass) y el relieve (teselas Terrarium de AWS).

Se ejecuta en GitHub Actions (allí hay internet). Uso: python descargar.py <carpeta_salida>
"""
import io
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from zona import S, W, N, E  # noqa: E402

SALIDA = sys.argv[1] if len(sys.argv) > 1 else "/tmp/avila"
os.makedirs(SALIDA, exist_ok=True)
UA = {"User-Agent": "guerramod-avila/1.0 (mod de Minecraft; github.com/rodrilpz088-boop/guerramod)"}

B = f"({S},{W},{N},{E})"
CONSULTA = f"""[out:json][timeout:600][maxsize:2000000000];
(
 way["building"]{B};
 relation["building"]{B};
 way["building:part"]{B};
 way["highway"]{B};
 way["area:highway"]{B};
 way["landuse"]{B};
 relation["landuse"]{B};
 way["leisure"]{B};
 relation["leisure"]{B};
 way["natural"]{B};
 relation["natural"]{B};
 way["waterway"]{B};
 relation["waterway"]{B};
 way["water"]{B};
 way["amenity"]{B};
 relation["amenity"]{B};
 way["railway"]{B};
 way["barrier"]{B};
 way["historic"]{B};
 relation["historic"]{B};
 way["man_made"]{B};
 way["place"]{B};
 node["natural"="tree"]{B};
 node["highway"="street_lamp"]{B};
 node["amenity"="bench"]{B};
 node["highway"~"crossing|traffic_signals|bus_stop"]{B};
);
out geom;"""

SERVIDORES = [
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
    "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
]


CLAVES_AREA = ("building", "building:part", "highway", "area:highway", "landuse", "leisure", "natural", "waterway", "water",
               "amenity", "railway", "barrier", "historic", "man_made", "place")
NODOS = (("natural", "tree"), ("highway", "street_lamp"), ("amenity", "bench"), ("highway", "crossing"),
         ("highway", "traffic_signals"), ("highway", "bus_stop"), ("amenity", "fountain"))


def dentro(lon, lat):
    return W <= lon <= E and S <= lat <= N


def osm_geofabrik():
    """Extracto oficial de OpenStreetMap de Castilla y León (Geofabrik), recortado a la zona de Ávila con pyosmium."""
    import osmium
    pbf = os.path.join(SALIDA, "cyl.osm.pbf")
    url = "https://download.geofabrik.de/europe/spain/castilla-y-leon-latest.osm.pbf"
    print("Descargando", url, flush=True)
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=900) as r, open(pbf, "wb") as f:
        while True:
            b = r.read(1 << 20)
            if not b:
                break
            f.write(b)
    print("PBF: %.0f MB" % (os.path.getsize(pbf) / 1e6), flush=True)

    def util(tags):
        return any(k in tags for k in CLAVES_AREA)

    class Relaciones(osmium.SimpleHandler):
        def __init__(self):
            super().__init__()
            self.rel = {}
            self.miembros = set()

        def relation(self, r):
            t = {k: v for k, v in r.tags}
            if t.get("type") in ("multipolygon", "boundary") and util(t) and "boundary" not in t:
                ms = [(m.ref, m.role) for m in r.members if m.type == "w"]
                if ms:
                    self.rel[r.id] = (t, ms)
                    self.miembros.update(ref for ref, _ in ms)

    rh = Relaciones()
    rh.apply_file(pbf)
    print("Relaciones candidatas:", len(rh.rel), flush=True)

    class Vias(osmium.SimpleHandler):
        def __init__(self):
            super().__init__()
            self.elementos = []
            self.geom = {}

        def node(self, n):
            if not n.location.valid() or not dentro(n.location.lon, n.location.lat):
                return
            t = {k: v for k, v in n.tags}
            if any(t.get(k) == v for k, v in NODOS):
                self.elementos.append({"type": "node", "id": n.id, "lat": n.location.lat, "lon": n.location.lon, "tags": t})

        def way(self, w):
            t = {k: v for k, v in w.tags}
            miembro = w.id in rh.miembros
            if not (util(t) or miembro):
                return
            g = [{"lat": nd.location.lat, "lon": nd.location.lon} for nd in w.nodes if nd.location.valid()]
            if not g or not any(dentro(p["lon"], p["lat"]) for p in g):
                return
            if miembro:
                self.geom[w.id] = g
            if util(t):
                self.elementos.append({"type": "way", "id": w.id, "tags": t, "geometry": g})

    vh = Vias()
    vh.apply_file(pbf, locations=True)
    for rid, (t, ms) in rh.rel.items():
        miembros = [{"type": "way", "ref": ref, "role": rol, "geometry": vh.geom[ref]} for ref, rol in ms if ref in vh.geom]
        if miembros:
            vh.elementos.append({"type": "relation", "id": rid, "tags": t, "members": miembros})
    if len(vh.elementos) < 1000:
        raise RuntimeError("muy pocos elementos: %d" % len(vh.elementos))
    with open(os.path.join(SALIDA, "osm.json"), "w", encoding="utf-8") as f:
        json.dump({"elements": vh.elementos}, f)
    os.remove(pbf)
    print("OSM (Geofabrik): %d elementos" % len(vh.elementos), flush=True)


def osm_overpass():
    """Respaldo: Overpass, troceando la zona en 4x4 consultas pequeñas."""
    vistos = {}
    pasos = 4
    for i in range(pasos):
        for j in range(pasos):
            s, n = S + (N - S) * i / pasos, S + (N - S) * (i + 1) / pasos
            w, e = W + (E - W) * j / pasos, W + (E - W) * (j + 1) / pasos
            q = CONSULTA.replace(f"({S},{W},{N},{E})", f"({s},{w},{n},{e})").replace("[timeout:600][maxsize:2000000000]", "[timeout:180]")
            datos = urllib.parse.urlencode({"data": q}).encode()
            hecho = False
            for intento in range(6):
                url = SERVIDORES[intento % len(SERVIDORES)]
                try:
                    with urllib.request.urlopen(urllib.request.Request(url, data=datos, headers=UA), timeout=240) as r:
                        j_ = json.loads(r.read())
                    for el in j_.get("elements", []):
                        vistos[(el["type"], el["id"])] = el
                    hecho = True
                    print("  trozo %d,%d: %d elementos" % (i, j, len(j_.get("elements", []))), flush=True)
                    break
                except Exception as ex:  # noqa: BLE001
                    print("  trozo %d,%d falló en %s: %s" % (i, j, url, ex), flush=True)
                    time.sleep(15 * (intento + 1))
            if not hecho:
                raise SystemExit("No se pudo descargar OpenStreetMap")
            time.sleep(3)
    with open(os.path.join(SALIDA, "osm.json"), "w", encoding="utf-8") as f:
        json.dump({"elements": list(vistos.values())}, f)
    print("OSM (Overpass): %d elementos" % len(vistos), flush=True)


def osm():
    for intento in range(4):
        try:
            osm_geofabrik()
            return
        except Exception as ex:  # noqa: BLE001
            print("Geofabrik falló (%s), intento %d" % (ex, intento + 1), flush=True)
            time.sleep(30 * (intento + 1))
    osm_overpass()


def tesela(lon, lat, z):
    n = 2 ** z
    x = (lon + 180.0) / 360.0 * n
    r = math.radians(lat)
    y = (1.0 - math.log(math.tan(r) + 1.0 / math.cos(r)) / math.pi) / 2.0 * n
    return x, y


def relieve(z=15):
    from PIL import Image
    import numpy as np
    x0, y0 = tesela(W, N, z)
    x1, y1 = tesela(E, S, z)
    tx0, ty0, tx1, ty1 = int(x0), int(y0), int(x1), int(y1)
    ancho, alto = (tx1 - tx0 + 1) * 256, (ty1 - ty0 + 1) * 256
    mosaico = np.zeros((alto, ancho), dtype=np.float32)
    for tx in range(tx0, tx1 + 1):
        for ty in range(ty0, ty1 + 1):
            ok = False
            for base in ("https://s3.amazonaws.com/elevation-tiles-prod/terrarium",
                         "https://elevation-tiles-prod.s3.amazonaws.com/terrarium"):
                for _ in range(3):
                    try:
                        req = urllib.request.Request(f"{base}/{z}/{tx}/{ty}.png", headers=UA)
                        with urllib.request.urlopen(req, timeout=60) as r:
                            im = Image.open(io.BytesIO(r.read())).convert("RGB")
                        a = np.asarray(im).astype(np.float32)
                        h = a[:, :, 0] * 256.0 + a[:, :, 1] + a[:, :, 2] / 256.0 - 32768.0
                        mosaico[(ty - ty0) * 256:(ty - ty0 + 1) * 256, (tx - tx0) * 256:(tx - tx0 + 1) * 256] = h
                        ok = True
                        break
                    except Exception as ex:  # noqa: BLE001
                        print("  relieve", tx, ty, "falló:", ex, flush=True)
                        time.sleep(3)
                if ok:
                    break
            if not ok:
                raise SystemExit("No se pudo descargar el relieve")
    np.save(os.path.join(SALIDA, "relieve.npy"), mosaico)
    with open(os.path.join(SALIDA, "relieve.json"), "w") as f:
        json.dump({"z": z, "tx0": tx0, "ty0": ty0}, f)
    print("Relieve: %dx%d px, %.0f–%.0f m" % (ancho, alto, mosaico.min(), mosaico.max()), flush=True)


# ---------------------------------------------------------------- Catastro (edificios con sus plantas)
def catastro():
    """Edificios INSPIRE del Catastro de Ávila: huella exacta, plantas de cada parte, uso, viviendas y año."""
    import re
    import zipfile
    import xml.etree.ElementTree as ET
    from pyproj import Transformer
    atom = None
    for url in ("https://www.catastro.hacienda.gob.es/INSPIRE/buildings/05/ES.SDGC.bu.atom_05.xml",
                "http://www.catastro.hacienda.gob.es/INSPIRE/buildings/05/ES.SDGC.bu.atom_05.xml",
                "https://www.catastro.hacienda.gob.es/INSPIRE/buildings/05/ES.SDGC.BU.atom_05.xml"):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120) as r:
                atom = r.read().decode("utf-8", "replace")
            break
        except Exception as ex:  # noqa: BLE001
            print("  ATOM", url, "falló:", ex, flush=True)
    if not atom:
        time.sleep(30)
        with urllib.request.urlopen(urllib.request.Request(
                "https://www.catastro.hacienda.gob.es/INSPIRE/buildings/05/ES.SDGC.bu.atom_05.xml", headers=UA), timeout=120) as r:
            atom = r.read().decode("utf-8", "replace")
    enlaces = re.findall(r'href="([^"]+\.zip)"', atom)
    zipurl = next((u for u in enlaces if re.search(r"/\d{5}-AVILA/", u, re.I)), None)
    if not zipurl:
        raise RuntimeError("no encuentro Ávila en el ATOM: " + ", ".join(enlaces[:5]))
    print("Catastro:", zipurl, flush=True)
    ruta = os.path.join(SALIDA, "catastro.zip")
    with urllib.request.urlopen(urllib.request.Request(zipurl, headers=UA), timeout=600) as r, open(ruta, "wb") as f:
        f.write(r.read())
    tr = {}

    def a_ll(texto, srs):
        if srs not in tr:
            tr[srs] = Transformer.from_crs(srs, "EPSG:4326", always_xy=True)
        v = [float(x) for x in texto.split()]
        xs, ys = v[0::2], v[1::2]
        lon, lat = tr[srs].transform(xs, ys)
        return [[round(a, 7), round(b, 7)] for a, b in zip(lon, lat)]

    def srs_de(el):
        for e in el.iter():
            s = e.get("srsName")
            if s:
                m = re.search(r"(\d{4,5})$", s)
                if m:
                    return "EPSG:" + m.group(1)
        return "EPSG:25830"

    def texto(el, nombre):
        for e in el.iter():
            if e.tag.split("}")[-1] == nombre and e.text and e.text.strip():
                return e.text.strip()
        return None

    def anillos(el, srs):
        ext, inn = [], []
        for e in el.iter():
            t = e.tag.split("}")[-1]
            if t in ("exterior", "interior"):
                for q in e.iter():
                    if q.tag.split("}")[-1] == "posList" and q.text:
                        (ext if t == "exterior" else inn).append(a_ll(q.text, srs))
        return ext, inn

    def dentro_anillos(ext):
        return any(dentro(lon, lat) for r in ext for lon, lat in r[::4])

    datos = {"edificios": [], "partes": [], "otras": []}
    with zipfile.ZipFile(ruta) as z:
        for nombre in z.namelist():
            low = nombre.lower()
            if not low.endswith(".gml"):
                continue
            tipo = "partes" if "buildingpart" in low else "otras" if "otherconstruction" in low else "edificios" if "building" in low else None
            if not tipo:
                continue
            etiqueta = {"partes": "BuildingPart", "otras": "OtherConstruction", "edificios": "Building"}[tipo]
            with z.open(nombre) as f:
                for _, el in ET.iterparse(f, events=("end",)):
                    if el.tag.split("}")[-1] != etiqueta:
                        continue
                    srs = srs_de(el)
                    ext, inn = anillos(el, srs)
                    if ext and dentro_anillos(ext):
                        d = {"id": texto(el, "localId"), "ext": ext, "int": inn}
                        if tipo == "edificios":
                            d.update(uso=texto(el, "currentUse"), viv=texto(el, "numberOfDwellings"),
                                     anio=(texto(el, "beginning") or "")[:4], estado=texto(el, "conditionOfConstruction"))
                        elif tipo == "partes":
                            d.update(plantas=texto(el, "numberOfFloorsAboveGround"))
                        else:
                            d.update(tipo=texto(el, "constructionNature"))
                        datos[tipo].append(d)
                    el.clear()
    os.remove(ruta)
    with open(os.path.join(SALIDA, "catastro.json"), "w", encoding="utf-8") as f:
        json.dump(datos, f)
    print("Catastro: %d edificios, %d partes, %d otras construcciones" % (
        len(datos["edificios"]), len(datos["partes"]), len(datos["otras"])), flush=True)


if __name__ == "__main__":
    relieve()
    osm()
    try:
        catastro()
    except Exception as ex:  # noqa: BLE001
        print("Catastro no disponible (%s): se usan los edificios de OpenStreetMap" % ex, flush=True)
