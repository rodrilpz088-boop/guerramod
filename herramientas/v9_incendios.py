#!/usr/bin/env python3
"""Recursos de la ampliación de incendios: huevos de bomberos, teléfonos de helicóptero y avión de retardante,
manguera y bidón de retardante, manta ignífuga, rociador, pulsador de alarma, materiales ignífugos y camión de bomberos.
python3 herramientas/v9_incendios.py  (después de v8_invierno_policia.py)
"""
import colorsys
import json
import os

import numpy as np
from PIL import Image, ImageDraw

import v7_ciudad as V

MOD = V.MOD
A, D, DMC, TB, TI = V.A, V.D, V.DMC, V.TB, V.TI
G, mc = V.G, V.mc
escribir, guardar, nombre = V.escribir, V.guardar, V.nombre
TE = os.path.join(A, "textures", "entity")
R = np.random.default_rng(9009)
N = 32
V.lang_es.clear()
V.lang_en.clear()
BOTIN = []
fuente = V.fuente


def botin(n):
    BOTIN.append(n)
    V.botin(n)


def icono(n, dibujar, es, en, mano=False):
    ic = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dibujar(ImageDraw.Draw(ic))
    guardar(ic, TI, n)
    escribir(os.path.join(A, "models", "item", n + ".json"),
             {"parent": "minecraft:item/handheld" if mano else "minecraft:item/generated", "textures": {"layer0": G("item/" + n)}})
    nombre(f"item.{MOD}.{n}", es, en)


ROJO = (200, 30, 30, 255)
AMARILLO = (240, 200, 30, 255)

# =========================================================================== objetos


def d_huevo(fondo, puntos):
    def f(d):
        d.ellipse((3, 1, 12, 14), fill=fondo, outline=tuple(max(0, c - 60) for c in fondo[:3]) + (255,))
        for x, y in puntos:
            d.rectangle((x, y, x + 1, y + 1), fill=AMARILLO)
        d.line((4, 9, 11, 9), fill=(240, 240, 120, 255))
    return f


icono("huevo_bombero", d_huevo(ROJO, [(5, 4), (9, 6), (6, 11)]), "Huevo de bombero", "Firefighter Spawn Egg")
icono("huevo_dotacion_bomberos", d_huevo((150, 20, 20, 255), [(5, 3), (9, 4), (6, 6), (10, 11), (5, 12)]),
      "Huevo de dotación de bomberos (4)", "Fire Crew Spawn Egg (4)")


def d_tel(color, simbolo):
    def f(d):
        d.rounded_rectangle((4, 1, 11, 14), 2, fill=(30, 30, 34, 255), outline=(90, 90, 96, 255))
        d.rectangle((5, 3, 10, 9), fill=color)
        simbolo(d)
        d.rectangle((6, 11, 9, 12), fill=(120, 120, 126, 255))
    return f


icono("telefono_helicoptero", d_tel((60, 120, 200, 255), lambda d: (d.line((5, 5, 10, 5), fill=(255, 255, 255, 255)),
                                                                     d.rectangle((7, 6, 8, 8), fill=(255, 60, 40, 255)))),
      "Teléfono 112: helicóptero de extinción", "112 Phone: Firefighting Helicopter")
icono("telefono_retardante", d_tel((200, 40, 30, 255), lambda d: (d.line((5, 6, 10, 6), fill=(255, 255, 255, 255)),
                                                                    d.line((7, 4, 7, 8), fill=(255, 255, 255, 255)))),
      "Teléfono 112: avión de retardante", "112 Phone: Retardant Air Tanker")


def d_mang_ret(d):
    d.line((2, 13, 9, 6), fill=(200, 40, 30, 255), width=2)
    d.line((9, 6, 13, 2), fill=(150, 150, 156, 255), width=2)
    d.point((14, 1), fill=(240, 80, 60, 255))
    d.arc((1, 8, 8, 15), 90, 270, fill=(200, 40, 30, 255))


icono("manguera_retardante", d_mang_ret, "Manguera de retardante", "Retardant Hose", True)


def d_bidon(d):
    d.rounded_rectangle((3, 3, 12, 14), 1, fill=(200, 40, 30, 255), outline=(120, 20, 15, 255))
    d.rectangle((9, 1, 11, 3), fill=(60, 60, 60, 255))
    d.rectangle((4, 7, 11, 10), fill=(250, 250, 250, 255))
    d.point((7, 8), fill=(200, 40, 30, 255))


icono("bidon_retardante", d_bidon, "Bidón de retardante", "Retardant Canister")


def d_manta(d):
    d.rectangle((2, 3, 13, 13), fill=(230, 40, 40, 255), outline=(140, 20, 20, 255))
    d.rectangle((4, 6, 11, 10), fill=(250, 250, 250, 255))
    d.line((5, 8, 10, 8), fill=(230, 40, 40, 255))


icono("manta_ignifuga", d_manta, "Manta ignífuga", "Fire Blanket")

# =========================================================================== texturas de los aviones
# avión de retardante: el hidroavión amarillo pintado de rojo y blanco
h = Image.open(os.path.join(TE, "hidroavion.png")).convert("RGBA")
a = np.array(h).astype(float)
rgb = a[..., :3] / 255
out = a.copy()
for y in range(a.shape[0]):
    for x in range(a.shape[1]):
        r, g, b = rgb[y, x]
        hh, ll, ss = colorsys.rgb_to_hls(r, g, b)
        if ss > 0.35 and 0.08 < hh < 0.2:  # amarillo -> rojo
            r2, g2, b2 = colorsys.hls_to_rgb(0.0, ll * 0.9, min(1, ss * 1.05))
            out[y, x, :3] = (r2 * 255, g2 * 255, b2 * 255)
guardar(V.img(out), TE, "avion_retardante")

# helicóptero (textura 256×128 para el modelo de cajas)
im = Image.new("RGBA", (256, 128), (200, 28, 28, 255))
a = np.array(im).astype(float)
a[..., :3] += R.normal(0, 4, (128, 256, 1))
im = V.img(a)
d = ImageDraw.Draw(im)
d.rectangle((0, 0, 255, 127), outline=(120, 16, 16, 255))
d.rectangle((0, 14, 56, 18), fill=(250, 250, 250, 255))       # franja blanca de la cabina
d.rectangle((28, 0, 46, 10), fill=(40, 60, 80, 255))          # cristales (techo/lado de la cabina)
d.rectangle((56, 0, 80, 11), fill=(40, 60, 80, 255))          # morro acristalado
d.rectangle((0, 28, 32, 41), fill=(60, 60, 66, 255))          # motor
d.rectangle((0, 42, 60, 68), fill=(200, 28, 28, 255))
d.rectangle((0, 50, 60, 52), fill=(250, 250, 250, 255))       # cola
d.rectangle((0, 70, 140, 76), fill=(40, 40, 44, 255))         # palas del rotor
d.rectangle((56, 26, 66, 38), fill=(40, 40, 44, 255))         # rotor de cola / patines
d.rectangle((56, 30, 104, 52), fill=(50, 50, 54, 255))
d.rectangle((80, 0, 112, 16), fill=(230, 120, 20, 255))       # helibalde naranja
d.rectangle((80, 40, 84, 100), fill=(30, 30, 30, 255))        # cable
guardar(im, TE, "helicoptero_extincion")
nombre(f"entity.{MOD}.helicoptero_extincion", "Helicóptero de extinción", "Firefighting Helicopter")
nombre(f"entity.{MOD}.avion_retardante", "Avión de retardante", "Retardant Air Tanker")

# =========================================================================== bloques
# retardante (capa roja)
a = V.arr(V.ruido((196, 40, 30), 14))
for _ in range(60):
    x, y = R.integers(0, N, 2)
    a[y, x, :3] = (230, 90, 70)
guardar(V.img(a), TB, "retardante")
escribir(os.path.join(A, "models", "block", "retardante.json"), {"parent": "minecraft:block/carpet", "textures": {"wool": G("block/retardante")}})
escribir(os.path.join(A, "blockstates", "retardante.json"), {"variants": {"": {"model": G("block/retardante")}}})
nombre(f"block.{MOD}.retardante", "Retardante", "Fire Retardant")

# aspersor perimetral (de suelo)
guardar(V.cepillado((60, 62, 68), 4, sem=91), TB, "aspersor_perimetral")
caras = lambda t: {f: {"texture": t} for f in ("north", "south", "east", "west", "up", "down")}
for estado, alto in (("off", 3), ("on", 8)):
    els = [{"from": [5, 0, 5], "to": [11, 3, 11], "faces": caras("#m")},
           {"from": [7, 3, 7], "to": [9, alto, 9], "faces": caras("#c")},
           {"from": [6.5, alto, 6.5], "to": [9.5, alto + 1, 9.5], "faces": caras("#c")}]
    if estado == "on":
        els.append({"from": [9.5, alto, 7.5], "to": [13, alto + 1, 8.5], "faces": caras("#c")})
    escribir(os.path.join(A, "models", "block", f"aspersor_perimetral_{estado}.json"), {
        "parent": "minecraft:block/block", "textures": {"m": G("block/aspersor_perimetral"), "c": G("block/mat_cromo"),
                                                       "particle": G("block/aspersor_perimetral")}, "elements": els})
escribir(os.path.join(A, "blockstates", "aspersor_perimetral.json"), {"variants": {
    "powered=false": {"model": G("block/aspersor_perimetral_off")}, "powered=true": {"model": G("block/aspersor_perimetral_on")}}})
escribir(os.path.join(A, "models", "item", "aspersor_perimetral.json"), {"parent": G("block/aspersor_perimetral_on")})
nombre(f"block.{MOD}.aspersor_perimetral", "Aspersor perimetral antiincendios (protege la casa, radio 10)", "Perimeter Fire Sprinkler")
botin("aspersor_perimetral")
V.receta("aspersor_perimetral", [" N ", "IBI", "IRI"], {"I": mc("iron_ingot"), "N": mc("iron_nugget"), "B": mc("water_bucket"), "R": mc("redstone")}, 2)

# pulsador de alarma
im = Image.new("RGBA", (64, 64), (210, 30, 30, 255))
d = ImageDraw.Draw(im)
d.rectangle((0, 0, 63, 63), outline=(130, 15, 15, 255), width=3)
d.rectangle((14, 14, 49, 49), fill=(240, 240, 240, 255), outline=(150, 150, 150, 255))
d.rectangle((26, 26, 37, 37), fill=(200, 30, 30, 255))
d.line((14, 14, 49, 49), fill=(180, 180, 180, 255))
d.text((32, 57), "PULSE", font=fuente(8), fill=(255, 255, 255, 255), anchor="mm")
guardar(im, TB, "pulsador_alarma")
V.placa("pulsador_alarma", "Pulsador de alarma de incendio", "Fire Alarm Call Point", G("block/pulsador_alarma"), G("block/mat_rojo"),
        4, 4, 12, 12, 2)
botin("pulsador_alarma")
V.receta("pulsador_alarma", ["RGR", "RBR"], {"R": mc("red_dye"), "G": mc("glass_pane"), "B": mc("stone_button")})

# materiales ignífugos
a = V.arr(V.ruido((206, 168, 104), 8))
for y in range(0, N, 8):
    a[y, :, :3] = (150, 140, 128)
    off = 0 if (y // 8) % 2 == 0 else 8
    for x in range(off, N, 16):
        a[y:y + 8, x, :3] = (150, 140, 128)
guardar(V.img(a), TB, "ladrillo_refractario")
V.bloque_simple("ladrillo_refractario", "Ladrillo refractario (no arde)", "Firebrick (fireproof)")
botin("ladrillo_refractario")
V.receta("ladrillo_refractario", ["BC", "CB"], {"B": mc("brick"), "C": mc("clay_ball")}, 4)

a = V.arr(V.ruido((236, 190, 196), 3))
a[:, 0, :3] = (200, 160, 166)
a[0, :, :3] = (200, 160, 166)
im = V.img(a)
d = ImageDraw.Draw(im)
d.text((16, 16), "RF", font=fuente(8), fill=(200, 60, 70, 255), anchor="mm")
guardar(im, TB, "panel_ignifugo")
V.bloque_simple("panel_ignifugo", "Placa de yeso ignífuga (pladur RF)", "Fire-rated Plasterboard")
botin("panel_ignifugo")
V.receta("panel_ignifugo", ["PDP", "PDP"], {"P": mc("paper"), "D": mc("bone_meal")}, 6)

a = V.arr(V.ruido((214, 186, 96), 18))
for _ in range(220):
    x, y = R.integers(0, N, 2)
    a[y, x:x + 3, :3] = (236, 210, 120)
guardar(V.img(a), TB, "lana_roca")
V.bloque_simple("lana_roca", "Lana de roca (aislante ignífugo)", "Rock Wool (fireproof insulation)")
botin("lana_roca")
V.receta("lana_roca", ["SBS", "BSB", "SBS"], {"S": mc("string"), "B": mc("basalt")}, 6)

a = V.arr(V.ruido((176, 132, 84), 6))
for y in range(0, N, 8):
    a[y, :, :3] = (120, 86, 52)
a[..., 1] *= 1.02
im = V.img(a)
d = ImageDraw.Draw(im)
d.rectangle((24, 2, 30, 6), fill=(60, 140, 60, 255))
guardar(im, TB, "madera_ignifugada")
V.bloque_simple("madera_ignifugada", "Madera ignifugada (tratada, no arde)", "Fire-treated Wood")
botin("madera_ignifugada")
V.sin_forma("madera_ignifugada", ["#minecraft:planks", "#minecraft:planks", mc("clay_ball")], 2)

im = Image.new("RGBA", (N, N), (200, 220, 230, 70))
d = ImageDraw.Draw(im)
d.rectangle((0, 0, 31, 31), outline=(120, 124, 130, 255), width=2)
for k in range(4, 32, 8):
    d.line((k, 2, k, 29), fill=(160, 170, 176, 110))
    d.line((2, k, 29, k), fill=(160, 170, 176, 110))
d.line((5, 5, 12, 12), fill=(255, 255, 255, 140))
guardar(im, TB, "cristal_ignifugo")
V.bloque_simple("cristal_ignifugo", "Cristal ignífugo (armado)", "Fire-rated Wired Glass",
                {"parent": "minecraft:block/cube_all", "render_type": "minecraft:translucent", "textures": {"all": G("block/cristal_ignifugo")}})
botin("cristal_ignifugo")
V.receta("cristal_ignifugo", ["GIG", "IGI", "GIG"], {"G": mc("glass"), "I": mc("iron_bars")}, 5)


# camión de bomberos (3 de largo, escalera encima)
def lado_camion():
    w, h = 480, 200
    im = Image.new("RGBA", (w, h), (196, 24, 24, 255))
    d = ImageDraw.Draw(im)
    d.rectangle((0, 120, w, 130), fill=(250, 250, 250, 255))
    d.rectangle((0, 130, w, 136), fill=(240, 200, 30, 255))
    d.rectangle((10, 20, 120, 80), fill=(30, 40, 52, 255))      # cabina
    for x0 in range(150, 460, 80):                              # persianas de las taquillas
        d.rectangle((x0, 20, x0 + 70, 115), fill=(180, 184, 190, 255), outline=(120, 120, 126, 255))
        for y in range(24, 112, 6):
            d.line((x0 + 3, y, x0 + 67, y), fill=(150, 154, 160, 255))
    d.text((300, 160), "BOMBEROS", font=fuente(30), fill=(255, 255, 255, 255), anchor="mm")
    for cx in (70, 330, 420):
        d.ellipse((cx - 30, h - 46, cx + 30, h + 14), fill=(16, 16, 18, 255))
        d.ellipse((cx - 14, h - 30, cx + 14, h - 2), fill=(170, 170, 176, 255))
    return im.resize((256, 256), Image.LANCZOS)


def frente_camion(trasera=False):
    w, h = 200, 200
    im = Image.new("RGBA", (w, h), (196, 24, 24, 255))
    d = ImageDraw.Draw(im)
    if not trasera:
        d.rectangle((14, 14, w - 14, 80), fill=(30, 40, 52, 255))
        d.text((w / 2, 100), "BOMBEROS", font=fuente(20), fill=(255, 255, 255, 255), anchor="mm")
        for cx in (30, w - 30):
            d.ellipse((cx - 12, 130, cx + 12, 154), fill=(255, 250, 220, 255))
        d.rectangle((60, 160, w - 60, 186), fill=(170, 170, 176, 255))
    else:
        d.rectangle((20, 20, w - 20, 150), fill=(180, 184, 190, 255))
        for y in range(26, 146, 7):
            d.line((24, y, w - 24, y), fill=(150, 154, 160, 255))
        for cx in (24, w - 24):
            d.rectangle((cx - 12, 160, cx + 12, 180), fill=(220, 30, 30, 255))
    return im.resize((128, 128), Image.LANCZOS)


guardar(lado_camion(), TB, "camion_bomberos_lado")
guardar(frente_camion(), TB, "camion_bomberos_frente")
guardar(frente_camion(True), TB, "camion_bomberos_trasera")
guardar(V.ruido((196, 24, 24), 4), TB, "camion_bomberos_techo")
escalera = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
d = ImageDraw.Draw(escalera)
d.rectangle((0, 2, 31, 4), fill=(200, 204, 210, 255))
d.rectangle((0, 27, 31, 29), fill=(200, 204, 210, 255))
for x in range(2, 32, 5):
    d.rectangle((x, 4, x + 1, 27), fill=(180, 184, 190, 255))
guardar(escalera, TB, "camion_bomberos_escalera")


def modelo_camion(encendido):
    els = [{"from": [-4, 3, -14], "to": [20, 22, 30], "faces": {
        "east": {"texture": "#lado"}, "west": {"texture": "#lado"}, "north": {"texture": "#frente"}, "south": {"texture": "#trasera"},
        "up": {"texture": "#techo"}, "down": {"texture": "#bajos"}}},
        {"from": [0, 22, -6], "to": [16, 23.5, 30], "faces": {"up": {"texture": "#escalera"}, "down": {"texture": "#escalera"},
                                                              "north": {"texture": "#bajos"}, "south": {"texture": "#bajos"},
                                                              "east": {"texture": "#bajos"}, "west": {"texture": "#bajos"}}},
        {"from": [1, 22, -13], "to": [15, 24, -10], "shade": False, "faces": {f: {"texture": "#luz"} for f in ("north", "south", "east", "west", "up")}}]
    for x0, z0 in ((-4.5, -10), (16.5, -10), (-4.5, 16), (16.5, 16), (-4.5, 23), (16.5, 23)):
        els.append({"from": [x0, 0, z0], "to": [x0 + 4, 6, z0 + 6], "faces": caras("#rueda")})
    return {"parent": "minecraft:block/block", "ambientocclusion": False,
            "textures": {"lado": G("block/camion_bomberos_lado"), "frente": G("block/camion_bomberos_frente"),
                         "trasera": G("block/camion_bomberos_trasera"), "techo": G("block/camion_bomberos_techo"),
                         "escalera": G("block/camion_bomberos_escalera"), "bajos": G("block/metro_bajos"), "rueda": G("block/mat_metal_negro"),
                         "luz": G("block/barra_luces_on" if encendido else "block/barra_luces_off"), "particle": G("block/camion_bomberos_lado")},
            "elements": els}


escribir(os.path.join(A, "models", "block", "camion_bomberos.json"), modelo_camion(False))
escribir(os.path.join(A, "models", "block", "camion_bomberos_on.json"), modelo_camion(True))
V.estados_facing("camion_bomberos", extra={"lit=false": G("block/camion_bomberos"), "lit=true": G("block/camion_bomberos_on")})
escribir(os.path.join(A, "models", "item", "camion_bomberos.json"), {"parent": G("block/camion_bomberos"), "display": {
    "gui": {"rotation": [30, 225, 0], "scale": [0.28, 0.28, 0.28]}, "ground": {"translation": [0, 3, 0], "scale": [0.15, 0.15, 0.15]},
    "fixed": {"scale": [0.3, 0.3, 0.3]}, "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.2, 0.2, 0.2]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.2, 0.2, 0.2]}, "firstperson_lefthand": {"rotation": [0, 225, 0], "scale": [0.2, 0.2, 0.2]}}})
nombre(f"block.{MOD}.camion_bomberos", "Camión de bomberos (3 de largo; clic: luces y sirena)", "Fire Engine (3 long)")
botin("camion_bomberos")
V.receta("camion_bomberos", [" L ", "RWR", "IBI"], {"L": G("luz_emergencia"), "R": mc("red_concrete"), "W": mc("water_bucket"),
                                                     "I": mc("iron_block"), "B": mc("ladder")})

# recetas de los objetos
V.receta("huevo_bombero", [" R ", "RER", " B "], {"R": mc("red_dye"), "E": mc("egg"), "B": mc("water_bucket")})
V.receta("huevo_dotacion_bomberos", ["HH", "HH"], {"H": G("huevo_bombero")})
V.receta("telefono_helicoptero", ["IGI", "IRI", "IFI"], {"I": mc("iron_ingot"), "G": mc("glass_pane"), "R": mc("redstone"), "F": mc("feather")})
V.receta("telefono_retardante", ["IGI", "IRI", "IDI"], {"I": mc("iron_ingot"), "G": mc("glass_pane"), "R": mc("redstone"), "D": mc("red_dye")})
V.receta("manguera_retardante", ["  N", " K ", "KR "], {"N": mc("iron_nugget"), "K": mc("dried_kelp"), "R": mc("red_dye")})
V.receta("bidon_retardante", ["I I", "RBR", "III"], {"I": mc("iron_ingot"), "R": mc("red_dye"), "B": mc("bone_meal")}, 2)
V.receta("manta_ignifuga", ["WWW", "WRW", "WWW"], {"W": mc("white_wool"), "R": mc("red_dye")})

# etiqueta de bloques ignífugos (el fuego no los prende)
escribir(os.path.join(D, "tags", "blocks", "ignifugos.json"), {"replace": False, "values": [
    G("ladrillo_refractario"), G("panel_ignifugo"), G("lana_roca"), G("madera_ignifugada"), G("cristal_ignifugo"), G("puerta_cortafuegos"),
    mc("bricks"), mc("stone"), mc("cobblestone"), mc("stone_bricks"), mc("deepslate_bricks"), mc("iron_door"), mc("glass")]})

V.tag(DMC, "mineable/pickaxe", [G(n) for n in BOTIN])
firmas = {}
for f in os.listdir(os.path.join(D, "recipes")):
    r = json.load(open(os.path.join(D, "recipes", f), encoding="utf-8"))
    if r["type"] == "minecraft:crafting_shapeless":
        k = ("sl", tuple(sorted(json.dumps(i, sort_keys=True) for i in r["ingredients"])))
    elif r["type"] == "minecraft:crafting_shaped":
        k = ("sh", tuple(r["pattern"]), tuple(sorted((c, json.dumps(v, sort_keys=True)) for c, v in r["key"].items())))
    else:
        continue
    firmas.setdefault(k, []).append(f)
repes = [v for v in firmas.values() if len(v) > 1]
if repes:
    raise SystemExit("Recetas repetidas: " + "; ".join(" = ".join(v) for v in repes))
for archivo, nombres in (("es_es.json", V.lang_es), ("en_us.json", V.lang_en)):
    ruta = os.path.join(A, "lang", archivo)
    actual = json.load(open(ruta, encoding="utf-8"))
    actual.update(nombres)
    escribir(ruta, actual)
print(f"v9_incendios: {len(BOTIN)} bloques, {len(V.lang_es)} nombres")
