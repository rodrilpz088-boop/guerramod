package es.guerramod.incendios;

import es.guerramod.vivienda.PlacaBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.HashMap;
import java.util.Map;

/** Pulsador de alarma de incendio («rompa el cristal»): suena la sirena 15 segundos y avisa a todos los de cerca. */
public class PulsadorAlarmaBlock extends PlacaBlock {
    private static final Map<BlockPos, Long> SONANDO = new HashMap<>();

    public PulsadorAlarmaBlock(Properties p) {
        super(p, 2, 4, 12, false);
    }

    @Override
    public InteractionResult use(BlockState s, Level l, BlockPos p, Player pl, InteractionHand h, BlockHitResult hit) {
        if (l instanceof ServerLevel sl) {
            SONANDO.put(p.immutable(), sl.getGameTime());
            sl.scheduleTick(p, this, 1);
            sl.playSound(null, p, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.6f, 1.6f);
            for (ServerPlayer o : sl.players()) {
                if (o.distanceToSqr(p.getX(), p.getY(), p.getZ()) < 96 * 96) {
                    o.sendSystemMessage(Component.literal("🔥 ¡ALARMA DE INCENDIO! Evacúen el edificio (" + p.toShortString() + ")")
                            .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                }
            }
        }
        return InteractionResult.sidedSuccess(l.isClientSide);
    }

    @Override
    public void tick(BlockState s, ServerLevel l, BlockPos p, RandomSource r) {
        Long ini = SONANDO.get(p);
        if (ini == null) return;
        long t = l.getGameTime() - ini;
        if (t > 300) {
            SONANDO.remove(p);
            return;
        }
        l.playSound(null, p, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2.5f, 1.8f);
        l.scheduleTick(p, this, 4);
    }
}
