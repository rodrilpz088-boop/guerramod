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

/**
 * Aspersor perimetral antiincendios (de suelo, para proteger casas en el monte): si detecta fuego a menos de 14
 * bloques se levanta y riega en círculo 10 bloques a la redonda, apagando y dejando todo empapado para que no prenda.
 */
public class AspersorBlock extends Block {
    public static final BooleanProperty ACTIVO = BlockStateProperties.POWERED;
    private static final VoxelShape FORMA = Block.box(5, 0, 5, 11, 5, 11);

    public AspersorBlock(Properties p) {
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
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-14, -4, -14), p.offset(14, 8, 14))) {
            if (Fuego.esFuego(l.getBlockState(q)) && !l.getBlockState(q).is(Blocks.CAMPFIRE)) return true;
        }
        return false;
    }

    @Override
    public void tick(BlockState s, ServerLevel l, BlockPos p, RandomSource r) {
        boolean fuego = fuegoDebajo(l, p);
        if (fuego != s.getValue(ACTIVO)) l.setBlock(p, s.setValue(ACTIVO, fuego), Block.UPDATE_ALL);
        if (fuego) {
            Vec3 c = new Vec3(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5);
            Fuego.apagarZona(l, c, 10.5, 6000);
            // chorro giratorio
            double ang = (l.getGameTime() % 80) / 80.0 * Math.PI * 2;
            for (int k = 1; k <= 10; k++) {
                double x = c.x + Math.cos(ang) * k, z = c.z + Math.sin(ang) * k, y = c.y + 1.5 * Math.sin(Math.PI * k / 10.0);
                l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.WATER.defaultBlockState()), x, y, z, 3, 0.1, 0.1, 0.1, 0.05);
            }
            l.sendParticles(ParticleTypes.SPLASH, c.x, c.y, c.z, 20, 6, 0.2, 6, 0.1);
            l.playSound(null, p, SoundEvents.WEATHER_RAIN, SoundSource.BLOCKS, 1.0f, 1.4f);
            l.scheduleTick(p, this, 10);
        } else {
            l.scheduleTick(p, this, 40);
        }
    }
}
