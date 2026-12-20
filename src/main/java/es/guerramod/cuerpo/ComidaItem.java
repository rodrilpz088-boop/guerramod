package es.guerramod.cuerpo;

import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Comida con calorías reales: la basura engorda, la sana alimenta sin pasarse y la proteína ayuda a ganar músculo. */
public class ComidaItem extends Item {
    public final float kcal;
    public final int proteina;
    private final boolean bebida;
    private final boolean basura;
    @Nullable private final MobEffectInstance efecto;

    public ComidaItem(Properties p, float kcal, int proteina, boolean bebida, boolean basura, @Nullable MobEffectInstance efecto) {
        super(p);
        this.kcal = kcal;
        this.proteina = proteina;
        this.bebida = bebida;
        this.basura = basura;
        this.efecto = efecto;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack st) {
        return bebida ? UseAnim.DRINK : UseAnim.EAT;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack st, Level l, LivingEntity e) {
        if (!l.isClientSide && efecto != null) e.addEffect(new MobEffectInstance(efecto));
        ItemStack r = super.finishUsingItem(st, l, e);
        if (bebida && e instanceof net.minecraft.world.entity.player.Player p && !p.getAbilities().instabuild) {
            if (r.isEmpty()) return new ItemStack(Items.GLASS_BOTTLE);
            p.getInventory().add(new ItemStack(Items.GLASS_BOTTLE));
        }
        return r;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level l, List<Component> t, TooltipFlag f) {
        t.add(Component.literal("§7" + (int) kcal + " kcal" + (proteina > 0 ? " · §bproteína" : "")
                + (basura ? " · §ccomida basura" : " · §asano")));
    }
}
