package com.sunburn.ai.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Environment(EnvType.CLIENT)
@Mixin(targets = "com.vicmatskiv.pointblank.client.render.GunItemRenderer", remap = false)
public class GunItemRendererMixin {
    @Inject(
            method = "getPlayer",
            at = @At("RETURN"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private void sunburn$substituteNullPlayer(ModelTransformationMode mode, CallbackInfoReturnable<PlayerEntity> cir) {
        if (cir.getReturnValue() == null) {
            PlayerEntity clientPlayer = MinecraftClient.getInstance().player;
            if (clientPlayer != null) {
                cir.setReturnValue(clientPlayer);
            }
        }
    }
}
