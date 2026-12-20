package es.guerramod.movil;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Móvil: TokTik, Instaclic, asistente con IA, mapa, tiempo, noticias, salud y llamadas al 112. */
public class MovilItem extends Item {
    public MovilItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level l, Player p, InteractionHand mano) {
        if (l.isClientSide) {
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> es.guerramod.cliente.movil.MovilScreen.abrir());
        }
        return InteractionResultHolder.sidedSuccess(p.getItemInHand(mano), l.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal("§7Clic derecho para desbloquearlo"));
    }
}
