package es.guerramod.ciudad.mapa;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ciudades que aparecen solas en los mundos nuevos: cuadrícula de manzanas con calles asfaltadas, aceras,
 * pasos de cebra, farolas, árboles, parques, plazas, rascacielos en el centro, bloques de pisos y chalés en las afueras.
 * El mundo se divide en celdas de {@link #CELDA} bloques y en cada una puede haber una ciudad si el terreno es llano.
 */
public final class MapaCiudades implements Mapa {
    public static final int CELDA = 1280, MARGEN = 32, MANZANA = 44, CALLE = 12;
    public static final float PROBABILIDAD = 0.38f;

    public record Ciudad(int cx, int cz, int r, int y, long sem) {
        public boolean toca(ChunkPos cp) {
            int mx = Math.max(cp.getMinBlockX(), Math.min(cx, cp.getMaxBlockX()));
            int mz = Math.max(cp.getMinBlockZ(), Math.min(cz, cp.getMaxBlockZ()));
            long dx = mx - cx, dz = mz - cz;
            long lim = r + MARGEN;
            return dx * dx + dz * dz <= lim * lim;
        }
    }

    private static final Map<Long, Optional<Ciudad>> CACHE = new ConcurrentHashMap<>();

    /** La ciudad de la celda que contiene el chunk, o null si allí no hay. */
    public static Ciudad de(WorldGenLevel l, ChunkGenerator gen, ChunkPos cp) {
        int celX = Math.floorDiv(cp.getMiddleBlockX(), CELDA), celZ = Math.floorDiv(cp.getMiddleBlockZ(), CELDA);
        long semilla = l.getSeed();
        long clave = semilla * 0x9E3779B97F4A7C15L + (((long) celX) << 32 ^ (celZ & 0xffffffffL));
        Optional<Ciudad> o = CACHE.get(clave);
        if (o == null) {
            if (CACHE.size() > 50000) CACHE.clear();
            o = Optional.ofNullable(calcular(l, gen, semilla, celX, celZ));
            CACHE.put(clave, o);
        }
        return o.orElse(null);
    }

    private static Ciudad calcular(WorldGenLevel l, ChunkGenerator gen, long semilla, int celX, int celZ) {
        Random r = new Random(semilla ^ (celX * 341873128712L) ^ (celZ * 132897987541L) ^ 0x6A09E667F3BCC909L);
        if (r.nextFloat() > PROBABILIDAD) return null;
        int cx = celX * CELDA + 340 + r.nextInt(CELDA - 680);
        int cz = celZ * CELDA + 340 + r.nextInt(CELDA - 680);
        int radio = 150 + r.nextInt(140);
        ServerLevel sl = l.getLevel();
        if (sl == null) return null;
        RandomState rs = sl.getChunkSource().randomState();
        int mar = gen.getSeaLevel();
        Holder<Biome> b = gen.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(cx), QuartPos.fromBlock(mar + 8),
                QuartPos.fromBlock(cz), rs.sampler());
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_BEACH)
                || b.is(BiomeTags.IS_MOUNTAIN) || b.is(BiomeTags.IS_HILL) || b.is(BiomeTags.IS_BADLANDS)
                || b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP) || b.is(Biomes.JUNGLE) || b.is(Biomes.BAMBOO_JUNGLE)) {
            return null;
        }
        int[] h = new int[13];
        h[0] = gen.getBaseHeight(cx, cz, Heightmap.Types.OCEAN_FLOOR_WG, l, rs);
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6, d = (i % 2 == 0 ? 0.8 : 0.45) * radio;
            h[i + 1] = gen.getBaseHeight(cx + (int) (Math.cos(a) * d), cz + (int) (Math.sin(a) * d), Heightmap.Types.OCEAN_FLOOR_WG, l, rs);
        }
        for (int v : h) if (v <= mar || Math.abs(v - h[0]) > 20) return null;
        int[] ord = h.clone();
        Arrays.sort(ord);
        return new Ciudad(cx, cz, radio, ord[6] + 1, r.nextLong());
    }

    private final Ciudad c;

    public MapaCiudades(Ciudad c) {
        this.c = c;
    }

    private static long mezclar(long a, long b, long d) {
        long h = a * 0x9E3779B97F4A7C15L + b * 0xC2B2AE3D27D4EB4FL + d * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 29);
    }

    @Override
    public void columna(int x, int z, Columna k) {
        k.limpiar();
        double dx = x - c.cx, dz = z - c.cz;
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > c.r + MARGEN) return;
        k.activa = true;
        k.moderna = true;
        k.y = c.y;
        if (d > c.r) { // talud suave entre la ciudad y el campo
            double t = (d - c.r) / MARGEN;
            k.mezcla = (float) (t * t * (3 - 2 * t));
            return;
        }
        int u = Math.floorMod(x - c.cx, MANZANA), v = Math.floorMod(z - c.cz, MANZANA);
        boolean ns = u < CALLE, eo = v < CALLE;
        if (ns && eo) { // cruce
            boolean au = u < 2 || u >= CALLE - 2, av = v < 2 || v >= CALLE - 2;
            k.suelo = au && av ? Columna.ACERA : Columna.CALLE;
            if (au && av && u == 0 && v == 0) k.obj = Columna.FAROLA;
            return;
        }
        if (ns || eo) {
            calle(k, ns ? u : v, ns ? v : u);
            return;
        }
        int lx = Math.floorDiv(x - c.cx, MANZANA), lz = Math.floorDiv(z - c.cz, MANZANA);
        long h = mezclar(c.sem, lx, lz);
        int a = u - CALLE, b = v - CALLE; // 0..31 dentro de la manzana
        double mx = c.cx + lx * MANZANA + CALLE + 16 - c.cx, mz = c.cz + lz * MANZANA + CALLE + 16 - c.cz;
        double dl = Math.sqrt(mx * mx + mz * mz) / c.r;
        if (dl > 0.92) { // manzanas a medio hacer en el borde: solares con hierba
            k.suelo = Columna.CAMPO;
            return;
        }
        int tipo = (int) Math.floorMod(h, 13L);
        if (tipo == 0) { // parque
            k.suelo = (a == 15 || a == 16 || b == 15 || b == 16) ? Columna.TIERRA : Columna.PARQUE;
            if (k.suelo == Columna.TIERRA && (a + b) % 9 == 0) k.obj = Columna.FAROLA;
            else if ((a == 14 || a == 17) && b % 7 == 3) k.obj = Columna.BANCO;
            return;
        }
        if (tipo == 1 && dl < 0.55) { // plaza
            k.suelo = Columna.PLAZA;
            if (a % 10 == 5 && b % 10 == 5) k.obj = Columna.FAROLA;
            else if (a % 10 == 0 && b % 10 == 0) k.obj = Columna.ARBOL;
            else if (a % 10 == 5 && b % 10 == 2) k.obj = Columna.BANCO;
            return;
        }
        int sx = a / 16, sz = b / 16, sa = a % 16, sb = b % 16;
        long hs = mezclar(h, sx, sz);
        boolean casa = dl > 0.72;
        int a0 = casa ? 3 : 1, a1 = casa ? 12 : 14, b0 = a0, b1 = a1;
        if (sa < a0 || sa > a1 || sb < b0 || sb > b1) {
            k.suelo = casa ? Columna.CAMPO : Columna.PATIO;
            if (casa && sa == 1 && sb == 13) k.obj = Columna.ARBOL;
            return;
        }
        int plantas;
        int r100 = (int) Math.floorMod(hs >>> 8, 100L);
        if (dl < 0.22) {
            plantas = 8 + (int) Math.floorMod(hs >>> 16, 18L);
            k.mat = r100 < 45 ? Columna.CRISTAL : r100 < 75 ? Columna.HORMIGON : Columna.GOTELE;
        } else if (dl < 0.5) {
            plantas = 4 + (int) Math.floorMod(hs >>> 16, 5L);
            k.mat = r100 < 40 ? Columna.LADRILLO : r100 < 65 ? Columna.GOTELE : r100 < 85 ? Columna.TERRACOTA : Columna.HORMIGON;
        } else if (!casa) {
            plantas = 3 + (int) Math.floorMod(hs >>> 16, 3L);
            k.mat = r100 < 50 ? Columna.LADRILLO : r100 < 80 ? Columna.GOTELE : Columna.CALENA;
            k.teja = (hs & 3) == 0;
        } else {
            plantas = 2;
            k.mat = r100 < 50 ? Columna.GOTELE : r100 < 85 ? Columna.LADRILLO : Columna.CALENA;
            k.teja = true;
        }
        k.suelo = Columna.EDIFICIO;
        k.alto = plantas * 3 + 1;
        k.borde = sa == a0 || sa == a1 || sb == b0 || sb == b1;
        int dist = Math.min(Math.min(sa - a0, a1 - sa), Math.min(sb - b0, b1 - sb));
        k.tejado = k.teja ? Math.min((dist + 1) / 2, 4) : 0;
        int medio = (b0 + b1) / 2;
        if (sx == 0 && sa == a0 && sb == medio) {
            k.obj = Columna.PUERTA;
            k.dir = 3;
        } else if (sx == 1 && sa == a1 && sb == medio) {
            k.obj = Columna.PUERTA;
            k.dir = 1;
        } else if (plantas > 1 && sb == b1 - 1 && sa == (sx == 0 ? a1 - 1 : a0 + 1)) {
            k.obj = Columna.ESCALERA;
            k.dir = sx == 0 ? 3 : 1; // pegada a la pared del fondo
        }
    }

    /** Calle: {@code t} = distancia transversal (0..11), {@code l} = posición a lo largo (12..43). */
    private static void calle(Columna k, int t, int l) {
        if (t < 2 || t >= CALLE - 2) {
            k.suelo = Columna.ACERA;
            if (t == CALLE - 2 && l % 15 == 7) k.obj = Columna.FAROLA;
            else if (t == 1 && l % 15 == 0) k.obj = Columna.ARBOL;
            return;
        }
        boolean cebra = l < CALLE + 3 || l >= MANZANA - 3;
        if (cebra) k.suelo = t % 2 == 0 ? Columna.CEBRA : Columna.CALLE;
        else if (t == 5 && l % 6 < 3) k.suelo = Columna.LINEA;
        else k.suelo = Columna.CALLE;
    }
}
