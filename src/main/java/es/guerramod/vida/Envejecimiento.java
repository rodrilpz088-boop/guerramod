package es.guerramod.vida;

import es.guerramod.GuerraMod;
import es.guerramod.pueblo.Dni;
import es.guerramod.pueblo.Rol;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * El paso del tiempo:
 * <ul>
 *   <li>Edificios: los bloques expuestos al aire se van agrietando, cogen musgo, se ensucian, la madera se pudre y los
 *       cristales se rompen. Los constructores del pueblo y la paleta de restauración los arreglan.</li>
 *   <li>Aldeanos: 1 año de vida = 1 día de juego. Los niños crecen a los 14, a partir de 65 son ancianos (más lentos)
 *       y entre los 78 y los 98 mueren de viejos. El elixir de juventud les quita 20 años.</li>
 * </ul>
 * Se desactiva con /gamerule guerramodEnvejecimiento false.
 */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID)
public final class Envejecimiento {
    private Envejecimiento() {}

    public static final long DIAS_ANIO = 1;
    public static final int ADULTO = 14, ANCIANO = 65;
    private static final UUID LENTO = UUID.fromString("7d1a2b3c-4d5e-4f60-8a9b-0c1d2e3f5a01");
    public static GameRules.Key<GameRules.BooleanValue> REGLA;

    public static void iniciar() {
        REGLA = GameRules.register("guerramodEnvejecimiento", GameRules.Category.UPDATES, GameRules.BooleanValue.create(true));
    }

    // ------------------------------------------------------------------ edad de los aldeanos
    public static int edad(CompoundTag t, long hoy) {
        migrar(t, hoy);
        return (int) Math.max(0, (hoy - t.getLong("nacimiento")) / DIAS_ANIO);
    }

    public static String etapa(int edad) {
        return edad < ADULTO ? "niño" : edad < 18 ? "adolescente" : edad < ANCIANO ? "adulto" : "anciano";
    }

    /** Los DNI antiguos contaban años de 800 días: se pasa la edad al reloj de vida nuevo. */
    private static void migrar(CompoundTag t, long hoy) {
        if (t.getBoolean("vida2") || !t.contains("nacimiento")) return;
        long anios = Math.max(0, (hoy - t.getLong("nacimiento")) / 800L);
        t.putLong("nacimiento", hoy - anios * DIAS_ANIO);
        t.putBoolean("vida2", true);
    }

    public static void rejuvenecer(Villager v, int anios) {
        CompoundTag t = Dni.datos(v);
        long hoy = v.level().getDayTime() / 24000L;
        int e = edad(t, hoy);
        int nueva = Math.max(e < 18 ? e : 18, e - anios);
        t.putLong("nacimiento", hoy - (long) nueva * DIAS_ANIO);
        Dni.guardar(v, t);
    }

    @SubscribeEvent
    public static void tickAldeano(LivingEvent.LivingTickEvent e) {
        if (!(e.getEntity() instanceof Villager v) || !(v.level() instanceof ServerLevel l)) return;
        if ((v.tickCount + v.getId()) % 200 != 0 || !Dni.tiene(v)) return;
        CompoundTag t = Dni.datos(v);
        long hoy = l.getDayTime() / 24000L;
        int edad = edad(t, hoy);
        boolean vivir = l.getGameRules().getBoolean(REGLA);
        if (vivir) {
            if (edad < ADULTO) {
                if (!v.isBaby() || v.getAge() > -2400) v.setAge(-24000);
            } else if (v.isBaby()) {
                v.setAge(0);
            }
            AttributeInstance vel = v.getAttribute(Attributes.MOVEMENT_SPEED);
            if (vel != null) {
                boolean viejo = edad >= ANCIANO;
                if (viejo && vel.getModifier(LENTO) == null) {
                    vel.addTransientModifier(new AttributeModifier(LENTO, "guerramod_anciano", -0.35, AttributeModifier.Operation.MULTIPLY_TOTAL));
                } else if (!viejo && vel.getModifier(LENTO) != null) {
                    vel.removeModifier(LENTO);
                }
            }
            if (!t.contains("muerte")) t.putInt("muerte", 78 + l.random.nextInt(21));
            if (edad >= t.getInt("muerte")) {
                String n = Dni.nombreCompleto(t);
                for (ServerPlayer p : l.players()) {
                    if (p.distanceToSqr(v) < 96 * 96) {
                        p.sendSystemMessage(Component.literal("§7🕊 " + n + " ha fallecido de viejo a los " + edad + " años."));
                    }
                }
                l.sendParticles(ParticleTypes.CLOUD, v.getX(), v.getY() + 1, v.getZ(), 15, 0.3, 0.5, 0.3, 0.02);
                v.kill();
                return;
            }
            Dni.guardar(v, t);
        }
        if (Dni.rol(v) == Rol.CONSTRUCTOR && (v.tickCount + v.getId()) % 400 == 0) {
            RandomSource r = l.random;
            for (int i = 0; i < 40; i++) {
                BlockPos p = v.blockPosition().offset(r.nextInt(21) - 10, r.nextInt(12) - 3, r.nextInt(21) - 10);
                if (restaurar(l, p)) break;
            }
        }
    }

    // ------------------------------------------------------------------ edificios
    private static Map<Block, Block[]> viejo;
    private static Map<Block, Block> nuevo;

    private static Block mod(String n) {
        Block b = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(GuerraMod.MODID, n));
        return b == null ? Blocks.AIR : b;
    }

    private static synchronized void tablas() {
        if (viejo != null) return;
        Map<Block, Block[]> v = new HashMap<>();
        Map<Block, Block> n = new HashMap<>();
        Block podrida = mod("tablones_podridos");
        Block[][] pares = {
                {Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS},
                {Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE},
                {Blocks.DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS},
                {Blocks.DEEPSLATE_TILES, Blocks.CRACKED_DEEPSLATE_TILES},
                {Blocks.NETHER_BRICKS, Blocks.CRACKED_NETHER_BRICKS},
                {Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS},
                {Blocks.GLASS, mod("cristal_roto")},
                {Blocks.BRICKS, mod("ladrillo_viejo")},
                {mod("ladrillo_caravista"), mod("ladrillo_viejo")},
                {mod("gotele_blanco"), mod("gotele_sucio")},
                {mod("hormigon_pulido"), mod("hormigon_agrietado")},
                {mod("granito_avila"), mod("granito_musgo")},
                {Blocks.WHITE_CONCRETE, mod("gotele_sucio")},
                {Blocks.OAK_PLANKS, podrida}, {Blocks.SPRUCE_PLANKS, podrida}, {Blocks.BIRCH_PLANKS, podrida},
                {Blocks.JUNGLE_PLANKS, podrida}, {Blocks.ACACIA_PLANKS, podrida}, {Blocks.DARK_OAK_PLANKS, podrida},
                {Blocks.MANGROVE_PLANKS, podrida}, {Blocks.CHERRY_PLANKS, podrida},
        };
        for (Block[] par : pares) {
            if (par[0] == Blocks.AIR) continue;
            Block[] opciones = java.util.Arrays.stream(par, 1, par.length).filter(b -> b != Blocks.AIR).toArray(Block[]::new);
            if (opciones.length == 0) continue;
            v.put(par[0], opciones);
            for (Block o : opciones) n.putIfAbsent(o, par[0]);
        }
        nuevo = n;
        viejo = v;
    }

    public static boolean esViejo(BlockState s) {
        tablas();
        return nuevo.containsKey(s.getBlock());
    }

    /** Devuelve un bloque envejecido a su estado original. */
    public static boolean restaurar(ServerLevel l, BlockPos p) {
        tablas();
        Block b = nuevo.get(l.getBlockState(p).getBlock());
        if (b == null) return false;
        l.setBlock(p, b.defaultBlockState(), Block.UPDATE_ALL);
        l.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0);
        return true;
    }

    private static boolean expuesto(ServerLevel l, BlockPos p) {
        for (Direction d : Direction.values()) {
            if (l.getBlockState(p.relative(d)).isAir()) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void tickJugador(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer pl) || !(pl.level() instanceof ServerLevel l)) return;
        if ((pl.tickCount + pl.getId()) % 10 != 0 || !l.getGameRules().getBoolean(REGLA)) return;
        tablas();
        RandomSource r = l.random;
        for (int i = 0; i < 8; i++) {
            BlockPos p = pl.blockPosition().offset(r.nextInt(81) - 40, r.nextInt(33) - 12, r.nextInt(81) - 40);
            if (!l.isLoaded(p)) continue;
            BlockState s = l.getBlockState(p);
            Block[] op = viejo.get(s.getBlock());
            if (op == null || !expuesto(l, p) || r.nextFloat() > 0.2f) continue;
            if (s.is(BlockTags.PLANKS) && !l.canSeeSky(p.above()) && r.nextFloat() > 0.15f) continue; // a cubierto se pudre poco
            if (s.is(Blocks.GLASS) && r.nextFloat() > 0.25f) continue;
            Block nb = op.length > 1 && (l.isRainingAt(p.above()) || r.nextBoolean()) ? op[op.length - 1] : op[0];
            l.setBlock(p, nb.defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
