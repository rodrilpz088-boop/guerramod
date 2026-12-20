package es.guerramod.cuerpo;

import es.guerramod.bloques.hogar.MuebleBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Máquinas del gimnasio: cada uso es una serie de 5 segundos que gasta calorías y suma entreno. */
public final class Gimnasio {
    private Gimnasio() {}

    public static InteractionResult usar(Level level, BlockPos pos, Player p, MuebleBlock.Accion a) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (a == MuebleBlock.Accion.BASCULA) {
            bascula(p);
            return InteractionResult.CONSUME;
        }
        long ahora = level.getGameTime();
        var c = Cuerpo.datos(p);
        if (ahora - c.getLong("ultimaSerie") < 100) {
            p.displayClientMessage(Component.literal("§7Descansa un poco entre series..."), true);
            return InteractionResult.CONSUME;
        }
        if (p.getFoodData().getFoodLevel() <= 4) {
            p.displayClientMessage(Component.literal("§cNo tienes energía para entrenar: come algo primero"), true);
            return InteractionResult.CONSUME;
        }
        c.putLong("ultimaSerie", ahora);
        String nombre;
        float entreno, kcal;
        switch (a) {
            case CINTA -> { nombre = "Cinta de correr (cardio)"; entreno = 3; kcal = 190; }
            case BICI -> { nombre = "Bicicleta estática (cardio)"; entreno = 3; kcal = 160; }
            case REMO -> { nombre = "Remo"; entreno = 5; kcal = 150; }
            case PRESS -> { nombre = "Press de banca"; entreno = 8; kcal = 90; }
            case MANCUERNAS -> { nombre = "Mancuernas"; entreno = 7; kcal = 80; }
            case DOMINADAS -> { nombre = "Dominadas"; entreno = 8; kcal = 100; }
            default -> { nombre = "Saco de boxeo"; entreno = 5; kcal = 170; }
        }
        float grasa = Cuerpo.grasa(p);
        if (grasa > 70) entreno *= 0.7f; // con mucho sobrepeso cuesta más
        Cuerpo.entrenar(p, entreno, kcal);
        p.causeFoodExhaustion(3.0f);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 6, false, false));
        if (level instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.SPLASH, p.getX(), p.getY() + 1.6, p.getZ(), 12, 0.3, 0.2, 0.3, 0.05);
            sl.playSound(null, pos, a == MuebleBlock.Accion.SACO ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.ARMOR_EQUIP_IRON,
                    SoundSource.PLAYERS, 0.6f, 0.8f + level.random.nextFloat() * 0.3f);
        }
        var d = Cuerpo.datos(p);
        p.displayClientMessage(Component.literal("§e🏋 " + nombre + ": §f-" + (int) kcal + " kcal · entreno "
                + (int) d.getFloat("entreno") + "/" + (int) Cuerpo.ENTRENO_POR_MUSCULO + " · músculo " + (int) d.getFloat("musculo")), true);
        return InteractionResult.CONSUME;
    }

    public static void bascula(Player p) {
        var c = Cuerpo.datos(p);
        float g = c.getFloat("grasa"), m = c.getFloat("musculo");
        float kg = Cuerpo.peso(g, m);
        String estado = g < 10 ? "§bmuy delgado" : g < 25 ? "§aen forma" : g < 45 ? "§esobrepeso ligero"
                : g < 70 ? "§6sobrepeso" : "§cobesidad (te cuesta moverte)";
        p.sendSystemMessage(Component.literal("§l⚖ Báscula: §r" + String.format("%.1f", kg) + " kg · grasa " + (int) g
                + " % · músculo " + (int) m + " · " + estado));
        p.sendSystemMessage(Component.literal("§7Balance de hoy: " + (int) c.getFloat("kcal") + " kcal · entreno "
                + (int) c.getFloat("entreno") + "/" + (int) Cuerpo.ENTRENO_POR_MUSCULO
                + (c.getInt("proteina") > 0 ? " · proteína en reserva: " + c.getInt("proteina") : "")));
    }
}
