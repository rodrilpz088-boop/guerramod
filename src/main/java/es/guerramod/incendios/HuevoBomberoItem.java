package es.guerramod.incendios;

import es.guerramod.pueblo.Dni;
import es.guerramod.pueblo.Rol;
import es.guerramod.pueblo.Trabajos;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Huevo de bombero: aparece un aldeano bombero (o una dotación entera) que va a apagar los fuegos cercanos con su manguera. */
public class HuevoBomberoItem extends Item {
    private final int cuantos;

    public HuevoBomberoItem(Properties p, int cuantos) {
        super(p);
        this.cuantos = cuantos;
    }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        Level l = c.getLevel();
        if (!(l instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        BlockPos p = c.getClickedPos().relative(c.getClickedFace());
        for (int i = 0; i < cuantos; i++) {
            Villager v = EntityType.VILLAGER.create(sl);
            if (v == null) continue;
            double ox = cuantos > 1 ? (i % 2) - 0.5 : 0, oz = cuantos > 1 ? (i / 2) - 0.5 : 0;
            v.moveTo(p.getX() + 0.5 + ox, p.getY(), p.getZ() + 0.5 + oz, sl.random.nextFloat() * 360f, 0);
            v.finalizeSpawn(sl, sl.getCurrentDifficultyAt(p), MobSpawnType.SPAWN_EGG, null, null);
            v.setAge(0);
            sl.addFreshEntity(v);
            Dni.asegurar(sl, v);
            Trabajos.asignar(sl, v, Rol.BOMBERO);
        }
        sl.playSound(null, p, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.NEUTRAL, 1.5f, 1.4f);
        if (c.getPlayer() != null) {
            c.getPlayer().displayClientMessage(Component.literal(cuantos > 1 ? "🚒 Ha llegado una dotación de " + cuantos + " bomberos"
                    : "🚒 Ha llegado un bombero").withStyle(ChatFormatting.RED), true);
            if (!c.getPlayer().getAbilities().instabuild) c.getItemInHand().shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack st, @Nullable Level l, List<Component> tip, TooltipFlag f) {
        tip.add(Component.literal(cuantos > 1 ? "Aparecen " + cuantos + " aldeanos bomberos" : "Aparece un aldeano bombero").withStyle(ChatFormatting.GRAY));
        tip.add(Component.literal("Buscan el fuego cercano y lo apagan con la manguera").withStyle(ChatFormatting.DARK_GRAY));
    }
}
