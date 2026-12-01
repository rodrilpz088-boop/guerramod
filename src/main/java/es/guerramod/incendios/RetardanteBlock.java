package es.guerramod.incendios;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Capa de retardante rojo (como el que sueltan los aviones). Lo que tiene debajo, encima o al lado no arde. Con el
 * tiempo (y mucho antes si llueve) se va lavando.
 */
public class RetardanteBlock extends Block {
    private static final VoxelShape FORMA = Block.box(0, 0, 0, 16, 1, 16);

    public RetardanteBlock(Properties p) {
        super(p);
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        return FORMA;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        return Shapes.empty();
    }

    @Override
    public boolean canSurvive(BlockState s, LevelReader l, BlockPos p) {
        BlockState d = l.getBlockState(p.below());
        return d.is(BlockTags.LEAVES) || Block.isFaceFull(d.getCollisionShape(l, p.below()), Direction.UP);
    }

    @Override
    public BlockState updateShape(BlockState s, Direction d, BlockState n, LevelAccessor l, BlockPos p, BlockPos np) {
        return !s.canSurvive(l, p) ? Blocks.AIR.defaultBlockState() : super.updateShape(s, d, n, l, p, np);
    }

    @Override
    public boolean isRandomlyTicking(BlockState s) {
        return true;
    }

    @Override
    public void randomTick(BlockState s, ServerLevel l, BlockPos p, RandomSource r) {
        // la lluvia lo lava en pocos días; sin lluvia dura semanas
        if (l.isRainingAt(p.above()) ? r.nextInt(12) == 0 : r.nextInt(900) == 0) l.removeBlock(p, false);
    }

    /** Pone retardante en lo alto de la columna (encima del suelo o de las copas). */
    public static boolean cubrir(ServerLevel l, int x, int z, BlockState ret) {
        BlockPos a = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        BlockState s = l.getBlockState(a);
        if (Fuego.esFuego(s)) Fuego.apagar(l, a);
        s = l.getBlockState(a);
        if (!(s.isAir() || s.canBeReplaced()) || !s.getFluidState().isEmpty()) return false;
        if (!ret.canSurvive(l, a)) return false;
        l.setBlock(a, ret, Block.UPDATE_ALL);
        return true;
    }
}
