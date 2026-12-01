package es.guerramod.cliente;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import es.guerramod.GuerraMod;
import es.guerramod.incendios.HelicopteroEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public class HelicopteroRenderer extends EntityRenderer<HelicopteroEntity> {
    private static final ResourceLocation TEXTURA = new ResourceLocation(GuerraMod.MODID, "textures/entity/helicoptero_extincion.png");
    private final HelicopteroModel<HelicopteroEntity> modelo;
    private static final float ESCALA = 1.6f;

    public HelicopteroRenderer(EntityRendererProvider.Context c) {
        super(c);
        modelo = new HelicopteroModel<>(c.bakeLayer(HelicopteroModel.CAPA));
        shadowRadius = 2.0f;
    }

    @Override
    public void render(HelicopteroEntity e, float yaw, float pt, PoseStack ps, MultiBufferSource buf, int luz) {
        ps.pushPose();
        ps.translate(0.0, 0.2 * ESCALA, 0.0);
        float giro = Mth.rotLerp(pt, e.yRotO, e.getYRot());
        float cabeceo = Mth.lerp(pt, e.xRotO, e.getXRot());
        ps.mulPose(Axis.YP.rotationDegrees(180.0f - giro));
        ps.mulPose(Axis.XP.rotationDegrees(-cabeceo));
        ps.scale(-ESCALA, -ESCALA, ESCALA);
        modelo.setupAnim(e, 0, 0, e.tickCount + pt, 0, 0);
        modelo.renderToBuffer(ps, buf.getBuffer(modelo.renderType(TEXTURA)), luz, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
        ps.popPose();
        super.render(e, yaw, pt, ps, buf, luz);
    }

    @Override
    public ResourceLocation getTextureLocation(HelicopteroEntity e) {
        return TEXTURA;
    }
}
