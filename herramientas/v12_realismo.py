#!/usr/bin/env python3
"""Bloques para ciudades realistas: monocapas, ladrillo visto, mampostería, sillares, zócalo de granito, azotea,
chapa de nave, ventanas con persiana y de madera, escaparates, teja árabe en escalera y losas de acera y adoquín.
python3 herramientas/v12_realismo.py  (después de v11_vida.py)
"""
import json
import os

import numpy as np
from PIL import Image, ImageDraw

import v7_ciudad as V

MOD = V.MOD
A, D, DMC, TB = V.A, V.D, V.DMC, V.TB
G, mc = V.G, V.mc
escribir, guardar, nombre = V.escribir, V.guardar, V.nombre
N = 32
R = np.random.default_rng(1212)
V.lang_es.clear()
V.lang_en.clear()
PICO = []


def png(a):
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def estuco(color, grano=7, sem=1):
    r = np.random.default_rng(sem)
    a = np.zeros((N, N, 4))
    a[..., :3] = color
    a[..., :3] += r.normal(0, grano, (N, N, 1))
    a[..., :3] += r.normal(0, grano * 0.5, (N, N, 3))
    a[..., 3] = 255
    return a


def simple(n, es, en, img, pico=True):
    guardar(img, TB, n)
    V.bloque_simple(n, es, en)
    V.botin(n)
    if pico:
        PICO.append(n)


# ---------------------------------------------------------------- fachadas
simple("monocapa_crema", "Monocapa crema", "Cream Render", png(estuco((228, 212, 172), 6, 2)))
simple("monocapa_salmon", "Monocapa salmón", "Salmon Render", png(estuco((214, 150, 118), 6, 3)))
simple("monocapa_gris", "Monocapa gris", "Grey Render", png(estuco((172, 172, 168), 6, 4)))

a = np.zeros((N, N, 4))
a[..., :3] = (150, 150, 145)
a[..., 3] = 255
for fila in range(4):
    y0 = fila * 8
    off = 8 if fila % 2 else 0
    for col in range(-1, 3):
        x0 = col * 16 + off
        c = np.array((150, 58, 42)) + R.normal(0, 6, 3)
        xs = slice(max(0, x0 + 1), min(N, x0 + 15))
        if xs.stop <= xs.start:
            continue
        a[y0 + 1:y0 + 7, xs, :3] = c + R.normal(0, 6, (6, xs.stop - xs.start, 1))
simple("ladrillo_visto_rojo", "Ladrillo visto rojo (años 60-80)", "Red Facing Brick (60s-80s)", png(a))

# mampostería: piedras irregulares (celdas de Voronoi) con mortero
yy, xx = np.mgrid[0:N, 0:N]
semillas = R.uniform(0, N, (11, 2))
d = np.stack([np.minimum.reduce([np.hypot(xx - sx - ox, yy - sy - oy) for ox in (-N, 0, N) for oy in (-N, 0, N)])
              for sx, sy in semillas])
orden = np.sort(d, axis=0)
celda = d.argmin(axis=0)
junta = (orden[1] - orden[0]) < 0.9
a = np.zeros((N, N, 4))
tonos = R.uniform(0.8, 1.15, 11)
a[..., :3] = np.array((150, 140, 125)) * tonos[celda][..., None] + R.normal(0, 7, (N, N, 1))
a[junta, :3] = (200, 192, 176)
a[..., 3] = 255
simple("piedra_mamposteria", "Piedra de mampostería", "Rubble Stone Masonry", png(a))

a = estuco((150, 148, 142), 9, 5)
for y in (0, 16):
    a[y, :, :3] = (110, 108, 104)
for y, xs in ((0, (0, 20)), (16, (10, 26))):
    for x in xs:
        a[y:y + 16, x % N, :3] = (110, 108, 104)
simple("granito_sillar", "Sillar de granito (monumentos)", "Granite Ashlar (monuments)", png(a))

a = estuco((128, 126, 122), 10, 6)
a[0:3, :, :3] = (165, 163, 158)
a[3, :, :3] = (90, 88, 85)
simple("zocalo_granito", "Zócalo de granito", "Granite Plinth", png(a))

a = np.zeros((N, N, 4))
a[..., :3] = (198, 140, 104)
a[..., :3] += R.normal(0, 8, (N, N, 1))
for k in range(0, N, 8):
    a[k, :, :3] = (170, 165, 150)
    a[:, k, :3] = (170, 165, 150)
a[..., 3] = 255
simple("azotea", "Azotea (baldosa catalana)", "Flat Roof Tiles", png(a))


def chapa(color, sem):
    a = estuco(color, 3, sem)
    for x in range(N):
        f = [1.12, 1.0, 0.82, 0.95][x % 4]
        a[:, x, :3] *= f
    return png(a)


simple("chapa_nave", "Chapa de nave industrial", "Industrial Wall Cladding", chapa((150, 168, 184), 7))
simple("chapa_cubierta", "Cubierta de chapa", "Metal Roof Sheeting", chapa((128, 132, 136), 8))

# ---------------------------------------------------------------- ventanas
im = Image.new("RGBA", (N, N), (235, 235, 232, 255))
d = ImageDraw.Draw(im)
d.rectangle((0, 0, 31, 4), fill=(225, 222, 215, 255))            # cajón de la persiana
d.rectangle((2, 5, 29, 30), fill=(205, 205, 200, 255))           # marco de aluminio
for y in range(6, 16, 2):                                         # persiana medio bajada
    d.line((3, y, 28, y), fill=(238, 232, 218, 255))
    d.line((3, y + 1, 28, y + 1), fill=(214, 208, 194, 255))
d.rectangle((3, 16, 28, 29), fill=(70, 98, 120, 255))            # cristal
d.line((15, 16, 15, 29), fill=(205, 205, 200, 255), width=2)
d.line((5, 27, 12, 18), fill=(130, 160, 180, 255))
d.rectangle((0, 30, 31, 31), fill=(150, 146, 140, 255))          # alféizar
simple("ventana_persiana", "Ventana con persiana", "Window with Roller Blind", im, pico=False)

im = Image.new("RGBA", (N, N), (120, 118, 112, 255))
d = ImageDraw.Draw(im)
d.rectangle((3, 2, 28, 29), fill=(96, 62, 34, 255))
d.rectangle((6, 5, 25, 26), fill=(40, 52, 62, 255))
d.line((15, 5, 15, 26), fill=(96, 62, 34, 255), width=2)
d.line((6, 15, 25, 15), fill=(96, 62, 34, 255), width=2)
d.line((8, 24, 13, 17), fill=(90, 110, 125, 255))
d.rectangle((1, 29, 30, 31), fill=(150, 146, 138, 255))
simple("ventana_casco_antiguo", "Ventana de madera (casco antiguo)", "Old Town Wooden Window", im, pico=False)

im = Image.new("RGBA", (N, N), (180, 210, 225, 70))
d = ImageDraw.Draw(im)
d.rectangle((0, 0, 31, 31), outline=(70, 72, 76, 255), width=2)
d.rectangle((0, 27, 31, 31), fill=(70, 72, 76, 255))
d.line((6, 24, 20, 4), fill=(235, 245, 250, 140), width=2)
guardar(im, TB, "escaparate")
V.bloque_simple("escaparate", "Escaparate", "Shop Window",
                modelo={"parent": "minecraft:block/cube_all", "render_type": "minecraft:cutout", "textures": {"all": G("block/escaparate")}})
V.botin("escaparate")


# ---------------------------------------------------------------- escaleras y losas
def escalera(n, base, es, en):
    t = G("block/" + base)
    for m, padre in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
        escribir(os.path.join(A, "models", "block", n + m + ".json"),
                 {"parent": "minecraft:block/" + padre, "textures": {"bottom": t, "top": t, "side": t}})
    giro = {"east": 0, "south": 90, "west": 180, "north": 270}
    v = {}
    for f, y in giro.items():
        for half in ("bottom", "top"):
            for forma in ("straight", "inner_left", "inner_right", "outer_left", "outer_right"):
                modelo = G("block/" + n + ("" if forma == "straight" else "_inner" if forma.startswith("inner") else "_outer"))
                rot = y
                if half == "bottom" and forma.endswith("left"):
                    rot = (y + 270) % 360
                if half == "top" and forma.endswith("right"):
                    rot = (y + 90) % 360
                e = {"model": modelo}
                if half == "top":
                    e["x"] = 180
                if rot:
                    e["y"] = rot
                if half == "top" or rot:
                    e["uvlock"] = True
                v[f"facing={f},half={half},shape={forma}"] = e
    escribir(os.path.join(A, "blockstates", n + ".json"), {"variants": v})
    escribir(os.path.join(A, "models", "item", n + ".json"), {"parent": G("block/" + n)})
    nombre(f"block.{MOD}.{n}", es, en)
    V.botin(n)
    PICO.append(n)
    V.receta(n, ["T  ", "TT ", "TTT"], {"T": G(base)}, 4)


def losa(n, base, es, en):
    t = G("block/" + base)
    escribir(os.path.join(A, "models", "block", n + ".json"), {"parent": "minecraft:block/slab", "textures": {"bottom": t, "top": t, "side": t}})
    escribir(os.path.join(A, "models", "block", n + "_top.json"), {"parent": "minecraft:block/slab_top", "textures": {"bottom": t, "top": t, "side": t}})
    escribir(os.path.join(A, "blockstates", n + ".json"), {"variants": {
        "type=bottom": {"model": G("block/" + n)}, "type=top": {"model": G("block/" + n + "_top")},
        "type=double": {"model": G("block/" + base)}}})
    escribir(os.path.join(A, "models", "item", n + ".json"), {"parent": G("block/" + n)})
    nombre(f"block.{MOD}.{n}", es, en)
    V.botin(n)
    PICO.append(n)
    V.receta(n, ["TTT"], {"T": G(base)}, 6)


escalera("teja_arabe_escalera", "teja_arabe", "Escalera de teja árabe", "Spanish Roof Tile Stairs")
losa("teja_arabe_losa", "teja_arabe", "Losa de teja árabe", "Spanish Roof Tile Slab")
losa("acera_losa", "acera", "Losa de acera", "Sidewalk Slab")
losa("adoquin_granito_losa", "adoquin_granito", "Losa de adoquín de granito", "Granite Cobble Slab")

# ---------------------------------------------------------------- recetas
V.sin_forma("monocapa_crema", [G("gotele_blanco"), mc("yellow_dye")], 1)
V.sin_forma("monocapa_salmon", [G("gotele_blanco"), mc("orange_dye")], 1)
V.sin_forma("monocapa_gris", [G("gotele_blanco"), mc("light_gray_dye")], 1)
V.sin_forma("ladrillo_visto_rojo", [mc("bricks"), mc("red_dye")], 1)
V.sin_forma("piedra_mamposteria", [mc("cobblestone"), mc("cobblestone"), mc("clay_ball")], 2)
V.sin_forma("granito_sillar", [G("granito_avila"), mc("stone_bricks")], 2)
V.sin_forma("zocalo_granito", [G("granito_avila"), mc("polished_andesite")], 2)
V.sin_forma("azotea", [mc("terracotta"), mc("smooth_stone")], 2)
V.sin_forma("chapa_nave", [mc("iron_ingot"), mc("iron_ingot"), mc("light_blue_dye")], 8)
V.sin_forma("chapa_cubierta", [mc("iron_ingot"), mc("iron_ingot"), mc("gray_dye")], 8)
V.sin_forma("ventana_persiana", [mc("glass_pane"), mc("white_wool"), mc("iron_nugget")], 2)
V.sin_forma("ventana_casco_antiguo", [mc("glass_pane"), mc("spruce_slab")], 2)
V.sin_forma("escaparate", [mc("glass"), mc("glass"), mc("iron_nugget")], 2)

V.tag(DMC, "mineable/pickaxe", [G(n) for n in PICO])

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
print(f"v12_realismo: {len(PICO) + 1} bloques")
