package es.guerramod.incendios;

import es.guerramod.registro.ModSonidos;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Manguera de retardante: mantén clic derecho para lanzar retardante rojo (unos 14 m). Apaga y deja el suelo y la
 * vegetación pintados de rojo, que no arden. Gasta bidones de retardante del inventario.
 */
public class MangueraRetardanteItem extends Item {
    private static final DustParticleOptions ROJO = new DustParticleOptions(new Vector3f(0.85f, 0.12f, 0.1f), 1.4f);

    public MangueraRetardanteItem(Properties p) {
        super(p);
    }

    private static ItemStack bidon(Player p) {
        for (ItemStack s : p.getInventory().items) if (s.is(BloquesIncendio.BIDON_RETARDANTE.get())) return s;
        ItemStack o = p.getOffhandItem();
        return o.is(BloquesIncendio.BIDON_RETARDANTE.get()) ? o : ItemStack.EMPTY;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand mano) {
        p.startUsingItem(mano);
        return InteractionResultHolder.consume(p.getItemInHand(mano));
    }

    @Override
    public int getUseDuration(ItemStack st) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack st) {
        return UseAnim.BOW;
    }

    @Override
    public void onUseTick(Level level, LivingEntity e, ItemStack st, int quedan) {
        if (!(e instanceof Player p)) return;
        Vec3 d = p.getLookAngle();
        Vec3 o = p.getEyePosition().add(0, -0.25, 0);
        if (level.isClientSide) {
            for (int i = 0; i < 5; i++) {
                level.addParticle(ROJO, o.x + d.x * 0.8, o.y + d.y * 0.8, o.z + d.z * 0.8, d.x * 1.1 + (level.random.nextDouble() - 0.5) * 0.08,
                        d.y * 1.1 + (level.random.nextDouble() - 0.5) * 0.08, d.z * 1.1 + (level.random.nextDouble() - 0.5) * 0.08);
            }
            return;
        }
        ServerLevel sl = (ServerLevel) level;
        ItemStack b = bidon(p);
        if (b.isEmpty() && !p.getAbilities().instabuild) {
            p.displayClientMessage(Component.literal("Sin retardante: lleva bidones de retardante en el inventario").withStyle(ChatFormatting.RED), true);
            p.releaseUsingItem();
            return;
        }
        if (quedan % 3 != 0) return;
        if (!p.getAbilities().instabuild) {
            b.setDamageValue(b.getDamageValue() + 1);
            if (b.getDamageValue() >= b.getMaxDamage()) b.shrink(1);
        }
        var ret = BloquesIncendio.RETARDANTE.get().defaultBlockState();
        for (double t = 1.0; t <= 14; t += 1.0) {
            Vec3 pt = o.add(d.scale(t)).add(0, -0.014 * t * t, 0);
            Fuego.apagarZona(sl, pt, 0.9 + t * 0.06, 1200);
            BlockPos bp = BlockPos.containing(pt);
            if (!sl.getBlockState(bp).getCollisionShape(sl, bp).isEmpty() || sl.getBlockState(bp.below()).isSolidRender(sl, bp.below())) {
                for (int k = 0; k < 3; k++) {
                    int x = bp.getX() + sl.random.nextInt(3) - 1, z = bp.getZ() + sl.random.nextInt(3) - 1;
                    RetardanteBlock.cubrir(sl, x, z, ret);
                }
                sl.sendParticles(ROJO, pt.x, pt.y, pt.z, 8, 0.5, 0.2, 0.5, 0.05);
                break;
            }
        }
        if (quedan % 12 == 0) level.playSound(null, p.getX(), p.getY(), p.getZ(), ModSonidos.MANGUERA.get(), SoundSource.PLAYERS, 0.9f, 0.8f);
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level level, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.literal("Mantén clic derecho: retardante rojo (14 m)").withStyle(ChatFormatting.GRAY));
        tip.add(Component.literal("Gasta bidones de retardante del inventario").withStyle(ChatFormatting.DARK_GRAY));
    }
}
