package es.guerramod.movil;

import es.guerramod.cuerpo.Cuerpo;
import es.guerramod.incendios.Meteo;
import es.guerramod.pueblo.Pueblos;
import es.guerramod.pueblo.Trabajos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Asistente con IA del móvil. Funciona dentro del juego, sin internet: entiende preguntas en español sobre el mundo
 * (hora, tiempo, dónde estás, pueblos, fuego, recetas, tu cuerpo, cuentas) y explica las funciones del mod.
 */
public final class Asistente {
    private Asistente() {}

    private static final Set<String> VACIAS = Set.of("como", "hago", "hacer", "se", "el", "la", "los", "las", "un", "una", "de",
            "del", "receta", "crafteo", "craftear", "fabricar", "construir", "para", "que", "necesito", "me", "dices", "dime",
            "y", "a", "en", "por", "favor", "quiero", "puedo", "es", "lo", "al", "con", "mi", "tu", "cual", "fabrico");

    static String normal(String s) {
        String n = Normalizer.normalize(s.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9ñ+\\-*/().,\\s]", " ").replaceAll("\\s+", " ").trim();
    }

    private static boolean hay(String t, String... claves) {
        for (String c : claves) if (t.contains(c)) return true;
        return false;
    }

    public static String responder(ServerPlayer p, String pregunta) {
        String t = normal(pregunta);
        if (t.isEmpty()) return "¿En qué te ayudo?";
        ServerLevel l = p.serverLevel();
        String cuenta = calcular(t);
        if (cuenta != null) return cuenta;
        if (hay(t, "hola", "buenas", "hey", "que tal")) {
            return "¡Hola, " + p.getName().getString() + "! Soy el asistente del móvil. Pregúntame por el tiempo, dónde estás, "
                    + "recetas, los pueblos, tu forma física o cualquier cosa del mod.";
        }
        if (hay(t, "gracias")) return "¡De nada! Aquí estoy para lo que necesites.";
        if (hay(t, "quien eres", "que eres", "eres una ia", "como te llamas")) {
            return "Soy el asistente con IA que viene en el móvil. Funciono dentro del juego, sin internet: conozco este mundo, "
                    + "sus pueblos, el clima, las recetas y todo lo que trae el mod.";
        }
        if (hay(t, "receta", "como hago", "como se hace", "craftear", "fabricar", "como fabrico")) return receta(p, t);
        if (hay(t, "hora", "que dia", "estacion", "navidad")) {
            long tiempo = l.getDayTime() % 24000L;
            int h = (int) ((tiempo / 1000 + 6) % 24), min = (int) (tiempo % 1000 * 60 / 1000);
            int dia = es.guerramod.clima.Estaciones.dia(l);
            return String.format("Son las %02d:%02d. Hoy es el día %d de %s.%s", h, min, dia % 200 + 1,
                    es.guerramod.clima.Estaciones.NOMBRES[dia / 200].toLowerCase(),
                    es.guerramod.clima.Estaciones.navidad(dia) ? " ¡Feliz Navidad! 🎄" : "");
        }
        if (hay(t, "tiempo hace", "temperatura", "clima", "frio", "calor", "llover", "llueve", "nieve", "nevar", "ventisca", "viento")) {
            Meteo m = Meteo.en(l, p.blockPosition());
            String s = String.format("Ahora mismo hace %.0f °C con %.0f %% de humedad y viento de %.0f km/h (%s).",
                    m.temperatura(), m.humedad(), m.viento(), m.zona());
            if (l.isThundering()) s += " Hay tormenta.";
            else if (l.isRaining()) s += m.temperatura() < 1 ? " Está nevando." : " Está lloviendo.";
            if (m.temperatura() < -10) s += " Cuidado: frío peligroso, busca un sitio caliente.";
            if (m.riesgo() >= 3) s += " Riesgo de incendio alto.";
            return s;
        }
        if (hay(t, "donde estoy", "coordenadas", "ubicacion", "posicion", "bioma", "mapa")) {
            return MovilServidor.mapa(p).replace('\n', ' ');
        }
        if (hay(t, "pueblo", "aldea", "ciudad", "aldeanos", "habitantes", "alcalde", "representante")) {
            Pueblos.Pueblo pu = MovilServidor.puebloCercano(p);
            if (pu == null) return "No veo ningún pueblo en 2 km. Los aldeanos fundan uno en cuanto tienen DNI y casa.";
            int pob = Trabajos.censo(pu.id).todos.size();
            String s = "El pueblo más cercano es " + pu.nombre + ", a " + (int) Math.sqrt(pu.centro.distSqr(p.blockPosition()))
                    + " m, con " + pob + " habitantes y " + pu.casas.size() + " casas" + (pu.esCiudad(pob) ? " (ya es ciudad)." : ".");
            if (pu.enemigo != null) {
                Pueblos.Pueblo en = Pueblos.get(l).pueblo(pu.enemigo);
                if (en != null) s += " Está en guerra con " + en.nombre + ".";
            }
            return s + " Usa la Tablet municipal con un aldeano para ver su DNI y el censo.";
        }
        if (hay(t, "fuego", "incendio", "quema", "bomberos")) {
            int f = MovilServidor.fuegos(l, p.blockPosition(), 48);
            return (f == 0 ? "No hay fuego cerca de ti. " : "¡Hay " + f + " focos de fuego a menos de 50 m! ")
                    + "Para apagarlo: extintor, manguera, batefuegos, o llama al 112 desde la app de Llamadas. "
                    + "El retardante rojo impide que vuelva a prender.";
        }
        if (hay(t, "gordo", "grasa", "peso", "musculo", "fuerte", "gimnasio", "dieta", "adelgazar", "engordar", "calorias", "kcal")) {
            CompoundTag c = Cuerpo.datos(p);
            float g = c.getFloat("grasa"), m = c.getFloat("musculo"), k = c.getFloat("kcal");
            String s = String.format("Pesas %.1f kg con un %.0f %% de grasa y %.0f de músculo. Balance: %+.0f kcal. ",
                    Cuerpo.peso(g, m), g, m, k);
            if (g > 45) s += "Te sobra grasa: come menos basura, más ensalada y pollo, y haz cardio (cinta, bici, remo, correr). ";
            else if (g < 8) s += "Estás muy delgado: come más o perderás músculo. ";
            if (m < 30) s += "Para ganar músculo: press de banca, mancuernas y dominadas con el estómago lleno; el batido de proteínas acelera.";
            else s += "¡Buen físico! Sigue entrenando o el músculo se pierde poco a poco.";
            return s;
        }
        if (hay(t, "gravedad", "viga", "derrumb", "se cae", "estructura", "contencion")) {
            return "Cada material aguanta un voladizo: cristal y lana 3 bloques (y no aguantan peso encima), piedra 3, madera y "
                    + "ladrillo 5, hormigón 7. Las vigas de madera llegan a 9, el pilar a 10, el forjado a 12 y la viga de acero a 16. "
                    + "El bloque de contención es cimentación: siempre firme. Lo que se queda sin apoyo se cae y se rompe.";
        }
        if (hay(t, "viejo", "envejec", "edad", "anciano", "musgo", "grieta", "restaur")) {
            return "Con el tiempo los edificios se agrietan, cogen musgo, se ensucian, la madera se pudre y los cristales se rompen. "
                    + "Se arreglan con la paleta de restauración o los constructores del pueblo. Los aldeanos cumplen un año por día: "
                    + "de niños crecen a los 14, a los 65 son ancianos y mueren de viejos. El elixir de juventud les quita 20 años.";
        }
        if (hay(t, "avila", "ciudades", "mundo nuevo")) {
            return "En los mundos nuevos aparecen ciudades solas en las zonas llanas. Y si al crear el mundo eliges el tipo "
                    + "«Ávila 1:1», juegas en la Ávila real, con su muralla, la catedral y sus calles a escala de 1 bloque = 1 metro.";
        }
        if (hay(t, "policia", "geo", "ladron")) return "Llama al 091 desde Llamadas y llegan dos agentes. En la pestaña Policía Nacional tienes uniformes, chalecos, escudos y el coche patrulla.";
        if (hay(t, "chiste", "broma", "gracioso")) {
            String[] c = {"¿Qué le dice un creeper a otro? ¡Qué explosivo estás hoy!",
                    "¿Por qué el esqueleto no fue a la fiesta? Porque no tenía cuerpo para ello.",
                    "Un aldeano entra en una tienda: «Hmm». El tendero: «Hmm». Y así cerraron el trato.",
                    "¿Cuál es el colmo de un minero? Tener una mina de oro y no encontrar la salida."};
            return c[l.random.nextInt(c.length)];
        }
        if (hay(t, "ayuda", "que sabes", "que puedes")) {
            return "Puedo decirte: la hora y el día, el tiempo que hace, dónde estás, el pueblo más cercano, si hay fuego, "
                    + "cómo se fabrica cualquier cosa («receta de cama»), tu peso y cómo ponerte fuerte, hacer cuentas (12*7) "
                    + "y explicarte la gravedad, el envejecimiento, las ciudades o la policía.";
        }
        String r = receta(p, t);
        if (!r.startsWith("No encuentro")) return r;
        return "No estoy seguro de eso. Prueba a preguntarme por el tiempo, tu ubicación, recetas («cómo hago una cama»), "
                + "tu forma física o los pueblos. Escribe «ayuda» para ver todo lo que sé.";
    }

    // ------------------------------------------------------------------ recetas
    private static String receta(ServerPlayer p, String t) {
        String[] palabras = t.split(" ");
        CraftingRecipe mejor = null;
        int puntos = 0, largo = 999;
        ItemStack resultado = ItemStack.EMPTY;
        for (CraftingRecipe r : p.server.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            ItemStack out = r.getResultItem(p.server.registryAccess());
            if (out.isEmpty()) continue;
            String nombre = normal(out.getHoverName().getString());
            int pt = 0;
            for (String w : palabras) {
                if (w.length() < 3 || VACIAS.contains(w)) continue;
                String raiz = w.length() > 4 ? w.substring(0, w.length() - 1) : w;
                if (nombre.contains(raiz)) pt += w.length();
            }
            if (pt > puntos || pt == puntos && pt > 0 && nombre.length() < largo) {
                mejor = r;
                puntos = pt;
                largo = nombre.length();
                resultado = out;
            }
        }
        if (mejor == null) return "No encuentro esa receta. Dime el nombre del objeto, por ejemplo «receta de cama».";
        Map<String, Integer> ing = new LinkedHashMap<>();
        for (Ingredient i : mejor.getIngredients()) {
            ItemStack[] it = i.getItems();
            if (it.length == 0) continue;
            ing.merge(it[0].getHoverName().getString(), 1, Integer::sum);
        }
        StringBuilder s = new StringBuilder("Para hacer ").append(resultado.getHoverName().getString());
        if (resultado.getCount() > 1) s.append(" (salen ").append(resultado.getCount()).append(")");
        s.append(" en la mesa de crafteo necesitas: ");
        List<String> partes = new java.util.ArrayList<>();
        ing.forEach((k, v) -> partes.add(v + "× " + k));
        s.append(String.join(", ", partes)).append('.');
        if (mejor instanceof net.minecraft.world.item.crafting.ShapedRecipe sr) {
            s.append(" Va colocada en forma (").append(sr.getWidth()).append("×").append(sr.getHeight()).append("); mira el libro de recetas.");
        } else {
            s.append(" Da igual cómo lo pongas.");
        }
        return s.toString();
    }

    // ------------------------------------------------------------------ cuentas
    private static String calcular(String t) {
        String e = t.replace("cuanto es", "").replace("cuanto son", "").replace("calcula", "").replace("x", "*")
                .replace("por", "*").replace("mas", "+").replace("menos", "-").replace("entre", "/").replace(",", ".").replace(" ", "");
        if (!e.matches("[0-9+\\-*/().]+") || !e.matches(".*[0-9].*[+\\-*/].*[0-9].*")) return null;
        try {
            double[] pos = {0};
            double v = expr(e, pos);
            if (pos[0] < e.length()) return null;
            String r = v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.format("%.4f", v);
            return "El resultado es " + r + ".";
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static double expr(String s, double[] i) {
        double v = term(s, i);
        while (i[0] < s.length()) {
            char c = s.charAt((int) i[0]);
            if (c != '+' && c != '-') break;
            i[0]++;
            v = c == '+' ? v + term(s, i) : v - term(s, i);
        }
        return v;
    }

    private static double term(String s, double[] i) {
        double v = factor(s, i);
        while (i[0] < s.length()) {
            char c = s.charAt((int) i[0]);
            if (c != '*' && c != '/') break;
            i[0]++;
            v = c == '*' ? v * factor(s, i) : v / factor(s, i);
        }
        return v;
    }

    private static double factor(String s, double[] i) {
        char c = s.charAt((int) i[0]);
        if (c == '-') {
            i[0]++;
            return -factor(s, i);
        }
        if (c == '(') {
            i[0]++;
            double v = expr(s, i);
            i[0]++;
            return v;
        }
        int ini = (int) i[0];
        while (i[0] < s.length() && (Character.isDigit(s.charAt((int) i[0])) || s.charAt((int) i[0]) == '.')) i[0]++;
        return Double.parseDouble(s.substring(ini, (int) i[0]));
    }
}
