package es.guerramod.cliente;

import com.mojang.blaze3d.vertex.PoseStack;
import es.guerramod.GuerraMod;
import es.guerramod.cuerpo.ClienteCuerpoDatos;
import es.guerramod.cuerpo.Cuerpo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Se te ve más gordo o más cachas según tu grasa y tu músculo, y un pequeño indicador junto a la barra de objetos. */
@Mod.EventBusSubscriber(modid = GuerraMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CuerpoCliente {
    private CuerpoCliente() {}

    /** Ancho del cuerpo: 1 = normal; hasta ~1.6 con obesidad, algo más ancho con mucho músculo. */
    public static float anchura(float grasa, float musculo) {
        return 1f + Math.max(0, grasa - 25) / 75f * 0.6f + musculo / 100f * 0.14f;
    }

    @SubscribeEvent
    public static void antes(RenderPlayerEvent.Pre e) {
        float[] d = ClienteCuerpoDatos.de(e.getEntity().getId());
        float a = anchura(d[0], d[1]);
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.scale(a, 1f, 1f + (a - 1f) * 0.8f);
    }

    @SubscribeEvent
    public static void despues(RenderPlayerEvent.Post e) {
        e.getPoseStack().popPose();
    }

    public static final IGuiOverlay HUD = (gui, g, parcial, ancho, alto) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isCreative() || mc.player.isSpectator()) return;
        float[] d = ClienteCuerpoDatos.de(mc.player.getId());
        dibujar(g, mc, ancho / 2 - 91 - 128, alto - 21, d);
    };

    private static void dibujar(GuiGraphics g, Minecraft mc, int x, int y, float[] d) {
        float grasa = d[0], musculo = d[1], kcal = d[2];
        g.fill(x, y, x + 92, y + 20, 0x88000000);
        int cg = grasa > 70 ? 0xFFFF5555 : grasa > 45 ? 0xFFFFAA33 : grasa < 8 ? 0xFF55CCFF : 0xFF66DD66;
        g.drawString(mc.font, String.format("%.0f kg", Cuerpo.peso(grasa, musculo)), x + 3, y + 2, 0xFFFFFFFF, false);
        g.drawString(mc.font, (kcal >= 0 ? "+" : "") + (int) kcal + " kcal", x + 46, y + 2, kcal > 1500 ? 0xFFFFAA33 : 0xFFBBBBBB, false);
        // barras: grasa (color de estado) y músculo (azul)
        g.fill(x + 3, y + 12, x + 45, y + 15, 0xFF333333);
        g.fill(x + 3, y + 12, x + 3 + (int) (42 * Math.min(1, grasa / 100f)), y + 15, cg);
        g.fill(x + 47, y + 12, x + 89, y + 15, 0xFF333333);
        g.fill(x + 47, y + 12, x + 47 + (int) (42 * Math.min(1, musculo / 100f)), y + 15, 0xFF4499FF);
    }
}
