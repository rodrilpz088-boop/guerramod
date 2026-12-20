package es.guerramod.vida;

import es.guerramod.cuerpo.ComidaItem;
import es.guerramod.fisica.Estructura;
import es.guerramod.fisica.EstructuralBlock;
import es.guerramod.fisica.EstructuralPilarBlock;
import es.guerramod.movil.MovilItem;
import es.guerramod.registro.Categoria;
import es.guerramod.registro.ModBloques;
import es.guerramod.registro.ModItems;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GlassBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.RegistryObject;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/** Registro de la actualización «Vida»: estructuras, envejecimiento, gimnasio, comida y móvil. */
public final class RegistroVida {
    private RegistroVida() {}

    private static BlockBehaviour.Properties p(MapColor c, float dureza, SoundType s) {
        return BlockBehaviour.Properties.of().mapColor(c).strength(dureza, dureza * 2).sound(s);
    }

    private static <T extends Item> RegistryObject<T> item(String n, Supplier<T> s) {
        RegistryObject<T> r = ModItems.ITEMS.register(n, s);
        Categoria.VIDA.lista.add(r);
        return r;
    }

    private static RegistryObject<Item> comida(String n, int nut, float sat, float kcal, int prot, boolean bebida, boolean basura,
                                               @Nullable MobEffectInstance ef) {
        FoodProperties.Builder f = new FoodProperties.Builder().nutrition(nut).saturationMod(sat);
        if (bebida) f.alwaysEat();
        return item(n, () -> new ComidaItem(new Item.Properties().food(f.build()), kcal, prot, bebida, basura, ef));
    }

    private static final Categoria E = Categoria.ESTRUCTURAS;

    // ------------------------------------------------------------------ estructuras
    public static final RegistryObject<Block> VIGA_ACERO = ModBloques.reg("viga_acero", E,
            () -> new EstructuralPilarBlock(p(MapColor.COLOR_GRAY, 5, SoundType.METAL).requiresCorrectToolForDrops(), 16));
    public static final RegistryObject<Block> VIGA_MADERA = ModBloques.reg("viga_madera", E,
            () -> new EstructuralPilarBlock(p(MapColor.WOOD, 2.5f, SoundType.WOOD), 9));
    public static final RegistryObject<Block> PILAR_HORMIGON = ModBloques.reg("pilar_hormigon", E,
            () -> new EstructuralPilarBlock(p(MapColor.STONE, 4, SoundType.STONE).requiresCorrectToolForDrops(), 10));
    public static final RegistryObject<Block> FORJADO = ModBloques.reg("forjado_hormigon", E,
            () -> new EstructuralBlock(p(MapColor.STONE, 4, SoundType.STONE).requiresCorrectToolForDrops(), 12));
    public static final RegistryObject<Block> CONTENCION = ModBloques.reg("bloque_contencion", E,
            () -> new EstructuralBlock(p(MapColor.COLOR_LIGHT_GRAY, 8, SoundType.STONE).requiresCorrectToolForDrops(), -1));

    // ------------------------------------------------------------------ materiales envejecidos
    public static final RegistryObject<Block> GOTELE_SUCIO = ModBloques.reg("gotele_sucio", E,
            () -> new Block(p(MapColor.TERRACOTTA_WHITE, 1.5f, SoundType.STONE)));
    public static final RegistryObject<Block> HORMIGON_AGRIETADO = ModBloques.reg("hormigon_agrietado", E,
            () -> new Block(p(MapColor.STONE, 1.8f, SoundType.STONE).requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> GRANITO_MUSGO = ModBloques.reg("granito_musgo", E,
            () -> new Block(p(MapColor.STONE, 2, SoundType.STONE).requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> LADRILLO_VIEJO = ModBloques.reg("ladrillo_viejo", E,
            () -> new Block(p(MapColor.COLOR_RED, 1.8f, SoundType.STONE).requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> TABLONES_PODRIDOS = ModBloques.reg("tablones_podridos", E,
            () -> new Block(p(MapColor.WOOD, 1, SoundType.WOOD).ignitedByLava()));
    public static final RegistryObject<Block> CRISTAL_ROTO = ModBloques.reg("cristal_roto", E,
            () -> new GlassBlock(p(MapColor.NONE, 0.2f, SoundType.GLASS).noOcclusion()));

    // ------------------------------------------------------------------ objetos
    public static final RegistryObject<Item> MOVIL = item("movil", () -> new MovilItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> PALETA = item("paleta_restauracion",
            () -> new PaletaRestauracionItem(new Item.Properties().durability(160)));
    public static final RegistryObject<Item> ELIXIR = item("elixir_juventud",
            () -> new ElixirJuventudItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));

    // comida basura
    public static final RegistryObject<Item> HAMBURGUESA = comida("hamburguesa", 8, 0.6f, 950, 0, false, true, null);
    public static final RegistryObject<Item> PIZZA = comida("porcion_pizza", 6, 0.5f, 700, 0, false, true, null);
    public static final RegistryObject<Item> PATATAS = comida("patatas_fritas", 4, 0.3f, 520, 0, false, true, null);
    public static final RegistryObject<Item> DONUT = comida("donut", 3, 0.3f, 450, 0, false, true, null);
    public static final RegistryObject<Item> REFRESCO = comida("refresco", 2, 0.1f, 280, 0, true, true,
            new MobEffectInstance(MobEffects.DIG_SPEED, 400, 0));
    // comida sana y deportiva
    public static final RegistryObject<Item> ENSALADA = comida("ensalada", 4, 0.6f, 180, 0, false, false,
            new MobEffectInstance(MobEffects.REGENERATION, 100, 0));
    public static final RegistryObject<Item> POLLO = comida("pollo_plancha", 7, 0.8f, 350, 1, false, false, null);
    public static final RegistryObject<Item> BATIDO = comida("batido_proteinas", 3, 0.4f, 250, 3, true, false, null);
    public static final RegistryObject<Item> BARRITA = comida("barrita_energetica", 3, 0.5f, 220, 0, false, false,
            new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 0));

    public static void iniciar() {
        Estructura.iniciar();
        Envejecimiento.iniciar();
    }
}
