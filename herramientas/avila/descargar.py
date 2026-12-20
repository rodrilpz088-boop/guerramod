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
NODOS = (("natural", "tree"), ("highway", "street_lamp"), ("amenity", "bench"))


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
    try:
        osm_geofabrik()
    except Exception as ex:  # noqa: BLE001
        print("Geofabrik falló (%s); probando Overpass" % ex, flush=True)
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


if __name__ == "__main__":
    relieve()
    osm()
