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


def osm():
    datos = urllib.parse.urlencode({"data": CONSULTA}).encode()
    for intento in range(3):
        for url in SERVIDORES:
            try:
                print("Overpass:", url, flush=True)
                req = urllib.request.Request(url, data=datos, headers=UA)
                with urllib.request.urlopen(req, timeout=700) as r:
                    cuerpo = r.read()
                j = json.loads(cuerpo)
                if len(j.get("elements", [])) < 1000:
                    raise RuntimeError("respuesta demasiado pequeña: %d elementos" % len(j.get("elements", [])))
                with open(os.path.join(SALIDA, "osm.json"), "wb") as f:
                    f.write(cuerpo)
                print("OSM: %d elementos, %.1f MB" % (len(j["elements"]), len(cuerpo) / 1e6), flush=True)
                return
            except Exception as ex:  # noqa: BLE001
                print("  falló:", ex, flush=True)
        time.sleep(30)
    raise SystemExit("No se pudo descargar OpenStreetMap")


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
