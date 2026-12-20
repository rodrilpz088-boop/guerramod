#!/usr/bin/env python3
"""Recursos de la actualización «Vida»: vigas y bloques de contención (gravedad estructural), materiales envejecidos,
móvil, paleta de restauración, elixir de juventud y comida (basura, sana y deportiva).
python3 herramientas/v11_vida.py  (después de v10_ciudades.py)
"""
import json
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

import v7_ciudad as V

MOD = V.MOD
A, D, DMC, TB, TI = V.A, V.D, V.DMC, V.TB, V.TI
G, mc = V.G, V.mc
escribir, guardar, nombre = V.escribir, V.guardar, V.nombre
R = np.random.default_rng(11011)
N = 32
V.lang_es.clear()
V.lang_en.clear()
PICO, HACHA = [], []


def botin(n, hacha=False):
    (HACHA if hacha else PICO).append(n)
    V.botin(n)


def cargar(n, base):
    ruta = os.path.join(TB, n + ".png")
    if os.path.exists(ruta):
        return np.array(Image.open(ruta).convert("RGBA").resize((N, N), Image.NEAREST)).astype(float)
    return V.arr(V.ruido(base, 6)).astype(float)


def grietas(a, n, color=(40, 36, 32), sem=1):
    r = np.random.default_rng(sem)
    for _ in range(n):
        x, y = r.integers(2, N - 2, 2)
        for _ in range(r.integers(6, 14)):
            a[y % N, x % N, :3] = color
            x += r.integers(-1, 2)
            y += 1 if r.random() < 0.7 else 0
    return a


def manchas(a, n, color, radio, fuerza, sem=2):
    r = np.random.default_rng(sem)
    yy, xx = np.mgrid[0:N, 0:N]
    for _ in range(n):
        cx, cy = r.integers(0, N, 2)
        rr = r.uniform(radio * 0.5, radio)
        m = np.clip(1 - ((xx - cx) ** 2 + (yy - cy) ** 2) / rr ** 2, 0, 1) * fuerza
        m *= r.uniform(0.6, 1.0, (N, N))
        a[..., :3] = a[..., :3] * (1 - m[..., None]) + np.array(color) * m[..., None]
    return a


def png(a):
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


# =========================================================================== estructuras
def columna(n, es, en, lado, punta, hacha=False):
    guardar(lado, TB, n)
    guardar(punta, TB, n + "_top")
    escribir(os.path.join(A, "models", "block", n + ".json"),
             {"parent": "minecraft:block/cube_column", "textures": {"end": G("block/" + n + "_top"), "side": G("block/" + n)}})
    escribir(os.path.join(A, "models", "block", n + "_horizontal.json"),
             {"parent": "minecraft:block/cube_column_horizontal", "textures": {"end": G("block/" + n + "_top"), "side": G("block/" + n)}})
    escribir(os.path.join(A, "blockstates", n + ".json"), {"variants": {
        "axis=y": {"model": G("block/" + n)},
        "axis=z": {"model": G("block/" + n + "_horizontal"), "x": 90},
        "axis=x": {"model": G("block/" + n + "_horizontal"), "x": 90, "y": 90}}})
    escribir(os.path.join(A, "models", "item", n + ".json"), {"parent": G("block/" + n)})
    nombre(f"block.{MOD}.{n}", es, en)
    botin(n, hacha)


# viga de acero: perfil en I con remaches
a = V.arr(V.cepillado((120, 124, 130), 5, vertical=True)).astype(float)
a[:, :3, :3] *= 0.7
a[:, -3:, :3] *= 0.7
a[:, 14:18, :3] *= 1.12
for y in range(3, N, 7):
    for x in (6, 25):
        a[y:y + 2, x:x + 2, :3] = (70, 72, 78)
lado = png(a)
p = Image.new("RGBA", (N, N), (40, 42, 46, 255))
d = ImageDraw.Draw(p)
d.rectangle((3, 3, 28, 8), fill=(130, 134, 140, 255))
d.rectangle((3, 23, 28, 28), fill=(130, 134, 140, 255))
d.rectangle((13, 8, 18, 23), fill=(130, 134, 140, 255))
columna("viga_acero", "Viga de acero (vano 16)", "Steel Beam (span 16)", lado, p)
V.receta("viga_acero", ["III", " I ", "III"], {"I": mc("iron_ingot")}, 6)

# viga de madera laminada con pernos
a = V.arr(V.ruido((128, 88, 52), 6)).astype(float)
vetas = R.normal(0, 10, (1, N))
a[..., :3] += vetas[..., None]
for y in range(0, N, 8):
    a[y, :, :3] *= 0.75
for y in (5, 21):
    a[y:y + 2, 14:17, :3] = (60, 60, 64)
lado = png(a)
p = V.arr(V.ruido((150, 108, 66), 4)).astype(float)
yy, xx = np.mgrid[0:N, 0:N]
anillos = (np.sqrt((xx - 15.5) ** 2 + (yy - 15.5) ** 2) % 4 < 1)
p[anillos, :3] *= 0.8
for y in range(0, N, 8):
    p[y, :, :3] *= 0.7
columna("viga_madera", "Viga de madera laminada (vano 9)", "Glulam Wood Beam (span 9)", lado, png(p), hacha=True)
V.receta("viga_madera", ["LLL", " N ", "LLL"], {"L": "#minecraft:logs", "N": mc("iron_nugget")}, 6)

# pilar de hormigón armado
a = V.arr(V.ruido((168, 166, 160), 5)).astype(float)
for x in (0, 10, 21, 31):
    a[:, x, :3] *= 0.85
lado = png(a)
p = V.arr(V.ruido((160, 158, 152), 5)).astype(float)
for (x, y) in ((6, 6), (25, 6), (6, 25), (25, 25), (15, 6), (15, 25), (6, 15), (25, 15)):
    p[y:y + 2, x:x + 2, :3] = (110, 70, 50)
columna("pilar_hormigon", "Pilar de hormigón armado (vano 10)", "Reinforced Concrete Pillar (span 10)", lado, png(p))
V.receta("pilar_hormigon", ["CIC", "CIC", "CIC"], {"C": mc("gray_concrete"), "I": mc("iron_ingot")}, 6)

# forjado de hormigón con mallazo
a = V.arr(V.ruido((176, 174, 168), 5)).astype(float)
for k in range(4, N, 8):
    a[k, :, :3] *= 0.88
    a[:, k, :3] *= 0.88
guardar(png(a), TB, "forjado_hormigon")
V.bloque_simple("forjado_hormigon", "Forjado de hormigón (vano 12)", "Concrete Floor Slab (span 12)")
botin("forjado_hormigon")
V.receta("forjado_hormigon", ["CCC", "BBB", "CCC"], {"C": mc("gray_concrete"), "B": mc("iron_bars")}, 6)

# bloque de contención: cimentación (siempre firme)
a = V.arr(V.ruido((130, 132, 134), 7)).astype(float)
for i in range(N):
    for j in range(N):
        if i < 3 or i > N - 4 or j < 3 or j > N - 4:
            a[i, j, :3] = (230, 190, 30) if ((i + j) // 4) % 2 == 0 else (30, 30, 30)
im = png(a)
d = ImageDraw.Draw(im)
d.rectangle((9, 9, 22, 22), outline=(80, 82, 86, 255), width=2)
d.line((9, 9, 22, 22), fill=(80, 82, 86, 255), width=2)
d.line((22, 9, 9, 22), fill=(80, 82, 86, 255), width=2)
guardar(im, TB, "bloque_contencion")
V.bloque_simple("bloque_contencion", "Bloque de contención (cimentación, siempre firme)", "Retaining Block (foundation, always stable)")
botin("bloque_contencion")
V.receta("bloque_contencion", ["CIC", "IOI", "CIC"], {"C": mc("gray_concrete"), "I": mc("iron_ingot"), "O": mc("obsidian")}, 4)

# =========================================================================== materiales envejecidos
a = cargar("gotele_blanco", (236, 234, 228))
a = manchas(a, 7, (120, 104, 80), 9, 0.45, 3)
for x in R.integers(0, N, 6):
    a[:, x, :3] *= np.linspace(0.75, 1.0, N)[:, None]
guardar(png(a), TB, "gotele_sucio")
V.bloque_simple("gotele_sucio", "Gotelé sucio (envejecido)", "Dirty Stipple Wall (aged)")
botin("gotele_sucio")

a = grietas(cargar("hormigon_pulido", (170, 170, 166)), 4, (60, 58, 56), 4)
a = manchas(a, 4, (90, 86, 80), 7, 0.3, 5)
guardar(png(a), TB, "hormigon_agrietado")
V.bloque_simple("hormigon_agrietado", "Hormigón agrietado (envejecido)", "Cracked Concrete (aged)")
botin("hormigon_agrietado")

a = manchas(cargar("granito_avila", (150, 146, 140)), 8, (70, 110, 45), 7, 0.7, 6)
guardar(png(a), TB, "granito_musgo")
V.bloque_simple("granito_musgo", "Granito con musgo (envejecido)", "Mossy Granite (aged)")
botin("granito_musgo")

a = cargar("ladrillo_caravista", (170, 80, 60))
a[..., :3] *= 0.82
a = grietas(a, 3, (50, 30, 26), 7)
a = manchas(a, 5, (60, 50, 40), 6, 0.35, 8)
guardar(png(a), TB, "ladrillo_viejo")
V.bloque_simple("ladrillo_viejo", "Ladrillo viejo (envejecido)", "Old Brick (aged)")
botin("ladrillo_viejo")

a = V.arr(V.ruido((112, 92, 62), 7)).astype(float)
a[..., :3] += R.normal(0, 8, (1, N))[..., None]
for y in range(0, N, 8):
    a[y, :, :3] *= 0.6
a = manchas(a, 6, (60, 70, 40), 5, 0.6, 9)
for _ in range(5):
    x, y = R.integers(1, N - 3, 2)
    a[y:y + 2, x:x + 3, :3] = (30, 24, 18)
guardar(png(a), TB, "tablones_podridos")
V.bloque_simple("tablones_podridos", "Tablones podridos (envejecidos)", "Rotten Planks (aged)")
botin("tablones_podridos", hacha=True)

im = Image.new("RGBA", (N, N), (200, 225, 235, 40))
d = ImageDraw.Draw(im)
d.rectangle((0, 0, N - 1, N - 1), outline=(220, 235, 240, 230), width=2)
for (x0, y0, x1, y1) in ((16, 14, 3, 2), (16, 14, 29, 6), (16, 14, 8, 29), (16, 14, 27, 26), (16, 14, 30, 16), (9, 8, 2, 12)):
    d.line((x0, y0, x1, y1), fill=(240, 250, 255, 230), width=1)
d.polygon(((17, 15), (24, 20), (20, 27)), fill=(0, 0, 0, 0))
guardar(im, TB, "cristal_roto")
V.bloque_simple("cristal_roto", "Cristal roto (envejecido)", "Broken Glass (aged)",
                modelo={"parent": "minecraft:block/cube_all", "render_type": "minecraft:cutout", "textures": {"all": G("block/cristal_roto")}})
V.botin("cristal_roto")

# =========================================================================== objetos (iconos 16x16)
def icono(n, es, en, dibujar):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dibujar(ImageDraw.Draw(im))
    guardar(im, TI, n)
    V.item_plano(n, es, en)


def movil(d):
    d.rounded_rectangle((4, 1, 11, 14), 2, fill=(25, 25, 30, 255), outline=(90, 90, 100, 255))
    d.rectangle((5, 3, 10, 12), fill=(60, 110, 220, 255))
    for (x, y, c) in ((6, 4, (240, 80, 120)), (8, 4, (250, 200, 60)), (6, 6, (60, 200, 120)), (8, 6, (230, 120, 80)),
                      (6, 8, (255, 255, 255)), (8, 8, (40, 40, 40))):
        d.rectangle((x, y, x + 1, y + 1), fill=c + (255,))
    d.point((7, 13), fill=(200, 200, 200, 255))


icono("movil", "Móvil (TokTik, Instaclic, IA...)", "Smartphone (apps and AI)", movil)
V.receta("movil", ["NGN", "NRN", "NAN"], {"N": mc("iron_nugget"), "G": mc("glass_pane"), "R": mc("redstone"), "A": mc("amethyst_shard")})

icono("paleta_restauracion", "Paleta de restauración", "Restoration Trowel", lambda d: (
    d.polygon(((3, 3), (11, 3), (13, 6), (7, 10)), fill=(190, 195, 200, 255), outline=(110, 115, 120, 255)),
    d.line((8, 9, 12, 13), fill=(120, 80, 40, 255), width=2)))
V.receta("paleta_restauracion", [" I", "S "], {"I": mc("iron_ingot"), "S": mc("stick")})

icono("elixir_juventud", "Elixir de juventud", "Elixir of Youth", lambda d: (
    d.rectangle((7, 2, 8, 4), fill=(160, 110, 70, 255)),
    d.ellipse((3, 5, 12, 14), fill=(240, 110, 200, 255), outline=(255, 220, 250, 255)),
    d.point((5, 8), fill=(255, 255, 255, 255)), d.point((10, 11), fill=(255, 240, 255, 255))))
V.sin_forma("elixir_juventud", [mc("glass_bottle"), mc("golden_apple"), mc("glowstone_dust"), mc("sugar")])


def comida(n, es, en, dibujar, ings, cant=1):
    icono(n, es, en, dibujar)
    V.sin_forma(n, ings, cant)


comida("hamburguesa", "Hamburguesa (950 kcal)", "Burger (950 kcal)", lambda d: (
    d.chord((2, 3, 13, 10), 180, 360, fill=(214, 150, 70, 255)), d.rectangle((2, 7, 13, 8), fill=(90, 190, 70, 255)),
    d.rectangle((2, 9, 13, 10), fill=(110, 60, 35, 255)), d.rectangle((2, 11, 13, 13), fill=(214, 150, 70, 255)),
    d.point((5, 4), fill=(250, 240, 200, 255)), d.point((9, 5), fill=(250, 240, 200, 255))),
     [mc("bread"), mc("cooked_beef"), mc("dried_kelp")])
comida("porcion_pizza", "Porción de pizza (700 kcal)", "Pizza Slice (700 kcal)", lambda d: (
    d.polygon(((2, 3), (13, 3), (8, 14)), fill=(240, 200, 90, 255), outline=(200, 140, 60, 255)),
    d.point((6, 5), fill=(200, 40, 40, 255)), d.point((9, 6), fill=(200, 40, 40, 255)), d.point((8, 9), fill=(200, 40, 40, 255))),
     [mc("wheat"), mc("wheat"), mc("beetroot"), mc("brown_mushroom")], 4)
comida("patatas_fritas", "Patatas fritas (520 kcal)", "Fries (520 kcal)", lambda d: (
    [d.line((x, 2 + (x % 3), x, 9), fill=(250, 210, 80, 255)) for x in range(4, 12)],
    d.polygon(((3, 7), (12, 7), (11, 14), (4, 14)), fill=(210, 40, 40, 255))),
     [mc("baked_potato"), mc("baked_potato")], 2)
comida("donut", "Donut (450 kcal)", "Donut (450 kcal)", lambda d: (
    d.ellipse((2, 3, 13, 13), fill=(200, 140, 80, 255)), d.ellipse((3, 3, 12, 11), fill=(240, 120, 180, 255)),
    d.ellipse((6, 6, 9, 9), fill=(0, 0, 0, 0))), [mc("wheat"), mc("sugar"), mc("egg")], 4)
comida("refresco", "Refresco de cola (280 kcal)", "Cola (280 kcal)", lambda d: (
    d.rectangle((5, 2, 10, 14), fill=(200, 30, 40, 255)), d.rectangle((5, 2, 10, 3), fill=(200, 200, 205, 255)),
    d.line((5, 7, 10, 9), fill=(255, 255, 255, 255))), [mc("glass_bottle"), mc("sugar"), mc("sugar"), mc("cocoa_beans")])
comida("ensalada", "Ensalada (180 kcal, sana)", "Salad (180 kcal, healthy)", lambda d: (
    d.chord((2, 4, 13, 14), 0, 180, fill=(230, 230, 230, 255)), d.ellipse((3, 4, 12, 9), fill=(80, 180, 60, 255)),
    d.point((5, 6), fill=(220, 40, 40, 255)), d.point((9, 5), fill=(250, 140, 40, 255))),
     [mc("bowl"), mc("dried_kelp"), mc("beetroot"), mc("carrot")])
comida("pollo_plancha", "Pechuga a la plancha (350 kcal, proteína)", "Grilled Chicken (350 kcal, protein)", lambda d: (
    d.ellipse((2, 4, 13, 12), fill=(225, 180, 120, 255), outline=(170, 120, 70, 255)),
    [d.line((x, 5, x - 2, 11), fill=(150, 100, 60, 255)) for x in (6, 9, 12)]), [mc("cooked_chicken"), mc("dried_kelp")])
comida("batido_proteinas", "Batido de proteínas (250 kcal)", "Protein Shake (250 kcal)", lambda d: (
    d.rectangle((5, 3, 10, 14), fill=(60, 60, 70, 255)), d.rectangle((6, 6, 9, 13), fill=(210, 180, 150, 255)),
    d.rectangle((5, 1, 10, 2), fill=(30, 120, 220, 255))), [mc("glass_bottle"), mc("milk_bucket"), mc("egg")])
comida("barrita_energetica", "Barrita energética (220 kcal)", "Energy Bar (220 kcal)", lambda d: (
    d.rectangle((2, 6, 13, 10), fill=(120, 80, 40, 255)), d.rectangle((2, 6, 6, 10), fill=(30, 140, 220, 255)),
    d.point((9, 8), fill=(230, 200, 120, 255))), [mc("wheat"), mc("honey_bottle"), mc("cocoa_beans")], 3)

nombre("itemGroup.guerramod.vida", "Vida: móvil, gimnasio y comida", "Life: phone, gym and food")
nombre("itemGroup.guerramod.estructuras", "Estructuras y envejecimiento", "Structures and aging")

V.tag(DMC, "mineable/pickaxe", [G(n) for n in PICO])
V.tag(DMC, "mineable/axe", [G(n) for n in HACHA])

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
print(f"v11_vida: {len(PICO) + len(HACHA) + 1} bloques, {len(V.lang_es)} nombres")
