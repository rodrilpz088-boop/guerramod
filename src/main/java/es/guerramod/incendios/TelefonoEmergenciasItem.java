package es.guerramod.incendios;

import es.guerramod.items.DesignadorItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/** Teléfono de emergencias: llama a un helicóptero con helibalde o a un avión de retardante adonde apuntas. */
public class TelefonoEmergenciasItem extends Item {
    private final boolean retardante;

    public TelefonoEmergenciasItem(Properties p, boolean retardante) {
        super(p);
        this.retardante = retardante;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand mano) {
        ItemStack st = p.getItemInHand(mano);
        if (level.isClientSide) return InteractionResultHolder.success(st);
        BlockPos obj = DesignadorItem.apuntar(p, 300);
        if (obj == null) {
            p.displayClientMessage(Component.literal("Apunta a un punto del suelo (máx. 300 bloques)").withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.fail(st);
        }
        Vec3 dir = new Vec3(p.getLookAngle().x, 0, p.getLookAngle().z);
        if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(0, 0, 1);
        dir = dir.normalize();
        double techo = level.getMaxBuildHeight() - 10;
        if (retardante) {
            double altura = Math.min(techo, Math.max(obj.getY(), p.getY()) + 24);
            Vec3 inicio = Vec3.atCenterOf(obj).subtract(dir.scale(120)).with(net.minecraft.core.Direction.Axis.Y, altura);
            // la franja de retardante se centra en el punto: empieza a soltar antes
            BlockPos inicioFranja = BlockPos.containing(Vec3.atCenterOf(obj).subtract(dir.scale(20)));
            level.addFreshEntity(new AvionRetardanteEntity(level, inicio, new BlockPos(inicioFranja.getX(), obj.getY(), inicioFranja.getZ()), altura, p));
            p.sendSystemMessage(Component.literal("📞 112: avión de retardante en camino. Soltará una franja roja que el fuego no cruza en "
                    + obj.toShortString()).withStyle(ChatFormatting.RED));
        } else {
            double altura = Math.min(techo, Math.max(obj.getY(), p.getY()) + 28);
            Vec3 inicio = Vec3.atCenterOf(obj).subtract(dir.scale(90)).with(net.minecraft.core.Direction.Axis.Y, altura);
            level.addFreshEntity(new HelicopteroEntity(level, inicio, obj, altura));
            p.sendSystemMessage(Component.literal("📞 112: helicóptero con helibalde en camino a " + obj.toShortString()
                    + ". Hará 3 descargas sobre los focos").withStyle(ChatFormatting.GOLD));
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.0f, 1.2f);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.0f, 0.9f);
        if (!p.getAbilities().instabuild) st.shrink(1);
        p.getCooldowns().addCooldown(this, 100);
        return InteractionResultHolder.consume(st);
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level level, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.literal("Clic derecho mirando al fuego").withStyle(ChatFormatting.GRAY));
        tip.add(Component.literal(retardante ? "Avión que suelta retardante rojo: el fuego no lo cruza"
                : "Helicóptero con helibalde: 3 descargas de agua").withStyle(ChatFormatting.DARK_GRAY));
    }
}
