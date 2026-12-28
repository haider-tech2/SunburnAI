package com.sunburn.ai.client;

import com.sunburn.ai.entity.OperatorEntity;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;

public class OperatorModel extends PlayerEntityModel<OperatorEntity> {
    public OperatorModel(ModelPart root) {
        super(root, false);
    }

    @Override
    public void setAngles(OperatorEntity entity, float limbAngle, float limbDistance, float animationProgress, float headYaw, float headPitch) {
        OperatorEntity.PoseState pose = entity.getPoseState();
        this.sneaking = entity.isSneaking()
                || pose == OperatorEntity.PoseState.COVER
                || pose == OperatorEntity.PoseState.PLATING
                || pose == OperatorEntity.PoseState.RELOADING;

        super.setAngles(entity, limbAngle, limbDistance, animationProgress, headYaw, headPitch);

        float recoil = SunburnAIClient.getRecoilFactor(entity.getId());
        float kick = recoil * 0.14F;
        float breath = (float) Math.sin(animationProgress * 0.12F) * 0.025F;

        switch (pose) {
            case AIMING -> {
                boolean pistol = entity.isHoldingPistol();
                this.rightArm.pitch = -1.52F + this.head.pitch - kick + breath;
                this.rightArm.yaw = -0.10F + this.head.yaw;
                this.rightArm.roll = 0.0F;

                this.leftArm.pitch = -1.48F + this.head.pitch - kick * 0.85F + breath;
                this.leftArm.yaw = (pistol ? 0.30F : 0.44F) + this.head.yaw;
                this.leftArm.roll = 0.0F;
            }
            case FLANKING -> {
                this.rightArm.pitch = -1.32F + this.head.pitch - kick;
                this.rightArm.yaw = -0.18F + this.head.yaw;
                this.rightArm.roll = 0.08F;

                this.leftArm.pitch = -1.26F + this.head.pitch - kick * 0.8F;
                this.leftArm.yaw = 0.40F + this.head.yaw;
                this.leftArm.roll = -0.05F;
            }
            case TACTICAL_SPRINT -> {
                // High-port / angled low-ready sprint across chest
                float sway = (float) Math.sin(limbAngle * 0.65F) * 0.12F * limbDistance;
                this.rightArm.pitch = -0.92F + sway;
                this.rightArm.yaw = -0.45F;
                this.rightArm.roll = -0.15F;

                this.leftArm.pitch = -0.88F - sway;
                this.leftArm.yaw = 0.62F;
                this.leftArm.roll = 0.12F;
            }
            case COVER -> {
                this.rightArm.pitch = -1.08F + this.head.pitch * 0.5F;
                this.rightArm.yaw = -0.14F + this.head.yaw * 0.5F;
                this.leftArm.pitch = -1.02F + this.head.pitch * 0.5F;
                this.leftArm.yaw = 0.48F + this.head.yaw * 0.5F;
            }
            case PLATING -> {
                // Detailed plate insertion: right hand holds smithing template and presses it into chest carrier
                float pushCycle = (float) Math.sin(animationProgress * 0.52F);
                this.rightArm.pitch = -1.28F + pushCycle * 0.24F;
                this.rightArm.yaw = -0.62F + Math.max(0.0F, pushCycle) * 0.18F;
                this.rightArm.roll = -0.22F;

                // Left hand braces the vest open
                this.leftArm.pitch = -0.95F + pushCycle * 0.08F;
                this.leftArm.yaw = 0.56F;
                this.leftArm.roll = 0.14F;

                this.head.pitch = 0.46F; // Look down at chest plate carrier
            }
            case RELOADING -> {
                float magWave = (float) Math.sin(animationProgress * 0.60F);
                this.leftArm.pitch = -1.08F + magWave * 0.34F;
                this.leftArm.yaw = 0.52F;
                this.rightArm.pitch = -1.22F;
                this.rightArm.yaw = -0.24F;
                this.rightArm.roll = 0.20F;
                this.head.pitch = 0.30F;
            }
            case SIGNALLING -> {
                // Raised tactical hand-signal with left arm while keeping gun ready with right
                float wave = (float) Math.sin(animationProgress * 0.72F) * 0.26F;
                this.leftArm.pitch = -2.55F + wave;
                this.leftArm.yaw = 0.25F;
                this.leftArm.roll = -0.32F + wave * 0.5F;

                this.rightArm.pitch = -1.18F + this.head.pitch * 0.4F;
                this.rightArm.yaw = -0.14F + this.head.yaw * 0.4F;
                this.rightArm.roll = 0.0F;
            }
            case MELEE -> {
                this.rightArm.pitch = -2.05F + (float) Math.sin(animationProgress * 0.9F) * 0.85F;
                this.rightArm.yaw = -0.12F;
                this.leftArm.pitch = -0.75F;
                this.leftArm.yaw = 0.35F;
            }
            default -> {}
        }

        // CRITICAL: Sync outer skin overlay layers AFTER modifying inner limbs/head so there are 2 arms, NOT 4!
        this.rightSleeve.copyTransform(this.rightArm);
        this.leftSleeve.copyTransform(this.leftArm);
        this.hat.copyTransform(this.head);
        this.jacket.copyTransform(this.body);
        this.rightPants.copyTransform(this.rightLeg);
        this.leftPants.copyTransform(this.leftLeg);
    }
}
