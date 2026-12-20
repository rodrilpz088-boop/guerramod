"""v10: ciudades en los mundos nuevos (tipo de mundo «Ávila 1:1» y ciudades procedurales en mundos normales)."""
import json
import os
import sys



class V:  # utilidades mínimas (sin importar v7, que regeneraría todo)
    lang_es, lang_en = {}, {}

    @staticmethod
    def escribir(ruta, datos):
        os.makedirs(os.path.dirname(ruta), exist_ok=True)
        with open(ruta, "w", encoding="utf-8") as f:
            json.dump(datos, f, ensure_ascii=False, indent=1)

    @staticmethod
    def nombre(clave, es, en):
        V.lang_es[clave] = es
        V.lang_en[clave] = en


D = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "data")
G = os.path.join(D, "guerramod", "worldgen")
A = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "guerramod")

for rasgo in ("ciudad_avila", "ciudades"):
    V.escribir(os.path.join(G, "configured_feature", rasgo + ".json"), {"type": "guerramod:" + rasgo, "config": {}})
    V.escribir(os.path.join(G, "placed_feature", rasgo + ".json"), {"feature": "guerramod:" + rasgo, "placement": []})

# bioma de Ávila: el rasgo va en la última fase (top_layer_modification = índice 10)
fases = [[] for _ in range(11)]
fases[10] = ["guerramod:ciudad_avila"]
V.escribir(os.path.join(G, "biome", "avila.json"), {
    "has_precipitation": True, "temperature": 0.55, "downfall": 0.4,
    "effects": {"sky_color": 7907327, "fog_color": 12638463, "water_color": 4159204, "water_fog_color": 329011,
                "grass_color": 8763973, "foliage_color": 7186003, "mood_sound": {"sound": "minecraft:ambient.cave",
                "tick_delay": 6000, "block_search_extent": 8, "offset": 2.0}},
    "spawners": {"monster": [
        {"type": "minecraft:zombie", "weight": 95, "minCount": 2, "maxCount": 4},
        {"type": "minecraft:skeleton", "weight": 80, "minCount": 2, "maxCount": 3},
        {"type": "minecraft:spider", "weight": 60, "minCount": 1, "maxCount": 2},
        {"type": "minecraft:creeper", "weight": 60, "minCount": 1, "maxCount": 2}],
        "creature": [{"type": "minecraft:cat", "weight": 10, "minCount": 1, "maxCount": 1},
                     {"type": "minecraft:sheep", "weight": 6, "minCount": 2, "maxCount": 4}],
        "ambient": [], "axolotls": [], "underground_water_creature": [], "water_creature": [], "water_ambient": [], "misc": []},
    "spawn_costs": {}, "carvers": {}, "features": fases})

V.escribir(os.path.join(G, "world_preset", "avila.json"), {"dimensions": {
    "minecraft:overworld": {"type": "minecraft:overworld", "generator": {"type": "minecraft:flat", "settings": {
        "biome": "guerramod:avila", "features": True, "lakes": False, "structure_overrides": [],
        "layers": [{"block": "minecraft:bedrock", "height": 1}, {"block": "minecraft:stone", "height": 123}]}}},
    "minecraft:the_nether": {"type": "minecraft:the_nether", "generator": {"type": "minecraft:noise",
        "biome_source": {"type": "minecraft:multi_noise", "preset": "minecraft:nether"}, "settings": "minecraft:nether"}},
    "minecraft:the_end": {"type": "minecraft:the_end", "generator": {"type": "minecraft:noise",
        "biome_source": {"type": "minecraft:the_end"}, "settings": "minecraft:end"}}}})
# el tipo de mundo solo aparece en la lista cuando el mod lleva los datos del mapa (herramientas/avila)
etiqueta = os.path.join(D, "minecraft", "tags", "worldgen", "world_preset", "normal.json")
if os.path.exists(os.path.join(D, "guerramod", "avila", "info.txt")):
    V.escribir(etiqueta, {"replace": False, "values": ["guerramod:avila"]})
elif os.path.exists(etiqueta):
    os.remove(etiqueta)

# ciudades procedurales en todos los biomas del mundo normal
V.escribir(os.path.join(D, "guerramod", "forge", "biome_modifier", "ciudades.json"), {
    "type": "forge:add_features", "biomes": "#minecraft:is_overworld",
    "features": "guerramod:ciudades", "step": "top_layer_modification"})

V.nombre("generator.guerramod.avila", "Ávila 1:1 (ciudad real)", "Ávila 1:1 (real city)")
V.nombre("biome.guerramod.avila", "Ávila", "Ávila")
for archivo, nombres in (("es_es.json", V.lang_es), ("en_us.json", V.lang_en)):
    ruta = os.path.join(A, "lang", archivo)
    actual = json.load(open(ruta, encoding="utf-8"))
    actual.update(nombres)
    V.escribir(ruta, actual)
print("v10_ciudades: tipo de mundo Ávila y ciudades procedurales")
