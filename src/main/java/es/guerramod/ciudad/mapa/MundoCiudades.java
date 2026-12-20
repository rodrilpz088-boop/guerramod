package es.guerramod.ciudad.mapa;

import es.guerramod.GuerraMod;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Generación de ciudades en los mundos nuevos:
 * <ul>
 *   <li>Tipo de mundo «Ávila 1:1»: la ciudad real (OpenStreetMap + relieve) bloque a bloque.</li>
 *   <li>Mundos normales: ciudades modernas que aparecen solas en las zonas llanas.</li>
 * </ul>
 * Los rasgos se colocan en la última fase de decoración (data/guerramod/worldgen y forge/biome_modifier).
 */
public final class MundoCiudades {
    private MundoCiudades() {}

    public static final DeferredRegister<Feature<?>> RASGOS = DeferredRegister.create(ForgeRegistries.FEATURES, GuerraMod.MODID);

    public static final RegistryObject<Feature<NoneFeatureConfiguration>> AVILA = RASGOS.register("ciudad_avila", Avila::new);
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> CIUDADES = RASGOS.register("ciudades", Ciudades::new);

    private static final class Avila extends Feature<NoneFeatureConfiguration> {
        Avila() {
            super(NoneFeatureConfiguration.CODEC);
        }

        @Override
        public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
            PintorCiudad.pintar(ctx.level(), new ChunkPos(ctx.origin()), MapaAvila.INSTANCIA, true);
            return true;
        }
    }

    private static final class Ciudades extends Feature<NoneFeatureConfiguration> {
        Ciudades() {
            super(NoneFeatureConfiguration.CODEC);
        }

        @Override
        public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
            ChunkPos cp = new ChunkPos(ctx.origin());
            MapaCiudades.Ciudad c = MapaCiudades.de(ctx.level(), ctx.chunkGenerator(), cp);
            if (c == null || !c.toca(cp)) return false;
            PintorCiudad.pintar(ctx.level(), cp, new MapaCiudades(c), false);
            return true;
        }
    }
}
