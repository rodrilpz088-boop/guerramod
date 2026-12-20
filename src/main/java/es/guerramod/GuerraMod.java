package es.guerramod;

import es.guerramod.red.Red;
import es.guerramod.registro.*;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Naciones en Guerra: países, fronteras, gobiernos y guerra para Minecraft 1.20.1 (Forge). */
@Mod(GuerraMod.MODID)
public class GuerraMod {
    public static final String MODID = "guerramod";
    public static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    public GuerraMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModBloques.BLOQUES.register(bus);
        ModItems.ITEMS.register(bus);
        ModBloqueEntidades.TIPOS.register(bus);
        ModEntidades.ENTIDADES.register(bus);
        ModEfectos.EFECTOS.register(bus);
        es.guerramod.registro.SonidosAmbiente.iniciar();
        ModSonidos.SONIDOS.register(bus);
        es.guerramod.registro.ModParticulas.PARTICULAS.register(bus);
        ModPestanas.PESTANAS.register(bus);
        es.guerramod.clima.AguaRealista.SERIALIZADORES.register(bus);
        es.guerramod.desastres.AguaTurbia.TIPOS.register(bus);
        es.guerramod.desastres.AguaTurbia.FLUIDOS.register(bus);
        es.guerramod.ciudad.mapa.MundoCiudades.RASGOS.register(bus);
        Red.registrar();
    }
}
