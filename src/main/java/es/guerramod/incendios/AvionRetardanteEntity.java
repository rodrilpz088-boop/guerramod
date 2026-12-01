package es.guerramod.incendios;

import es.guerramod.registro.ModEntidades;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Avión anfibio de retardante: en vez de agua suelta una cortina de retardante rojo (fosfato amónico) en una franja
 * larga. Apaga lo que pilla y deja el terreno pintado de rojo, que no arde: sirve para cortar el avance del fuego.
 */
public class AvionRetardanteEntity extends HidroavionEntity {
    private static final DustParticleOptions ROJO = new DustParticleOptions(new Vector3f(0.85f, 0.12f, 0.1f), 2.5f);

    public AvionRetardanteEntity(EntityType<? extends HidroavionEntity> t, Level l) {
        super(t, l);
    }

    public AvionRetardanteEntity(Level level, Vec3 inicio, BlockPos objetivo, double altura, Player quien) {
        super(ModEntidades.AVION_RETARDANTE.get(), level, inicio, objetivo, altura, quien);
        setColor(0xFFFFFF);
    }

    @Override
    protected int duracionDescarga() {
        return 48;
    }

    @Override
    protected void soltar() {
        if (!(level() instanceof ServerLevel sl)) return;
        int x = (int) Math.floor(getX()), z = (int) Math.floor(getZ());
        int suelo = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        Vec3 abajo = new Vec3(getX(), suelo + 1, getZ());
        Fuego.apagarZona(sl, abajo, 4.0, 2400);
        var ret = BloquesIncendio.RETARDANTE.get().defaultBlockState();
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz > 17 || sl.random.nextInt(5) == 0) continue;
                RetardanteBlock.cubrir(sl, x + dx, z + dz, ret);
            }
        sl.sendParticles(ROJO, getX(), (getY() + suelo) / 2.0, getZ(), 90, 1.6, (getY() - suelo) / 2.5, 1.6, 0.05);
        sl.sendParticles(ROJO, getX(), suelo + 1.2, getZ(), 50, 3.5, 0.4, 3.5, 0.05);
        if (getContador() % 6 == 0) sl.playSound(null, getX(), suelo + 1, getZ(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 4.0f, 0.4f);
    }
}
