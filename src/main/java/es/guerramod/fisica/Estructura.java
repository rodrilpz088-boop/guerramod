package es.guerramod.fisica;

import es.guerramod.GuerraMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.WeakHashMap;

/**
 * Gravedad estructural. Cada material de construcción aguanta un vano (bloques en voladizo desde un apoyo):
 * cristal y lana casi nada, madera 5, ladrillo 5, piedra 3, hormigón 7, vigas de acero 16. Lo que se queda sin apoyo
 * suficiente se cae y se rompe al llegar al suelo. Los bloques de contención funcionan como cimentación.
 * Solo se calcula alrededor de los bloques que se ponen, se rompen o explotan (nunca se recorre el mundo).
 * Se desactiva con /gamerule guerramodGravedadEstructural false.
 */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID)
public final class Estructura {
    private Estructura() {}

    public static GameRules.Key<GameRules.BooleanValue> REGLA;

    public static void iniciar() {
        REGLA = GameRules.register("guerramodGravedadEstructural", GameRules.Category.UPDATES, GameRules.BooleanValue.create(true));
    }

    private static final int MAX_NODOS = 900, MAX_COLA = 6000, POR_TICK = 24, CIMIENTO = 24;
    private static final Map<ServerLevel, LinkedHashSet<BlockPos>> PENDIENTES = new WeakHashMap<>();
    private static final List<FallingBlockEntity> CAYENDO = new ArrayList<>();
    private static final Map<Block, Integer> CACHE = new HashMap<>();

    // ------------------------------------------------------------------ materiales
    /** Vano que aguanta el material (bloques), 0 = no le afecta la gravedad estructural, -1 = cimentación. */
    public static int vano(BlockState s) {
        Block b = s.getBlock();
        Integer v = CACHE.get(b);
        if (v == null) {
            v = calcularVano(s);
            CACHE.put(b, v);
        }
        return v;
    }

    private static int calcularVano(BlockState s) {
        Block b = s.getBlock();
        if (b instanceof EstructuralBlock e) return e.vano;
        if (b instanceof EstructuralPilarBlock e) return e.vano;
        if (s.hasBlockEntity()) return 0;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(b);
        if (id == null) return 0;
        String n = id.getPath();
        if (id.getNamespace().equals(GuerraMod.MODID)) {
            if (n.startsWith("ladrillo_")) return 5;
            return 0;
        }
        if (!id.getNamespace().equals("minecraft") || n.contains("carpet") || n.contains("pane") && !n.contains("glass")) return 0;
        if (n.contains("glass")) return 3;
        if (n.endsWith("_wool")) return 3;
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_STAIRS)) return 5;
        if (n.endsWith("_concrete")) return 7;
        if (n.equals("iron_block")) return 9;
        if (n.startsWith("cobblestone") || n.startsWith("mossy_cobblestone")) return 3;
        if (n.contains("brick") || n.contains("tiles")) return 5;
        if (n.contains("glazed_terracotta")) return 2;
        if (n.contains("terracotta")) return 3;
        if (n.contains("sandstone")) return 2;
        if (n.startsWith("quartz") || n.equals("smooth_quartz")) return 5;
        return 0;
    }

    /** Materiales débiles: no transmiten bien el peso hacia arriba (cristal, lana). */
    public static boolean debil(BlockState s) {
        String n = String.valueOf(ForgeRegistries.BLOCKS.getKey(s.getBlock()));
        return n.contains("glass") || n.endsWith("_wool");
    }

    private static boolean apoyo(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced() && vano(s) == 0;
    }

    // ------------------------------------------------------------------ eventos
    private static void encolar(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl) || !sl.getGameRules().getBoolean(REGLA)) return;
        LinkedHashSet<BlockPos> q = PENDIENTES.computeIfAbsent(sl, k -> new LinkedHashSet<>());
        if (q.size() < MAX_COLA) q.add(pos.immutable());
    }

    private static void vecinos(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) encolar(level, pos.relative(d));
    }

    @SubscribeEvent
    public static void alRomper(BlockEvent.BreakEvent e) {
        if (e.getLevel() instanceof Level l) vecinos(l, e.getPos());
    }

    @SubscribeEvent
    public static void alPoner(BlockEvent.EntityPlaceEvent e) {
        if (e.getLevel() instanceof Level l) encolar(l, e.getPos());
    }

    @SubscribeEvent
    public static void alExplotar(ExplosionEvent.Detonate e) {
        int n = 0;
        for (BlockPos p : e.getAffectedBlocks()) {
            if (n++ > 300) break;
            vecinos(e.getLevel(), p);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel l)) return;
        romperAterrizados(l);
        LinkedHashSet<BlockPos> q = PENDIENTES.get(l);
        if (q == null || q.isEmpty()) return;
        Iterator<BlockPos> it = q.iterator();
        for (int i = 0; i < POR_TICK && it.hasNext(); i++) {
            BlockPos p = it.next();
            it.remove();
            if (l.isLoaded(p)) revisar(l, p);
        }
    }

    // ------------------------------------------------------------------ cálculo
    /** Comprueba la estructura conectada a {@code inicio} y tira lo que no se sostiene. */
    public static void revisar(ServerLevel l, BlockPos inicio) {
        if (vano(l.getBlockState(inicio)) == 0) return;
        Map<BlockPos, Integer> nodos = new HashMap<>();
        ArrayDeque<BlockPos> cola = new ArrayDeque<>();
        nodos.put(inicio, 0);
        cola.add(inicio);
        while (!cola.isEmpty()) {
            BlockPos p = cola.poll();
            for (Direction d : Direction.values()) {
                BlockPos v = p.relative(d);
                if (nodos.containsKey(v) || !l.isLoaded(v)) continue;
                if (vano(l.getBlockState(v)) != 0) {
                    if (nodos.size() >= MAX_NODOS) return; // estructura enorme: no se toca
                    nodos.put(v, 0);
                    cola.add(v);
                }
            }
        }
        // apoyos: cimentación, suelo debajo, o pared firme al lado
        PriorityQueue<long[]> pq = new PriorityQueue<>((a, b) -> Long.compare(b[1], a[1]));
        Map<BlockPos, Integer> estab = new HashMap<>();
        for (BlockPos p : nodos.keySet()) {
            BlockState s = l.getBlockState(p);
            int v = vano(s);
            int base = 0;
            if (v < 0) base = CIMIENTO;
            else if (p.getY() <= l.getMinBuildHeight() + 1 || apoyo(l.getBlockState(p.below()))) base = v;
            else {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockState w = l.getBlockState(p.relative(d));
                    if (apoyo(w) && w.isCollisionShapeFullBlock(l, p.relative(d))) {
                        base = Math.max(1, v - 1);
                        break;
                    }
                }
            }
            if (base > 0) {
                estab.put(p, base);
                pq.add(new long[]{p.asLong(), base});
            }
        }
        while (!pq.isEmpty()) {
            long[] e = pq.poll();
            BlockPos p = BlockPos.of(e[0]);
            int s = (int) e[1];
            if (estab.getOrDefault(p, 0) > s) continue;
            BlockState st = l.getBlockState(p);
            boolean deb = debil(st);
            for (Direction d : Direction.values()) {
                if (d == Direction.DOWN) continue; // nada cuelga de lo de abajo
                BlockPos q = p.relative(d);
                if (!nodos.containsKey(q)) continue;
                int vq = vano(l.getBlockState(q));
                int vqa = vq < 0 ? CIMIENTO : vq;
                int cand = d == Direction.UP ? (deb ? Math.min(vqa, s - 1) : vqa) : Math.min(s - 1, vqa);
                if (cand > estab.getOrDefault(q, 0)) {
                    estab.put(q, cand);
                    pq.add(new long[]{q.asLong(), cand});
                }
            }
        }
        int caidos = 0;
        for (BlockPos p : nodos.keySet()) {
            if (estab.getOrDefault(p, 0) > 0) continue;
            if (caidos++ > 400) break;
            derrumbar(l, p);
        }
        if (caidos > 0) {
            l.playSound(null, inicio, caidos > 12 ? SoundEvents.GENERIC_EXPLODE : SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS,
                    Math.min(2f, 0.6f + caidos / 20f), 0.6f);
        }
    }

    private static void derrumbar(ServerLevel l, BlockPos p) {
        BlockState s = l.getBlockState(p);
        l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                12, 0.4, 0.4, 0.4, 0.05);
        FallingBlockEntity f = FallingBlockEntity.fall(l, p, s);
        f.setHurtsEntities(debil(s) ? 0.5f : 1.5f, 30);
        f.dropItem = false;
        CAYENDO.add(f);
        for (Direction d : Direction.values()) encolar(l, p.relative(d));
    }

    /** Lo que cae se rompe al llegar al suelo (y a veces suelta el material). */
    private static void romperAterrizados(ServerLevel l) {
        if (CAYENDO.isEmpty()) return;
        Iterator<FallingBlockEntity> it = CAYENDO.iterator();
        while (it.hasNext()) {
            FallingBlockEntity f = it.next();
            if (f.level() != l) continue;
            if (!f.isRemoved()) {
                if (f.tickCount > 600) {
                    f.discard();
                    it.remove();
                }
                continue;
            }
            it.remove();
            if (f.getRemovalReason() != Entity.RemovalReason.DISCARDED) continue;
            BlockPos p = f.blockPosition();
            BlockState s = f.getBlockState();
            if (l.getBlockState(p).is(s.getBlock())) {
                boolean suelta = !debil(s) && l.random.nextFloat() < 0.35f;
                l.destroyBlock(p, suelta);
                l.sendParticles(ParticleTypes.POOF, p.getX() + 0.5, p.getY() + 0.3, p.getZ() + 0.5, 4, 0.3, 0.1, 0.3, 0.02);
            }
        }
    }
}
