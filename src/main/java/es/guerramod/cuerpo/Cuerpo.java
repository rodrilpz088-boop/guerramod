package es.guerramod.cuerpo;

import es.guerramod.GuerraMod;
import es.guerramod.red.Red;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Cuerpo del jugador: calorías, grasa y músculo.
 * <ul>
 *   <li>Comer suma calorías; andar, correr, nadar y el gimnasio las gastan.</li>
 *   <li>Sobran 3500 kcal → +1 % de grasa. Faltan 3500 kcal → −1 % de grasa (o músculo si ya no queda grasa).</li>
 *   <li>Entrenar (máquinas, saco, correr) con el estómago lleno convierte el entreno en músculo; el batido de
 *       proteínas lo acelera. Sin entrenar, el músculo se pierde poco a poco.</li>
 *   <li>Mucha grasa: vas más lento, saltas menos y te cansas antes; por encima del 85 % no puedes correr.
 *       Músculo: más fuerza, más vida y algo más de velocidad.</li>
 * </ul>
 * Se guarda en los datos persistentes del jugador (no se pierde al morir).
 */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID)
public final class Cuerpo {
    private Cuerpo() {}

    public static final float KCAL_POR_UNIDAD = 3500f, ENTRENO_POR_MUSCULO = 20f;
    private static final UUID VEL = UUID.fromString("5b0c3a5e-6a1e-4f43-9a51-0c1d2e3f4a01");
    private static final UUID FUERZA = UUID.fromString("5b0c3a5e-6a1e-4f43-9a51-0c1d2e3f4a02");
    private static final UUID VIDA = UUID.fromString("5b0c3a5e-6a1e-4f43-9a51-0c1d2e3f4a03");
    private static final Map<Player, Vec3> ULTIMA = new WeakHashMap<>();
    private static final Map<Player, float[]> ENVIADO = new WeakHashMap<>();

    // ------------------------------------------------------------------ datos
    public static CompoundTag datos(Player p) {
        CompoundTag per = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (!per.contains("guerramod_cuerpo")) {
            CompoundTag c = new CompoundTag();
            c.putFloat("grasa", 18);
            c.putFloat("musculo", 8);
            c.putFloat("kcal", 0);
            c.putFloat("entreno", 0);
            per.put("guerramod_cuerpo", c);
            p.getPersistentData().put(Player.PERSISTED_NBT_TAG, per);
        }
        return per.getCompound("guerramod_cuerpo");
    }

    public static float grasa(Player p) {
        return datos(p).getFloat("grasa");
    }

    public static float musculo(Player p) {
        return datos(p).getFloat("musculo");
    }

    /** Peso en kg a partir de la grasa y el músculo. */
    public static float peso(float grasa, float musculo) {
        return 58f + grasa * 0.62f + musculo * 0.22f;
    }

    public static void sumarKcal(Player p, float kcal) {
        CompoundTag c = datos(p);
        c.putFloat("kcal", c.getFloat("kcal") + kcal);
        convertir(p, c);
    }

    public static void entrenar(Player p, float puntos, float kcalGastadas) {
        CompoundTag c = datos(p);
        c.putFloat("entreno", c.getFloat("entreno") + puntos);
        c.putFloat("kcal", c.getFloat("kcal") - kcalGastadas);
        c.putLong("ultimoEntreno", p.level().getGameTime());
        convertir(p, c);
    }

    public static void proteina(Player p, int raciones) {
        CompoundTag c = datos(p);
        c.putInt("proteina", Math.min(9, c.getInt("proteina") + raciones));
    }

    private static void convertir(Player p, CompoundTag c) {
        float kcal = c.getFloat("kcal"), grasa = c.getFloat("grasa"), musculo = c.getFloat("musculo");
        while (kcal > KCAL_POR_UNIDAD) {
            kcal -= KCAL_POR_UNIDAD;
            grasa = Math.min(100, grasa + 1);
            if (p instanceof ServerPlayer sp) sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "§6Has engordado: grasa " + (int) grasa + " %"), true);
        }
        while (kcal < -KCAL_POR_UNIDAD) {
            kcal += KCAL_POR_UNIDAD;
            if (grasa > 4) grasa -= 1;
            else musculo = Math.max(0, musculo - 1);
        }
        float entreno = c.getFloat("entreno");
        int prot = c.getInt("proteina");
        float necesario = prot > 0 ? ENTRENO_POR_MUSCULO * 0.6f : ENTRENO_POR_MUSCULO;
        while (entreno >= necesario && kcal > -800 && musculo < 100) {
            entreno -= necesario;
            musculo = Math.min(100, musculo + 1);
            kcal -= 400;
            if (prot > 0) prot--;
            necesario = prot > 0 ? ENTRENO_POR_MUSCULO * 0.6f : ENTRENO_POR_MUSCULO;
            if (p instanceof ServerPlayer sp) sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "§a💪 ¡Más fuerte! Músculo " + (int) musculo), true);
        }
        c.putFloat("kcal", kcal);
        c.putFloat("grasa", grasa);
        c.putFloat("musculo", musculo);
        c.putFloat("entreno", entreno);
        c.putInt("proteina", prot);
    }

    // ------------------------------------------------------------------ eventos
    @SubscribeEvent
    public static void alComer(LivingEntityUseItemEvent.Finish e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        ItemStack st = e.getItem();
        if (st.getItem() instanceof ComidaItem c) {
            sumarKcal(p, c.kcal);
            if (c.proteina > 0) proteina(p, c.proteina);
            return;
        }
        FoodProperties f = st.getFoodProperties(p);
        if (f != null) sumarKcal(p, f.getNutrition() * 130f + f.getSaturationModifier() * 120f);
    }

    @SubscribeEvent
    public static void alSaltar(LivingEvent.LivingJumpEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        float g = p.level().isClientSide ? ClienteCuerpoDatos.grasa(p.getId()) : grasa(p);
        if (g > 60) {
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(v.x, v.y * (1 - Math.min(0.45, (g - 60) / 90.0)), v.z);
        }
    }

    @SubscribeEvent
    public static void alClonar(PlayerEvent.Clone e) {
        ENVIADO.remove(e.getEntity());
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p)) return;
        CompoundTag c = datos(p);
        float g = c.getFloat("grasa");
        if (g > 85 && p.isSprinting()) p.setSprinting(false);
        if (p.tickCount % 20 != 0) return;
        Vec3 ahora = p.position(), antes = ULTIMA.put(p, ahora);
        double dist = antes == null || p.isPassenger() || p.getAbilities().flying ? 0
                : Math.min(12, Math.hypot(ahora.x - antes.x, ahora.z - antes.z));
        float gasto = 1.0f + c.getFloat("musculo") * 0.012f + (float) dist * 0.25f;
        if (p.isSprinting()) {
            gasto += (float) dist * 0.35f;
            c.putFloat("entreno", c.getFloat("entreno") + 0.04f);
            c.putLong("ultimoEntreno", p.level().getGameTime());
        }
        if (p.isSwimming() || p.isInWater() && dist > 0.5) gasto += 3f;
        if (g > 50 && p.isSprinting()) p.causeFoodExhaustion(0.04f * (g - 50) / 10f);
        if (p.isCreative() || p.isSpectator()) gasto = 0;
        c.putFloat("kcal", c.getFloat("kcal") - gasto);
        // sin entrenar 15 minutos de juego, el músculo se va perdiendo
        long sin = p.level().getGameTime() - c.getLong("ultimoEntreno");
        if (sin > 18000 && p.tickCount % 1200 == 0 && c.getFloat("musculo") > 5) {
            c.putFloat("musculo", c.getFloat("musculo") - 0.5f);
        }
        convertir(p, c);
        aplicar(p, c.getFloat("grasa"), c.getFloat("musculo"));
        sincronizar(p, c);
    }

    private static void modificador(LivingEntity p, net.minecraft.world.entity.ai.attributes.Attribute a, UUID id, String n,
                                    double v, AttributeModifier.Operation op) {
        AttributeInstance at = p.getAttribute(a);
        if (at == null) return;
        AttributeModifier m = at.getModifier(id);
        if (m != null && Math.abs(m.getAmount() - v) < 1e-4) return;
        if (m != null) at.removeModifier(id);
        if (Math.abs(v) > 1e-4) at.addTransientModifier(new AttributeModifier(id, n, v, op));
    }

    private static void aplicar(ServerPlayer p, float g, float m) {
        double vel = m * 0.0008 - (g > 45 ? Math.min(0.48, (g - 45) / 100.0 * 0.85) : 0);
        modificador(p, Attributes.MOVEMENT_SPEED, VEL, "guerramod_cuerpo_vel", vel, AttributeModifier.Operation.MULTIPLY_TOTAL);
        modificador(p, Attributes.ATTACK_DAMAGE, FUERZA, "guerramod_cuerpo_fuerza", m * 0.06, AttributeModifier.Operation.ADDITION);
        double vida = Math.floor(m / 20) * 2 - (g > 70 ? Math.floor((g - 70) / 15) * 2 : 0);
        modificador(p, Attributes.MAX_HEALTH, VIDA, "guerramod_cuerpo_vida", vida, AttributeModifier.Operation.ADDITION);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    private static void sincronizar(ServerPlayer p, CompoundTag c) {
        float[] v = {c.getFloat("grasa"), c.getFloat("musculo"), c.getFloat("kcal"), c.getFloat("entreno")};
        float[] a = ENVIADO.get(p);
        if (a != null && Math.abs(a[0] - v[0]) < 0.01 && Math.abs(a[1] - v[1]) < 0.01 && Math.abs(a[2] - v[2]) < 40
                && Math.abs(a[3] - v[3]) < 0.5 && p.tickCount % 200 != 0) return;
        ENVIADO.put(p, v);
        Red.CANAL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p),
                new Red.SyncCuerpo(p.getId(), v[0], v[1], v[2], v[3]));
    }
}
