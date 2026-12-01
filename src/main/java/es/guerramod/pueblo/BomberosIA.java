package es.guerramod.pueblo;

import es.guerramod.GuerraMod;
import es.guerramod.incendios.Fuego;
import es.guerramod.registro.ModSonidos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Los aldeanos bomberos trabajan solos: cada uno vigila unos 28 bloques a su alrededor, corre al fuego más cercano,
 * no huye (llevan traje ignífugo) y lo apaga con la manguera a unos 8 bloques, foco a foco, hasta que no queda nada.
 */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BomberosIA {
    private BomberosIA() {}

    private static final Map<UUID, BlockPos> FOCO = new HashMap<>();

    private static BlockPos buscar(ServerLevel l, Villager v, int r) {
        BlockPos c = v.blockPosition();
        BlockPos mejor = null;
        double md = Double.MAX_VALUE;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                int x = c.getX() + dx, z = c.getZ() + dz;
                if (!l.isLoaded(new BlockPos(x, c.getY(), z))) continue;
                int h = l.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                int y0 = Math.min(h - 2, c.getY() - 3), y1 = Math.max(h + 1, c.getY() + 4);
                for (int y = y0; y <= y1; y++) {
                    BlockPos q = new BlockPos(x, y, z);
                    var s = l.getBlockState(q);
                    if (Fuego.esFuego(s) && !s.is(Blocks.CAMPFIRE) && !s.is(Blocks.SOUL_CAMPFIRE)) {
                        double d = dx * dx + dz * dz + (y - c.getY()) * (y - c.getY());
                        if (d < md) {
                            md = d;
                            mejor = q;
                        }
                    }
                }
            }
        return mejor;
    }

    @SubscribeEvent
    public static void tick(LivingEvent.LivingTickEvent e) {
        if (!(e.getEntity() instanceof Villager v) || v.level().isClientSide() || v.isBaby()) return;
        if (!Dni.tiene(v) || Dni.rol(v) != Rol.BOMBERO) return;
        ServerLevel l = (ServerLevel) v.level();
        BlockPos foco = FOCO.get(v.getUUID());
        if (v.tickCount % 30 == 0 || (foco != null && !Fuego.esFuego(l.getBlockState(foco)))) {
            foco = buscar(l, v, 28);
            if (foco == null) FOCO.remove(v.getUUID());
            else FOCO.put(v.getUUID(), foco);
        }
        if (foco == null) return;
        // traje ignífugo y sin miedo
        if (v.tickCount % 80 == 0) v.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 120, 0, true, false));
        Brain<Villager> b = v.getBrain();
        b.eraseMemory(MemoryModuleType.HURT_BY);
        b.eraseMemory(MemoryModuleType.HURT_BY_ENTITY);
        b.eraseMemory(MemoryModuleType.NEAREST_HOSTILE);
        Vec3 f = Vec3.atCenterOf(foco);
        double d = v.distanceToSqr(f);
        if (d > 7 * 7) {
            if (v.tickCount % 10 == 0) b.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(foco, 0.75f, 5));
            return;
        }
        // a distancia de manguera: para, apunta y echa agua
        b.eraseMemory(MemoryModuleType.WALK_TARGET);
        v.getNavigation().stop();
        v.getLookControl().setLookAt(f);
        Vec3 o = v.getEyePosition().add(0, -0.4, 0);
        Vec3 dir = f.subtract(o);
        if (v.tickCount % 2 == 0) {
            int pasos = (int) Math.max(3, dir.length() * 2);
            for (int i = 1; i <= pasos; i++) {
                double t = i / (double) pasos;
                Vec3 pt = o.add(dir.scale(t)).add(0, Math.sin(t * Math.PI) * 0.8, 0);
                l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.WATER.defaultBlockState()), pt.x, pt.y, pt.z, 1, 0.05, 0.05, 0.05, 0.02);
            }
            l.sendParticles(ParticleTypes.SPLASH, f.x, f.y, f.z, 6, 0.6, 0.3, 0.6, 0.1);
        }
        if (v.tickCount % 8 == 0) {
            v.swing(InteractionHand.MAIN_HAND);
            Fuego.apagarZona(l, f, 3.2, 1800);
        }
        if (v.tickCount % 12 == 0) l.playSound(null, v.blockPosition(), ModSonidos.MANGUERA.get(), SoundSource.NEUTRAL, 0.8f, 1.0f);
    }
}
