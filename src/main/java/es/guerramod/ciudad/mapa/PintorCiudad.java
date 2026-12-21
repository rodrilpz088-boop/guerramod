package es.guerramod.ciudad.mapa;

import es.guerramod.ciudad.Plano;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;

/** Construye un chunk de ciudad columna a columna a partir de un {@link Mapa} (durante la generación del mundo). */
public final class PintorCiudad {
    private PintorCiudad() {}

    private static final Direction[] DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final BlockState AIRE = Blocks.AIR.defaultBlockState();

    /** Bloques del mod (con repuesto vanilla), resueltos una sola vez. */
    private static final class B {
        static final BlockState ASFALTO = Plano.mod("asfalto", Blocks.GRAY_CONCRETE);
        static final BlockState ACERA = Plano.mod("acera", Blocks.SMOOTH_STONE);
        static final BlockState ADOQUIN = Plano.mod("adoquin_granito", Blocks.STONE_BRICKS);
        static final BlockState GRANITO = Plano.mod("granito_avila", Blocks.STONE_BRICKS);
        static final BlockState APARC = Plano.mod("asfalto_aparcamiento", Blocks.GRAY_CONCRETE);
        static final BlockState BICI = Plano.mod("asfalto_bici", Blocks.RED_CONCRETE);
        static final BlockState GRES = Plano.mod("gres_gris", Blocks.SMOOTH_STONE);
        static final BlockState HORMIGON = Plano.mod("hormigon_pulido", Blocks.LIGHT_GRAY_CONCRETE);
        static final BlockState LADRILLO = Plano.mod("ladrillo_caravista", Blocks.BRICKS);
        static final BlockState GOTELE = Plano.mod("gotele_blanco", Blocks.WHITE_CONCRETE);
        static final BlockState PARQUET = Plano.mod("parquet_roble", Blocks.OAK_PLANKS);
        static final BlockState TEJA = Plano.mod("teja_arabe", Blocks.BRICKS);
        static final BlockState LED = Plano.mod("led_techo", Blocks.GLOWSTONE);
        static final BlockState POSTE = Plano.mod("poste_senal", Blocks.IRON_BARS);
        static final BlockState FAROLA_AVILA = Plano.mod("farola_fernandina", Blocks.LANTERN);
        static final BlockState FAROLA_MODERNA = Plano.mod("farola_moderna", Blocks.LANTERN);
        static final BlockState BANCO = Plano.mod("banco_publico", Blocks.SPRUCE_SLAB);
        // carretera
        static final BlockState ASFALTO_LOSA = Plano.mod("asfalto_losa", Blocks.SMOOTH_STONE_SLAB);
        static final BlockState ACERA_LOSA = Plano.mod("acera_losa", Blocks.SMOOTH_STONE_SLAB);
        static final BlockState ADOQUIN_LOSA = Plano.mod("adoquin_granito_losa", Blocks.STONE_BRICK_SLAB);
        static final BlockState GRANITO_LOSA = Plano.mod("granito_avila_losa", Blocks.STONE_BRICK_SLAB);
        static final BlockState GRES_LOSA = Plano.mod("gres_gris_losa", Blocks.SMOOTH_STONE_SLAB);
        static final BlockState LINEA = Plano.mod("asfalto_linea", Blocks.WHITE_CONCRETE);
        static final BlockState LINEA_CONT = Plano.mod("asfalto_linea_continua", Blocks.WHITE_CONCRETE);
        static final BlockState CEBRA = Plano.mod("paso_cebra", Blocks.WHITE_CONCRETE);
        static final BlockState BORDILLO = Plano.mod("bordillo", Blocks.SMOOTH_STONE);
        static final BlockState SEMAFORO = Plano.mod("semaforo", Blocks.IRON_BARS);
        static final BlockState MARQUESINA = Plano.mod("marquesina_bus", Blocks.IRON_BARS);
        static final BlockState GUARDARRAIL = Plano.mod("guardarrail", Blocks.IRON_BARS);
        // fachadas y tejados
        static final BlockState MONO_CREMA = Plano.mod("monocapa_crema", Blocks.SMOOTH_SANDSTONE);
        static final BlockState MONO_SALMON = Plano.mod("monocapa_salmon", Blocks.WHITE_TERRACOTTA);
        static final BlockState MONO_GRIS = Plano.mod("monocapa_gris", Blocks.LIGHT_GRAY_CONCRETE);
        static final BlockState LADRILLO_ROJO = Plano.mod("ladrillo_visto_rojo", Blocks.BRICKS);
        static final BlockState MAMPOSTERIA = Plano.mod("piedra_mamposteria", Blocks.COBBLESTONE);
        static final BlockState SILLAR = Plano.mod("granito_sillar", Blocks.STONE_BRICKS);
        static final BlockState ZOCALO = Plano.mod("zocalo_granito", Blocks.POLISHED_ANDESITE);
        static final BlockState AZOTEA = Plano.mod("azotea", Blocks.SMOOTH_STONE);
        static final BlockState CHAPA = Plano.mod("chapa_nave", Blocks.LIGHT_GRAY_CONCRETE);
        static final BlockState CHAPA_TECHO = Plano.mod("chapa_cubierta", Blocks.GRAY_CONCRETE);
        static final BlockState VENTANA = Plano.mod("ventana_persiana", Blocks.GLASS);
        static final BlockState VENTANA_MADERA = Plano.mod("ventana_casco_antiguo", Blocks.GLASS);
        static final BlockState ESCAPARATE = Plano.mod("escaparate", Blocks.GLASS);
        static final BlockState TOLDO = Plano.mod("toldo", Blocks.RED_CARPET);
        static final BlockState TEJA_ESCALERA = Plano.mod("teja_arabe_escalera", Blocks.BRICK_STAIRS);
        static final BlockState CHIMENEA = Plano.mod("chimenea", Blocks.BRICKS);
    }

    private static long hash(int x, int z, int sal) {
        long h = x * 0x9E3779B97F4A7C15L + z * 0xC2B2AE3D27D4EB4FL + sal * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 29);
    }

    private static int dado(int x, int z, int sal, int caras) {
        return (int) Math.floorMod(hash(x, z, sal), (long) caras);
    }

    /**
     * @param plano true en el mundo llano de Ávila (capa de piedra hasta y=59); false en mundos normales,
     *              donde se nivela el terreno y se despeja lo que haya encima.
     */
    private static final java.util.concurrent.atomic.AtomicLong CHUNKS = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong NANOS = new java.util.concurrent.atomic.AtomicLong();

    public static void pintar(WorldGenLevel l, ChunkPos cp, Mapa mapa, boolean plano) {
        long t0 = System.nanoTime();
        try {
            pintarChunk(l, cp, mapa, plano);
        } catch (RuntimeException e) {
            // nunca dejar el mundo colgado por un fallo al construir la ciudad: se salta lo que falte de este chunk
            es.guerramod.GuerraMod.LOGGER.error("Ciudad: fallo en el chunk {} {}", cp.x, cp.z, e);
        } finally {
            long dt = System.nanoTime() - t0;
            long n = CHUNKS.incrementAndGet(), total = NANOS.addAndGet(dt);
            if (dt > 400_000_000L) {
                es.guerramod.GuerraMod.LOGGER.warn("Ciudad: el chunk {} {} ha tardado {} ms", cp.x, cp.z, dt / 1_000_000);
            }
            if (n % 200 == 0) {
                es.guerramod.GuerraMod.LOGGER.info("Ciudad: {} chunks generados, {} ms de media", n, total / n / 1_000_000.0);
            }
        }
    }

    private static void pintarChunk(WorldGenLevel l, ChunkPos cp, Mapa mapa, boolean plano) {
        Columna c = new Columna();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int minY = l.getMinBuildHeight() + 4, maxY = l.getMaxBuildHeight() - 48;
        int aldeano = dado(cp.x, cp.z, 77, 6) == 0 ? dado(cp.x, cp.z, 78, 256) : -1;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                mapa.columna(x, z, c);
                if (!c.activa) continue;
                int natural = plano ? 59 : sueloNatural(l, p, x, z);
                int g = c.mezcla > 0 ? Math.round(c.y + (natural - c.y) * c.mezcla) : c.y;
                g = Math.max(minY, Math.min(maxY, g));
                boolean interior = lx >= 2 && lx <= 13 && lz >= 2 && lz <= 13;
                columna(l, p, x, z, g, natural, plano, c, interior, mapa, cp);
                if (lx * 16 + lz == aldeano && c.obj == 0 && (c.suelo == Columna.ACERA || c.suelo == Columna.PLAZA
                        || c.suelo == Columna.EMPEDRADO || c.suelo == Columna.PARQUE)) {
                    aldeano(l, x, g + 1, z);
                }
            }
        }
    }

    private static int sueloNatural(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z) {
        int y = l.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;
        int fondo = Math.max(l.getMinBuildHeight(), y - 48);
        for (; y > fondo; y--) {
            BlockState s = l.getBlockState(p.set(x, y, z));
            if (s.isAir() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.canBeReplaced() || !s.getFluidState().isEmpty()) continue;
            return y;
        }
        return y;
    }

    private static void set(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int y, int z, BlockState s) {
        l.setBlock(p.set(x, y, z), s, Block.UPDATE_CLIENTS);
    }

    private static void columna(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, int natural, boolean plano,
                                Columna c, boolean interior, Mapa mapa, ChunkPos cp) {
        // despejar lo que sobre (árboles, colinas) en mundos normales
        if (!plano) {
            int tope = l.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
            for (int y = g + 1; y <= tope; y++) {
                if (!l.getBlockState(p.set(x, y, z)).isAir()) l.setBlock(p, AIRE, Block.UPDATE_CLIENTS);
            }
        }
        // rellenar el terreno hasta la altura de la calle
        int desde = plano ? 60 : Math.min(natural + 1, g - 3);
        BlockState sub = subsuelo(c.suelo);
        for (int y = desde; y < g; y++) set(l, p, x, y, z, y < g - 3 ? Blocks.STONE.defaultBlockState() : sub);
        set(l, p, x, g, z, superficie(c, x, z));
        if (c.medio && c.obj == 0) { // media altura: la calle sube suave en vez de a escalones
            BlockState lo = losa(c.suelo);
            if (lo != null) set(l, p, x, g + 1, z, lo);
        }
        if (c.suelo == Columna.AGUA) {
            set(l, p, x, g - 1, z, Blocks.WATER.defaultBlockState());
            set(l, p, x, g - 2, z, Blocks.SAND.defaultBlockState());
            return;
        }
        switch (c.suelo) {
            case Columna.EDIFICIO -> {
                if (c.alto > 0) edificio(l, p, x, z, g, c, mapa, cp);
            }
            case Columna.MURALLA -> muralla(l, p, x, z, g, c);
            case Columna.CULTIVO -> set(l, p, x, g + 1, z, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, dado(x, z, 5, 8)));
            case Columna.CAMPO -> vegetacion(l, p, x, z, g, interior, 500, 14, 150, false);
            case Columna.PARQUE -> vegetacion(l, p, x, z, g, interior, 32, 7, 35, false);
            case Columna.BOSQUE -> vegetacion(l, p, x, z, g, interior, 9, 5, 400, true);
            case Columna.MATORRAL -> {
                if (dado(x, z, 9, 9) == 0) set(l, p, x, g + 1, z, hoja(Blocks.OAK_LEAVES));
                else vegetacion(l, p, x, z, g, interior, 90, 6, 300, false);
            }
            case Columna.CEMENTERIO -> {
                if (Math.floorMod(x, 3) == 0 && Math.floorMod(z, 4) == 1) set(l, p, x, g + 1, z, Blocks.ANDESITE_WALL.defaultBlockState());
                else if (interior && dado(x, z, 10, 70) == 0) arbol(l, p, x, z, g, true, 7);
            }
            case Columna.PLAZA -> {
                if (c.obj == 0 && !c.moderna && Math.floorMod(x, 14) == 0 && Math.floorMod(z, 14) == 0) farola(l, p, x, z, g, false);
            }
            default -> { }
        }
        switch (c.obj) {
            case Columna.FAROLA -> farola(l, p, x, z, g, c.moderna);
            case Columna.ARBOL -> {
                if (interior) arbol(l, p, x, z, g, false, 4 + dado(x, z, 11, 3));
                else set(l, p, x, g + 1, z, hoja(Blocks.OAK_LEAVES));
            }
            case Columna.BANCO -> set(l, p, x, g + 1, z, B.BANCO);
            case Columna.CARRIL -> carril(l, p, x, z, g, mapa);
            case Columna.SEMAFORO -> {
                for (int k = 1; k <= 2; k++) set(l, p, x, g + k, z, B.POSTE);
                set(l, p, x, g + 3, z, orientar(B.SEMAFORO, c.dir));
            }
            case Columna.PARADA -> {
                BlockState m = orientar(B.MARQUESINA, c.dir);
                if (m.hasProperty(es.guerramod.bloques.hogar.MuebleAltoBlock.HALF)) {
                    set(l, p, x, g + 1, z, m.setValue(es.guerramod.bloques.hogar.MuebleAltoBlock.HALF, DoubleBlockHalf.LOWER));
                    set(l, p, x, g + 2, z, m.setValue(es.guerramod.bloques.hogar.MuebleAltoBlock.HALF, DoubleBlockHalf.UPPER));
                } else {
                    set(l, p, x, g + 1, z, m);
                }
            }
            case Columna.GUARDARRAIL -> set(l, p, x, g + 1, z, orientar(B.GUARDARRAIL, c.dir));
            case Columna.MURO -> {
                BlockState m = dado(x >> 4, z >> 4, 50, 3) == 0 ? B.LADRILLO : B.MAMPOSTERIA;
                set(l, p, x, g + 1, z, m);
                set(l, p, x, g + 2, z, m);
            }
            case Columna.VALLA -> {
                set(l, p, x, g + 1, z, Blocks.IRON_BARS.defaultBlockState());
                set(l, p, x, g + 2, z, Blocks.IRON_BARS.defaultBlockState());
            }
            case Columna.SETO -> {
                set(l, p, x, g + 1, z, hoja(Blocks.OAK_LEAVES));
                set(l, p, x, g + 2, z, hoja(Blocks.OAK_LEAVES));
            }
            case Columna.CATENARIA -> {
                for (int k = 1; k <= 7; k++) set(l, p, x, g + k, z, Blocks.IRON_BARS.defaultBlockState());
                set(l, p, x, g + 8, z, Blocks.CHAIN.defaultBlockState());
            }
            default -> { }
        }
        if (c.puente >= 0) puente(l, p, x, z, g, c, mapa);
        if (c.tunel >= 0) tunel(l, p, x, z, g, c, mapa);
    }

    // ------------------------------------------------------------------ tren, túneles y puentes
    private static final Columna VEC = new Columna();

    /** Altura de la base de los carriles de una columna (en el suelo, en un túnel o en un puente), o MIN si no hay vía. */
    private static int[] basesCarril(Columna k) {
        int[] r = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        if (k.obj == Columna.CARRIL) r[0] = k.y;
        if (k.tunel >= 0 && (k.tunelTipo & 63) == Columna.VIA_TREN) r[1] = Math.min(k.tunel, k.y);
        if (k.puente >= 0 && (k.puenteTipo & 63) == Columna.VIA_TREN) r[2] = Math.max(k.puente, k.y);
        return r;
    }

    private static void carril(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int base, Mapa mapa) {
        int[][] off = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}}; // N E S O
        boolean[] une = new boolean[4];
        int[] dh = new int[4];
        synchronized (VEC) {
            for (int d = 0; d < 4; d++) {
                mapa.columna(x + off[d][0], z + off[d][1], VEC);
                for (int b : basesCarril(VEC)) {
                    if (b != Integer.MIN_VALUE && Math.abs(b - base) <= 1) {
                        une[d] = true;
                        dh[d] = b - base;
                        break;
                    }
                }
            }
        }
        boolean ns = une[0] || une[2], eo = une[1] || une[3];
        net.minecraft.world.level.block.state.properties.RailShape forma;
        boolean recta = false;
        if (ns && !eo) {
            forma = dh[0] == 1 ? net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_NORTH
                    : dh[2] == 1 ? net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_SOUTH
                    : net.minecraft.world.level.block.state.properties.RailShape.NORTH_SOUTH;
            recta = dh[0] != 1 && dh[2] != 1;
        } else if (eo && !ns) {
            forma = dh[1] == 1 ? net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_EAST
                    : dh[3] == 1 ? net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_WEST
                    : net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST;
            recta = dh[1] != 1 && dh[3] != 1;
        } else if (une[0] && une[1]) {
            forma = net.minecraft.world.level.block.state.properties.RailShape.NORTH_EAST;
        } else if (une[0] && une[3]) {
            forma = net.minecraft.world.level.block.state.properties.RailShape.NORTH_WEST;
        } else if (une[2] && une[1]) {
            forma = net.minecraft.world.level.block.state.properties.RailShape.SOUTH_EAST;
        } else if (une[2] && une[3]) {
            forma = net.minecraft.world.level.block.state.properties.RailShape.SOUTH_WEST;
        } else {
            forma = net.minecraft.world.level.block.state.properties.RailShape.NORTH_SOUTH;
        }
        if (recta && Math.floorMod(x * 3 + z * 7, 12) == 0) { // carril impulsor para que las vagonetas no se paren
            set(l, p, x, base, z, Blocks.REDSTONE_BLOCK.defaultBlockState());
            set(l, p, x, base + 1, z, Blocks.POWERED_RAIL.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.PoweredRailBlock.SHAPE, forma)
                    .setValue(net.minecraft.world.level.block.PoweredRailBlock.POWERED, true));
        } else {
            set(l, p, x, base + 1, z, Blocks.RAIL.defaultBlockState().setValue(net.minecraft.world.level.block.RailBlock.SHAPE, forma));
        }
    }

    private static BlockState tablero(int tipo) {
        return switch (tipo & 63) {
            case Columna.VIA, Columna.VIA_TREN -> Blocks.GRAVEL.defaultBlockState();
            case Columna.EMPEDRADO -> B.ADOQUIN;
            case Columna.ACERA -> B.ACERA;
            default -> B.ASFALTO;
        };
    }

    private static void puente(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, Columna c, Mapa mapa) {
        int t = c.puenteTipo;
        boolean tren = (t & 63) == Columna.VIA_TREN || (t & 63) == Columna.VIA;
        int pd = Math.max(c.puente, g);
        if (pd > g + 1 && (t & 0x80) != 0) {
            for (int y = g + 1; y < pd; y++) set(l, p, x, y, z, B.HORMIGON); // pilar
        }
        set(l, p, x, pd, z, tren && (t & 63) != Columna.VIA_TREN ? B.HORMIGON : tablero(t));
        if ((t & 0x40) != 0) {
            set(l, p, x, pd + 1, z, tren ? Blocks.IRON_BARS.defaultBlockState() : Blocks.STONE_BRICK_WALL.defaultBlockState());
        } else if ((t & 63) == Columna.VIA_TREN) {
            carril(l, p, x, z, pd, mapa);
        }
    }

    private static void tunel(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, Columna c, Mapa mapa) {
        int t = c.tunelTipo;
        boolean tren = (t & 63) == Columna.VIA_TREN || (t & 63) == Columna.VIA;
        int ft = Math.min(c.tunel, g);
        int h = tren ? 6 : 4;
        int techo = Math.max(g + (c.suelo == Columna.EDIFICIO ? c.alto : 0), ft + h);
        for (int y = ft + 1; y <= ft + h && y <= techo; y++) set(l, p, x, y, z, AIRE);
        set(l, p, x, ft, z, tablero(t));
        boolean cubierto = ft + h < g;
        if (cubierto) {
            set(l, p, x, ft + h + 1, z, Blocks.STONE.defaultBlockState());
            if (Math.floorMod(x * 7 + z * 13, 9) == 0) set(l, p, x, ft + h, z, B.LED);
        }
        if ((t & 63) == Columna.VIA_TREN) carril(l, p, x, z, ft, mapa);
    }

    private static BlockState subsuelo(int suelo) {
        return switch (suelo) {
            case Columna.AGUA -> Blocks.SAND.defaultBlockState();
            case Columna.VIA -> Blocks.GRAVEL.defaultBlockState();
            case Columna.MURALLA, Columna.ROCA -> Blocks.STONE.defaultBlockState();
            default -> Blocks.DIRT.defaultBlockState();
        };
    }

    private static BlockState superficie(Columna c, int x, int z) {
        return switch (c.suelo) {
            case Columna.CALLE -> B.ASFALTO;
            case Columna.LINEA -> c.moderna ? Blocks.WHITE_CONCRETE.defaultBlockState()
                    : Math.floorMod(c.dirF == 0 ? z : x, 6) < 3 ? orientar(B.LINEA, c.dirF == 0 ? 0 : 1) : B.ASFALTO;
            case Columna.LINEA_CONT -> orientar(B.LINEA_CONT, c.dirF == 0 ? 0 : 1);
            case Columna.CEBRA -> c.moderna ? Blocks.WHITE_CONCRETE.defaultBlockState() : orientar(B.CEBRA, c.dirF == 0 ? 0 : 1);
            case Columna.BORDILLO -> orientar(B.BORDILLO, c.dirF);
            case Columna.ACERA -> B.ACERA;
            case Columna.EMPEDRADO -> B.ADOQUIN;
            case Columna.PLAZA, Columna.ESCALONES -> B.GRANITO;
            case Columna.AGUA -> Blocks.WATER.defaultBlockState();
            case Columna.CULTIVO -> Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
            case Columna.VIA -> Blocks.GRAVEL.defaultBlockState();
            case Columna.APARCAMIENTO -> B.APARC;
            case Columna.TIERRA -> Blocks.DIRT_PATH.defaultBlockState();
            case Columna.INDUSTRIAL -> B.HORMIGON;
            case Columna.PATIO -> B.GRES;
            case Columna.BICI -> B.BICI;
            case Columna.ROCA -> dado(x, z, 3, 3) == 0 ? Blocks.STONE.defaultBlockState() : Blocks.ANDESITE.defaultBlockState();
            case Columna.PISTA -> Blocks.RED_TERRACOTTA.defaultBlockState();
            case Columna.MURALLA -> c.obj == Columna.ARCO ? B.ADOQUIN : B.GRANITO;
            case Columna.EDIFICIO -> c.borde ? muro(c.mat) : (c.mat == Columna.INDUS || c.mat == Columna.HORMIGON ? B.GRES : B.PARQUET);
            default -> Blocks.GRASS_BLOCK.defaultBlockState();
        };
    }

    /** Gira un bloque orientable del mod (0 = norte, 1 = este, 2 = sur, 3 = oeste). */
    private static BlockState orientar(BlockState s, int dir) {
        if (s.hasProperty(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING)) {
            return s.setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, DIRS[dir & 3]);
        }
        return s;
    }

    /** Losa para la media altura de las calles en cuesta (null = en este suelo no se pone). */
    private static BlockState losa(int suelo) {
        return switch (suelo) {
            case Columna.CALLE, Columna.LINEA, Columna.LINEA_CONT, Columna.CEBRA, Columna.APARCAMIENTO -> B.ASFALTO_LOSA;
            case Columna.ACERA, Columna.BORDILLO -> B.ACERA_LOSA;
            case Columna.EMPEDRADO -> B.ADOQUIN_LOSA;
            case Columna.PLAZA, Columna.ESCALONES -> B.GRANITO_LOSA;
            case Columna.PATIO -> B.GRES_LOSA;
            default -> null;
        };
    }

    private static BlockState muro(int mat) {
        return switch (mat) {
            case Columna.MONO_CREMA -> B.MONO_CREMA;
            case Columna.MONO_SALMON -> B.MONO_SALMON;
            case Columna.MONO_GRIS -> B.MONO_GRIS;
            case Columna.LADRILLO_ROJO -> B.LADRILLO_ROJO;
            case Columna.MAMPOSTERIA -> B.MAMPOSTERIA;
            case Columna.SILLAR -> B.SILLAR;
            case Columna.CHAPA -> B.CHAPA;
            case Columna.GRANITO -> B.GRANITO;
            case Columna.LADRILLO -> B.LADRILLO;
            case Columna.GOTELE -> B.GOTELE;
            case Columna.HORMIGON, Columna.CRISTAL -> B.HORMIGON;
            case Columna.TERRACOTA -> Blocks.WHITE_TERRACOTTA.defaultBlockState();
            case Columna.INDUS -> Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
            case Columna.CALENA -> Blocks.SMOOTH_SANDSTONE.defaultBlockState();
            case Columna.MADERA -> Blocks.SPRUCE_PLANKS.defaultBlockState();
            default -> B.GOTELE;
        };
    }

    private static boolean viejo(int mat) {
        return mat == Columna.GRANITO || mat == Columna.SILLAR || mat == Columna.MAMPOSTERIA || mat == Columna.CALENA;
    }

    private static boolean dentro(ChunkPos cp, int x, int z) {
        return x >= cp.getMinBlockX() && x <= cp.getMaxBlockX() && z >= cp.getMinBlockZ() && z <= cp.getMaxBlockZ();
    }

    private static void edificio(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, Columna c, Mapa mapa, ChunkPos cp) {
        int a = c.alto;
        boolean nave = c.mat == Columna.INDUS || c.mat == Columna.CHAPA;
        BlockState muro = muro(c.mat);
        BlockState suelo = nave || c.mat == Columna.HORMIGON ? B.GRES : B.PARQUET;
        BlockState vidrio = c.mat == Columna.CRISTAL ? Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState() : Blocks.GLASS.defaultBlockState();
        BlockState ventana = c.moderna || nave ? vidrio : viejo(c.mat) ? B.VENTANA_MADERA : B.VENTANA;
        boolean luz = Math.floorMod(x, 5) == 2 && Math.floorMod(z, 5) == 2;
        boolean ventanaAqui = viejo(c.mat) ? Math.floorMod(x + z, 4) == 1 : Math.floorMod(x + z, 3) != 0;
        Direction fuera = DIRS[c.dirF];
        int fx = x + fuera.getStepX(), fz = z + fuera.getStepZ();
        boolean puedeFuera = c.borde && !c.moderna && dentro(cp, fx, fz);
        // balcones en las fachadas que dan a la calle de los bloques de pisos
        boolean balcon = puedeFuera && c.aCalle && !c.nave && !nave && a >= 10 && c.mat != Columna.CRISTAL
                && Math.floorMod(x + z, 6) >= 1 && Math.floorMod(x + z, 6) <= 2;
        boolean zocalo = c.borde && !c.moderna && !nave && c.mat != Columna.CRISTAL && c.mat != Columna.HORMIGON && !c.comercial;
        for (int k = 1; k <= a; k++) {
            BlockState s;
            if (c.borde) {
                if (c.obj == Columna.PUERTA && k <= 2) s = puerta(k, c.dir, c.moderna);
                else if (k == a) s = c.teja ? B.TEJA : muro;
                else if (c.comercial && k <= 2) s = B.ESCAPARATE;
                else if (c.mat == Columna.CRISTAL) s = k % 3 == 0 ? muro : vidrio;
                else if (balcon && k >= 4 && k % 3 != 0) s = vidrio; // puerta acristalada al balcón
                else if (k % 3 == 2 && ventanaAqui && !c.nave) s = ventana;
                else if (c.nave && k >= 3 && k < a - 1 && ventanaAqui && k % 4 != 0) s = vidrio;
                else if (k == 1 && zocalo) s = B.ZOCALO;
                else s = muro;
            } else {
                if (k == a) s = c.teja ? B.TEJA : nave ? B.CHAPA_TECHO : B.AZOTEA;
                else if (c.obj == Columna.ESCALERA) s = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, DIRS[c.dir]);
                else if (!c.nave && k % 3 == 0) s = suelo;
                else if (luz && (c.nave ? k == a - 1 : k % 3 == 2)) s = B.LED;
                else s = AIRE;
            }
            set(l, p, x, g + k, z, s);
        }
        // balcones: losa y barandilla por fuera de cada planta
        if (balcon) {
            for (int k = 3; k < a - 1; k += 3) {
                if (l.getBlockState(p.set(fx, g + k, fz)).isAir() && l.getBlockState(p.set(fx, g + k + 1, fz)).isAir()) {
                    set(l, p, fx, g + k, fz, B.GRES_LOSA);
                    set(l, p, fx, g + k + 1, fz, Blocks.IRON_BARS.defaultBlockState());
                }
            }
        }
        // toldos sobre los escaparates
        if (c.comercial && puedeFuera && c.obj != Columna.PUERTA && Math.floorMod(x + z, 4) == 0
                && l.getBlockState(p.set(fx, g + 3, fz)).isAir()) {
            set(l, p, fx, g + 3, fz, orientar(B.TOLDO, (c.dirF + 2) & 3));
        }
        if (c.obj == Columna.PUERTA && a >= 4) rotulo(l, p, x, z, g, c.dir, mapa.rotulo(x, z), cp);
        int arriba = g + a;
        if (c.teja) {
            for (int j = 1; j <= c.tejado; j++) set(l, p, x, g + a + j, z, B.TEJA);
            arriba = g + a + c.tejado;
            if (c.escalon && !c.moderna) { // teja en escalera: el tejado sube suave hacia la cumbrera
                set(l, p, x, arriba, z, B.TEJA_ESCALERA.hasProperty(net.minecraft.world.level.block.StairBlock.FACING)
                        ? B.TEJA_ESCALERA.setValue(net.minecraft.world.level.block.StairBlock.FACING, DIRS[c.sube]) : B.TEJA);
            }
        } else if (c.borde && a >= 4) {
            set(l, p, x, g + a + 1, z, muro);
        }
        if (c.chimenea) {
            set(l, p, x, arriba + 1, z, B.LADRILLO);
            set(l, p, x, arriba + 2, z, B.CHIMENEA);
        }
    }

    /** Rótulo luminoso con el nombre del comercio, fábrica o monumento, encima de la puerta. */
    private static void rotulo(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, int dir, String texto, ChunkPos cp) {
        if (texto == null || texto.isBlank()) return;
        Direction d = DIRS[dir];
        int sx = x + d.getStepX(), sz = z + d.getStepZ();
        if (sx < cp.getMinBlockX() || sx > cp.getMaxBlockX() || sz < cp.getMinBlockZ() || sz > cp.getMaxBlockZ()) return;
        BlockPos pos = new BlockPos(sx, g + 3, sz);
        if (!l.getBlockState(pos).isAir()) return;
        l.setBlock(pos, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(net.minecraft.world.level.block.WallSignBlock.FACING, d),
                Block.UPDATE_CLIENTS);
        if (l.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity s) {
            java.util.List<String> lineas = new java.util.ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (String w : texto.split(" ")) {
                if (cur.length() + w.length() + 1 > 15 && cur.length() > 0) {
                    lineas.add(cur.toString());
                    cur = new StringBuilder();
                }
                if (cur.length() > 0) cur.append(' ');
                cur.append(w.length() > 15 ? w.substring(0, 15) : w);
            }
            if (cur.length() > 0) lineas.add(cur.toString());
            net.minecraft.world.level.block.entity.SignText st = new net.minecraft.world.level.block.entity.SignText();
            int ini = lineas.size() >= 4 ? 0 : (4 - lineas.size()) / 2;
            for (int i = 0; i < Math.min(4, lineas.size()); i++) {
                st = st.setMessage(ini + i, net.minecraft.network.chat.Component.literal(lineas.get(i)));
            }
            st = st.setColor(net.minecraft.world.item.DyeColor.WHITE).setHasGlowingText(true);
            // durante la generación el cartel aún no tiene mundo: se carga como datos (setText avisaría al mundo y fallaría)
            net.minecraft.nbt.CompoundTag tag = s.saveWithoutMetadata();
            net.minecraft.world.level.block.entity.SignText.DIRECT_CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, st)
                    .result().ifPresent(n -> tag.put("front_text", n));
            tag.putBoolean("is_waxed", true);
            s.load(tag);
        }
    }

    private static BlockState puerta(int k, int dir, boolean moderna) {
        Block b = moderna ? Blocks.IRON_DOOR : Blocks.SPRUCE_DOOR;
        return b.defaultBlockState().setValue(DoorBlock.FACING, DIRS[dir].getOpposite())
                .setValue(DoorBlock.HALF, k == 1 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
    }

    private static void muralla(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, Columna c) {
        int a = Math.max(4, c.alto);
        for (int k = 1; k <= a; k++) {
            set(l, p, x, g + k, z, c.obj == Columna.ARCO && k <= 4 ? AIRE : B.GRANITO);
        }
        if (c.borde && Math.floorMod(x + z, 2) == 0) set(l, p, x, g + a + 1, z, B.GRANITO);
    }

    private static void farola(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, boolean moderna) {
        for (int k = 1; k <= 3; k++) set(l, p, x, g + k, z, B.POSTE);
        set(l, p, x, g + 4, z, moderna ? B.FAROLA_MODERNA : B.FAROLA_AVILA);
    }

    private static BlockState hoja(Block b) {
        return b.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    private static void vegetacion(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, boolean interior,
                                   int arboles, int hierba, int flores, boolean pinos) {
        if (interior && dado(x, z, 20, arboles) == 0) {
            arbol(l, p, x, z, g, pinos && dado(x, z, 21, 3) != 0, 4 + dado(x, z, 22, 3));
        } else if (dado(x, z, 23, hierba) == 0) {
            set(l, p, x, g + 1, z, Blocks.GRASS.defaultBlockState());
        } else if (dado(x, z, 24, flores) == 0) {
            Block[] f = {Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY};
            set(l, p, x, g + 1, z, f[dado(x, z, 25, f.length)].defaultBlockState());
        }
    }

    /** Árbol hecho a mano que cabe dentro del chunk (de 2 a 13), para no cortarse con el chunk vecino. */
    private static void arbol(WorldGenLevel l, BlockPos.MutableBlockPos p, int x, int z, int g, boolean pino, int h) {
        BlockState tronco = (pino ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG).defaultBlockState();
        BlockState hojas = hoja(pino ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES);
        if (pino) h += 2;
        for (int k = 1; k <= h; k++) set(l, p, x, g + k, z, tronco);
        int top = g + h;
        for (int dy = -3; dy <= 1; dy++) {
            int r = pino ? (dy <= -2 ? 2 : dy <= 0 ? 1 : 0) : (dy == 1 ? 1 : 2);
            if (!pino && dy < -1) continue;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (r == 2 && Math.abs(dx) == 2 && Math.abs(dz) == 2 && dado(x + dx, z + dz, 30 + dy, 2) == 0) continue;
                    if (dx == 0 && dz == 0 && dy < 1) continue;
                    p.set(x + dx, top + dy, z + dz);
                    if (l.getBlockState(p).isAir()) l.setBlock(p, hojas, Block.UPDATE_CLIENTS);
                }
            }
        }
        set(l, p, x, top + 1, z, hojas);
    }

    private static void aldeano(WorldGenLevel l, int x, int y, int z) {
        Villager v = EntityType.VILLAGER.create(l.getLevel());
        if (v == null) return;
        BlockPos pos = new BlockPos(x, y, z);
        v.moveTo(x + 0.5, y, z + 0.5, dado(x, z, 40, 360), 0);
        v.finalizeSpawn(l, l.getCurrentDifficultyAt(pos), MobSpawnType.STRUCTURE, null, null);
        v.setPersistenceRequired();
        l.addFreshEntityWithPassengers(v);
    }
}
