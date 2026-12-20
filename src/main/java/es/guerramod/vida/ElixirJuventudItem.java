package es.guerramod.vida;

import es.guerramod.pueblo.Dni;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Elixir de juventud: un aldeano rejuvenece 20 años (nunca baja de 18 si ya era adulto). */
public class ElixirJuventudItem extends Item {
    public ElixirJuventudItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack st, Player p, LivingEntity e, InteractionHand mano) {
        if (!(e instanceof Villager v)) return InteractionResult.PASS;
        if (!(p.level() instanceof ServerLevel l)) return InteractionResult.SUCCESS;
        Dni.asegurar(l, v);
        Envejecimiento.rejuvenecer(v, 20);
        int edad = Envejecimiento.edad(Dni.datos(v), l.getDayTime() / 24000L);
        l.sendParticles(ParticleTypes.HAPPY_VILLAGER, v.getX(), v.getY() + 1.2, v.getZ(), 20, 0.4, 0.6, 0.4, 0);
        l.playSound(null, v.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1, 1.2f);
        p.displayClientMessage(Component.literal("§d✨ " + Dni.nombreCompleto(Dni.datos(v)) + " ahora tiene " + edad + " años"), true);
        if (!p.getAbilities().instabuild) st.shrink(1);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal("§7Úsalo en un aldeano: le quita 20 años"));
    }
}
