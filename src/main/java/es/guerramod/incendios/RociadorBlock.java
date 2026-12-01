package es.guerramod.incendios;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Rociador automático (sprinkler) de techo: si hay fuego debajo (radio 6) se dispara solo y lo apaga. */
public class RociadorBlock extends Block {
    public static final BooleanProperty ACTIVO = BlockStateProperties.POWERED;
    private static final VoxelShape FORMA = Block.box(5, 12, 5, 11, 16, 11);

    public RociadorBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(ACTIVO, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(ACTIVO);
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        return FORMA;
    }

    @Override
    public void onPlace(BlockState s, Level l, BlockPos p, BlockState antes, boolean mov) {
        if (!l.isClientSide) l.scheduleTick(p, this, 20);
    }

    private static boolean fuegoDebajo(ServerLevel l, BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-6, -7, -6), p.offset(6, 0, 6))) {
            if (Fuego.esFuego(l.getBlockState(q)) && !l.getBlockState(q).is(Blocks.CAMPFIRE)) return true;
        }
        return false;
    }

    @Override
    public void tick(BlockState s, ServerLevel l, BlockPos p, RandomSource r) {
        boolean fuego = fuegoDebajo(l, p);
        if (fuego != s.getValue(ACTIVO)) l.setBlock(p, s.setValue(ACTIVO, fuego), Block.UPDATE_ALL);
        if (fuego) {
            Vec3 c = new Vec3(p.getX() + 0.5, p.getY() - 3, p.getZ() + 0.5);
            Fuego.apagarZona(l, c, 6.5, 2400);
            l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.WATER.defaultBlockState()), p.getX() + 0.5, p.getY() - 0.2,
                    p.getZ() + 0.5, 40, 1.5, 0.2, 1.5, 0.25);
            l.sendParticles(ParticleTypes.FALLING_WATER, p.getX() + 0.5, p.getY() - 0.5, p.getZ() + 0.5, 30, 2.5, 0.2, 2.5, 0);
            l.playSound(null, p, SoundEvents.WEATHER_RAIN, SoundSource.BLOCKS, 1.0f, 1.4f);
            l.scheduleTick(p, this, 10);
        } else {
            l.scheduleTick(p, this, 40);
        }
    }
}
