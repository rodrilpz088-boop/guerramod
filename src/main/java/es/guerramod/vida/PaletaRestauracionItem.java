package es.guerramod.vida;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Paleta de restauración: deja como nuevos los bloques envejecidos en un cubo de 3x3x3. */
public class PaletaRestauracionItem extends Item {
    public PaletaRestauracionItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        if (!(c.getLevel() instanceof ServerLevel l)) return InteractionResult.SUCCESS;
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.getClickedPos().offset(-1, -1, -1), c.getClickedPos().offset(1, 1, 1))) {
            if (Envejecimiento.restaurar(l, p.immutable())) n++;
        }
        if (n > 0) {
            l.playSound(null, c.getClickedPos(), SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 1, 1.2f);
            if (c.getPlayer() != null) {
                c.getItemInHand().hurtAndBreak(n, c.getPlayer(), pl -> pl.broadcastBreakEvent(c.getHand()));
                c.getPlayer().displayClientMessage(Component.literal("§aRestaurados " + n + " bloques"), true);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal("§7Arregla grietas, musgo, suciedad, madera podrida y cristales rotos"));
    }
}
