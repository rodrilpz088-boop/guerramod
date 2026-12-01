package es.guerramod.incendios;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Manta ignífuga: ahoga un fuego pequeño (clic en el fuego) o apaga a alguien que arde (clic derecho a él, o a ti). */
public class MantaIgnifugaItem extends Item {
    public MantaIgnifugaItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        if (c.getLevel() instanceof ServerLevel sl) {
            int n = Fuego.apagarZona(sl, Vec3.atCenterOf(c.getClickedPos().relative(c.getClickedFace())), 1.8, 600);
            n += Fuego.apagarZona(sl, Vec3.atCenterOf(c.getClickedPos()), 1.2, 600);
            if (n > 0 && c.getPlayer() != null) {
                sl.playSound(null, c.getClickedPos(), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1f, 0.8f);
                c.getItemInHand().hurtAndBreak(1, c.getPlayer(), x -> x.broadcastBreakEvent(c.getHand()));
            }
        }
        return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack st, Player p, LivingEntity e, InteractionHand h) {
        if (!p.level().isClientSide && e.isOnFire()) {
            e.clearFire();
            p.level().playSound(null, e.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 1f);
            st.hurtAndBreak(1, p, x -> x.broadcastBreakEvent(h));
        }
        return InteractionResult.sidedSuccess(p.level().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level l, Player p, InteractionHand h) {
        if (p.isOnFire()) {
            if (!l.isClientSide) {
                p.clearFire();
                p.displayClientMessage(Component.literal("Te envuelves en la manta: fuego apagado").withStyle(ChatFormatting.AQUA), true);
                l.playSound(null, p.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 1f);
                p.getItemInHand(h).hurtAndBreak(1, p, x -> x.broadcastBreakEvent(h));
            }
            return InteractionResultHolder.sidedSuccess(p.getItemInHand(h), l.isClientSide);
        }
        return InteractionResultHolder.pass(p.getItemInHand(h));
    }
}
