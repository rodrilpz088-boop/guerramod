package es.guerramod.ciudad;

import es.guerramod.GuerraMod;
import es.guerramod.registro.Categoria;
import es.guerramod.registro.ModBloques;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GlassBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.function.Supplier;

/** Bloques para que las ciudades (y Ávila 1:1) se parezcan a las de verdad: fachadas por épocas, ventanas, tejados y aceras. */
public final class BloquesRealistas {
    private BloquesRealistas() {}

    private static BlockBehaviour.Properties p(MapColor c, float dureza, SoundType s) {
        return BlockBehaviour.Properties.of().mapColor(c).strength(dureza, dureza * 3).sound(s);
    }

    private static Supplier<BlockState> base(String n, Block repuesto) {
        return () -> {
            Block b = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(GuerraMod.MODID, n));
            return (b == null || b == Blocks.AIR ? repuesto : b).defaultBlockState();
        };
    }

    public static void iniciar() {
        Categoria c = Categoria.CIUDAD;
        // fachadas
        ModBloques.reg("monocapa_crema", c, () -> new Block(p(MapColor.SAND, 1.5f, SoundType.STONE)));
        ModBloques.reg("monocapa_salmon", c, () -> new Block(p(MapColor.TERRACOTTA_ORANGE, 1.5f, SoundType.STONE)));
        ModBloques.reg("monocapa_gris", c, () -> new Block(p(MapColor.COLOR_LIGHT_GRAY, 1.5f, SoundType.STONE)));
        ModBloques.reg("ladrillo_visto_rojo", c, () -> new Block(p(MapColor.COLOR_RED, 2f, SoundType.STONE).requiresCorrectToolForDrops()));
        ModBloques.reg("piedra_mamposteria", c, () -> new Block(p(MapColor.STONE, 2f, SoundType.STONE).requiresCorrectToolForDrops()));
        ModBloques.reg("granito_sillar", c, () -> new Block(p(MapColor.STONE, 2.5f, SoundType.STONE).requiresCorrectToolForDrops()));
        ModBloques.reg("zocalo_granito", c, () -> new Block(p(MapColor.STONE, 2.5f, SoundType.STONE).requiresCorrectToolForDrops()));
        ModBloques.reg("azotea", c, () -> new Block(p(MapColor.TERRACOTTA_WHITE, 1.5f, SoundType.STONE)));
        ModBloques.reg("chapa_nave", c, () -> new Block(p(MapColor.COLOR_LIGHT_BLUE, 3f, SoundType.METAL).requiresCorrectToolForDrops()));
        ModBloques.reg("chapa_cubierta", c, () -> new Block(p(MapColor.COLOR_GRAY, 3f, SoundType.METAL).requiresCorrectToolForDrops()));
        // ventanas
        ModBloques.reg("ventana_persiana", c, () -> new Block(p(MapColor.COLOR_LIGHT_GRAY, 0.8f, SoundType.GLASS)));
        ModBloques.reg("ventana_casco_antiguo", c, () -> new Block(p(MapColor.WOOD, 0.8f, SoundType.WOOD)));
        ModBloques.reg("escaparate", c, () -> new GlassBlock(p(MapColor.NONE, 0.5f, SoundType.GLASS).noOcclusion()));
        // tejados y suelos en pendiente
        ModBloques.reg("teja_arabe_escalera", c, () -> new StairBlock(base("teja_arabe", Blocks.BRICKS),
                p(MapColor.TERRACOTTA_ORANGE, 1.5f, SoundType.STONE)));
        ModBloques.reg("teja_arabe_losa", c, () -> new SlabBlock(p(MapColor.TERRACOTTA_ORANGE, 1.5f, SoundType.STONE)));
        ModBloques.reg("acera_losa", c, () -> new SlabBlock(p(MapColor.STONE, 1.5f, SoundType.STONE)));
        ModBloques.reg("adoquin_granito_losa", c, () -> new SlabBlock(p(MapColor.STONE, 1.8f, SoundType.STONE)));
    }
}
