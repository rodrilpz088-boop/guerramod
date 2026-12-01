package es.guerramod.cliente;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import es.guerramod.GuerraMod;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/** Helicóptero de extinción: cabina, cola, patines, rotor principal y de cola que giran y el helibalde colgando. */
public class HelicopteroModel<T extends Entity> extends EntityModel<T> {
    public static final ModelLayerLocation CAPA = new ModelLayerLocation(new ResourceLocation(GuerraMod.MODID, "helicoptero"), "main");

    private final ModelPart raiz, rotor, rotorCola, balde;

    public HelicopteroModel(ModelPart raiz) {
        this.raiz = raiz;
        this.rotor = raiz.getChild("rotor");
        this.rotorCola = raiz.getChild("rotor_cola");
        this.balde = raiz.getChild("balde");
    }

    public static LayerDefinition crearCapa() {
        MeshDefinition malla = new MeshDefinition();
        PartDefinition r = malla.getRoot();
        r.addOrReplaceChild("cabina", CubeListBuilder.create().texOffs(0, 0).addBox(-5, -10, -10, 10, 10, 18), PartPose.ZERO);
        r.addOrReplaceChild("morro", CubeListBuilder.create().texOffs(56, 0).addBox(-4, -8, -14, 8, 7, 4), PartPose.ZERO);
        r.addOrReplaceChild("motor", CubeListBuilder.create().texOffs(0, 28).addBox(-3, -13, -4, 6, 3, 10), PartPose.ZERO);
        r.addOrReplaceChild("cola", CubeListBuilder.create().texOffs(0, 42).addBox(-1.5f, -9, 8, 3, 3, 22), PartPose.ZERO);
        r.addOrReplaceChild("deriva", CubeListBuilder.create().texOffs(56, 12).addBox(-0.5f, -16, 26, 1, 8, 5), PartPose.ZERO);
        r.addOrReplaceChild("patines", CubeListBuilder.create().texOffs(56, 30)
                .addBox(-6, 2, -10, 1, 1, 20).addBox(5, 2, -10, 1, 1, 20)
                .addBox(-5.5f, 0, -6, 1, 2, 1).addBox(4.5f, 0, -6, 1, 2, 1).addBox(-5.5f, 0, 5, 1, 2, 1).addBox(4.5f, 0, 5, 1, 2, 1), PartPose.ZERO);
        r.addOrReplaceChild("rotor", CubeListBuilder.create().texOffs(0, 70)
                .addBox(-32, -0.5f, -1.5f, 64, 1, 3).addBox(-1.5f, -0.5f, -32, 3, 1, 64).addBox(-1, 0, -1, 2, 2, 2), PartPose.offset(0, -15, 0));
        r.addOrReplaceChild("rotor_cola", CubeListBuilder.create().texOffs(56, 26)
                .addBox(0, -5, -0.5f, 1, 10, 1).addBox(0, -0.5f, -5, 1, 1, 10), PartPose.offset(1, -12, 29));
        r.addOrReplaceChild("balde", CubeListBuilder.create().texOffs(80, 40)
                .addBox(-0.25f, 0, -0.25f, 0.5f, 52, 0.5f)
                .texOffs(80, 0).addBox(-4, 52, -4, 8, 8, 8), PartPose.offset(0, 0, 0));
        return LayerDefinition.create(malla, 256, 128);
    }

    @Override
    public void setupAnim(T e, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        rotor.yRot = ageInTicks * 1.6f;
        rotorCola.xRot = ageInTicks * 2.4f;
        balde.xRot = (float) Math.sin(ageInTicks * 0.08) * 0.06f;
        balde.zRot = (float) Math.cos(ageInTicks * 0.07) * 0.05f;
    }

    @Override
    public void renderToBuffer(PoseStack ps, VertexConsumer vc, int luz, int overlay, float r, float g, float b, float a) {
        raiz.render(ps, vc, luz, overlay, r, g, b, a);
    }
}
