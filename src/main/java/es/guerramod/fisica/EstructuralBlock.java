package es.guerramod.fisica;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;

import javax.annotation.Nullable;
import java.util.List;

/** Bloque estructural: aguanta un vano de {@code vano} bloques; -1 = cimentación (contención), siempre firme. */
public class EstructuralBlock extends Block {
    public final int vano;

    public EstructuralBlock(Properties p, int vano) {
        super(p);
        this.vano = vano;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable BlockGetter l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal(vano < 0 ? "§7Cimentación: siempre firme, sostiene lo que tenga encima y al lado"
                : "§7Aguanta un voladizo de " + vano + " bloques"));
    }
}
