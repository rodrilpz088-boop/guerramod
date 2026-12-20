package es.guerramod.fisica;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RotatedPillarBlock;

import javax.annotation.Nullable;
import java.util.List;

/** Viga o pilar orientable que aguanta un vano de {@code vano} bloques. */
public class EstructuralPilarBlock extends RotatedPillarBlock {
    public final int vano;

    public EstructuralPilarBlock(Properties p, int vano) {
        super(p);
        this.vano = vano;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable BlockGetter l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal("§7Aguanta un voladizo de " + vano + " bloques"));
    }
}
