package es.guerramod.incendios;

import es.guerramod.entidades.AeronaveBase;
import es.guerramod.registro.ModEntidades;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Helicóptero de extinción con helibalde (bambi bucket). Llega volando, se queda quieto encima del fuego, baja y
 * vacía el balde (1.500 l) tres veces sobre los focos más cercanos, y luego se marcha.
 */
public class HelicopteroEntity extends AeronaveBase {
    @Nullable
    private BlockPos objetivo;
    private double altura;
    private int fase, contador, descargas;
    private Vec3 rumbo = new Vec3(0, 0, 1);

    public HelicopteroEntity(EntityType<? extends HelicopteroEntity> t, Level l) {
        super(t, l);
        setSalud(saludMaxima());
        noPhysics = true;
    }

    public HelicopteroEntity(Level l, Vec3 inicio, BlockPos objetivo, double altura) {
        this(ModEntidades.HELICOPTERO.get(), l);
        setPos(inicio.x, inicio.y, inicio.z);
        this.objetivo = objetivo;
        this.altura = altura;
        setColor(0xFFFFFF);
    }

    @Override
    public float saludMaxima() {
        return 60f;
    }

    private void mirar(Vec3 v) {
        if (v.x * v.x + v.z * v.z < 1.0E-4) return;
        float objetivoRot = (float) (Mth.atan2(v.z, v.x) * (180.0 / Math.PI)) - 90.0f;
        setYRot(Mth.approachDegrees(getYRot(), objetivoRot, 6f));
    }

    @Override
    public void tick() {
        super.tick();
        tickLerp();
        if (level().isClientSide) return;
        if (objetivo == null) {
            discard();
            return;
        }
        contador++;
        if (contador % 6 == 0) level().playSound(null, getX(), getY(), getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.HOSTILE, 3.0f, 1.6f);
        Vec3 sobre = new Vec3(objetivo.getX() + 0.5, altura, objetivo.getZ() + 0.5);
        Vec3 dm;
        if (fase == 0) {
            // llegar
            Vec3 d = sobre.subtract(position());
            Vec3 h = new Vec3(d.x, 0, d.z);
            if (h.length() < 2 || contador > 900) {
                fase = 1;
                contador = 0;
                dm = Vec3.ZERO;
            } else {
                rumbo = h.normalize();
                double vel = Math.min(0.75, h.length() * 0.05 + 0.1);
                dm = rumbo.scale(vel).add(0, Mth.clamp((altura - getY()) * 0.08, -0.25, 0.25), 0);
                setXRot(12);
            }
        } else if (fase == 1) {
            // estacionario: baja un poco, vacía el balde y busca el siguiente foco
            setXRot(0);
            double bajo = sueloBajo() + 10;
            dm = new Vec3(0, Mth.clamp((bajo - getY()) * 0.06, -0.15, 0.15), 0);
            if (contador > 40 && contador < 70) descargar();
            if (contador >= 90) {
                descargas++;
                contador = 0;
                if (descargas >= 3) fase = 2;
                else {
                    BlockPos otro = fuegoCerca(14);
                    if (otro != null) {
                        objetivo = otro;
                        fase = 0;
                    }
                }
            }
        } else {
            // marcharse
            dm = rumbo.scale(0.8).add(0, 0.2, 0);
            setXRot(10);
            if (contador > 240) discard();
        }
        if (fase != 1) mirar(dm);
        setDeltaMovement(dm);
        setPos(getX() + dm.x, getY() + dm.y, getZ() + dm.z);
    }

    private int sueloBajo() {
        return level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(getX()), (int) Math.floor(getZ()));
    }

    @Nullable
    private BlockPos fuegoCerca(int r) {
        BlockPos c = blockPosition();
        BlockPos mejor = null;
        double md = Double.MAX_VALUE;
        for (int dx = -r; dx <= r; dx += 2)
            for (int dz = -r; dz <= r; dz += 2) {
                int x = c.getX() + dx, z = c.getZ() + dz;
                int h = level().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = h - 2; y <= h + 1; y++) {
                    BlockPos q = new BlockPos(x, y, z);
                    if (Fuego.esFuego(level().getBlockState(q))) {
                        double d = dx * dx + dz * dz;
                        if (d < md) {
                            md = d;
                            mejor = q;
                        }
                    }
                }
            }
        return mejor;
    }

    private void descargar() {
        if (!(level() instanceof ServerLevel sl)) return;
        int suelo = sueloBajo();
        Vec3 abajo = new Vec3(getX(), suelo + 1, getZ());
        Fuego.apagarZona(sl, abajo, 5.5, 3000);
        Fuego.apagarZona(sl, abajo.add(0, 3, 0), 4.5, 0);
        double balde = getY() - 5;
        sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.WATER.defaultBlockState()), getX(), (balde + suelo) / 2, getZ(), 50,
                0.8, (balde - suelo) / 2.5, 0.8, 0.15);
        sl.sendParticles(ParticleTypes.SPLASH, getX(), suelo + 1, getZ(), 30, 3.5, 0.2, 3.5, 0.3);
        sl.sendParticles(ParticleTypes.CLOUD, getX(), suelo + 1.5, getZ(), 6, 3, 0.5, 3, 0.02);
        if (contador % 8 == 0) sl.playSound(null, getX(), suelo + 1, getZ(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 3f, 0.7f);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        super.readAdditionalSaveData(t);
        objetivo = t.contains("objetivo") ? BlockPos.of(t.getLong("objetivo")) : null;
        altura = t.getDouble("altura");
        fase = t.getInt("fase");
        contador = t.getInt("contador");
        descargas = t.getInt("descargas");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        super.addAdditionalSaveData(t);
        if (objetivo != null) t.putLong("objetivo", objetivo.asLong());
        t.putDouble("altura", altura);
        t.putInt("fase", fase);
        t.putInt("contador", contador);
        t.putInt("descargas", descargas);
    }
}
