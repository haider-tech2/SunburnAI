package com.sunburn.ai.client;

import com.sunburn.ai.SunburnAIMod;
import com.sunburn.ai.entity.OperatorEntity;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.util.Identifier;

public class OperatorRenderer extends BipedEntityRenderer<OperatorEntity, OperatorModel> {
    private static final Identifier TEXTURE = Identifier.of(SunburnAIMod.MOD_ID, "textures/entity/shadow_company_ii.png");

    public OperatorRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new OperatorModel(ctx.getPart(EntityModelLayers.PLAYER)), 0.5F);
        // Note: BipedEntityRenderer already adds HeldItemFeatureRenderer by default!
    }

    @Override
    public Identifier getTexture(OperatorEntity entity) {
        return TEXTURE;
    }
}
