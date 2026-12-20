package es.guerramod.cliente.movil;

import es.guerramod.GuerraMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Cámara del móvil: cierra el móvil, hace la foto del juego (sin el móvil delante) y la publica en Instaclic. */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class MovilFoto {
    private MovilFoto() {}

    private static int espera = -1;
    private static boolean oculto;

    @SubscribeEvent
    public static void tick(TickEvent.RenderTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase != TickEvent.Phase.END) return;
        if (MovilScreen.hacerFoto && mc.screen == null) {
            MovilScreen.hacerFoto = false;
            oculto = mc.options.hideGui;
            mc.options.hideGui = true; // la foto sale sin la interfaz
            espera = 3;
            return;
        }
        if (espera > 0 && --espera == 0) {
            Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), m -> {});
            mc.options.hideGui = oculto;
            if (mc.player != null) {
                mc.player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1, 1.6f);
                mc.player.displayClientMessage(Component.literal("§d◉ Foto publicada en Instaclic"), true);
            }
            espera = -20;
        }
        if (espera < -1 && ++espera == -1) {
            mc.setScreen(new MovilScreen("insta"));
        }
    }
}
