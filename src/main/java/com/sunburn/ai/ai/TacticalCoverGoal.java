package com.sunburn.ai.ai;

import com.sunburn.ai.entity.OperatorEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;

public class TacticalCoverGoal extends Goal {
    private final OperatorEntity op;
    private int travelTicks = 0;
    private int cooldown = 0;

    public TacticalCoverGoal(OperatorEntity op) {
        this.op = op;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        if (op.getMaxPlates() <= 0.0F || op.getSparePlates() <= 0) {
            return false;
        }
        LivingEntity target = op.getTarget();
        if (target == null || !target.isAlive()) return false;
        return op.getArmorPlates() <= (op.getMaxPlates() - OperatorEntity.PLATE_HP + 0.01F);
    }

    @Override
    public void start() {
        LivingEntity target = op.getTarget();
        if (target == null) return;
        op.setPoseState(OperatorEntity.PoseState.COVER);
        op.platingTicks = 40; // ~2.0s detailed insertion sequence
        travelTicks = 0;

        Vec3d coverPos = findCoverPosition(target);
        if (coverPos != null) {
            op.getNavigation().startMovingTo(coverPos.x, coverPos.y, coverPos.z, 1.32);
        }
        SquadRadio.broadcast(op, SquadRadio.Callout.PLATING, target);
    }

    @Override
    public boolean shouldContinue() {
        return op.platingTicks > 0 && op.getTarget() != null && op.getTarget().isAlive();
    }

    @Override
    public void tick() {
        op.setSneaking(true);
        travelTicks++;
        if (op.getNavigation().isIdle() || travelTicks >= 26) {
            op.getNavigation().stop();
            // Swap smithing template into hand right as the insertion animation begins
            if (!op.isHoldingPlate()) {
                op.beginHoldingPlateVisual();
            }
            op.setPoseState(OperatorEntity.PoseState.PLATING);
            op.platingTicks--;

            // Multi-stage audio + chest particle cues matching the physical insertion beat
            if (op.platingTicks == 32) {
                op.getWorld().playSound(null, op.getX(), op.getY() + 1.0, op.getZ(),
                        SoundEvents.ITEM_ARMOR_EQUIP_LEATHER.value(), SoundCategory.HOSTILE, 0.9F, 0.95F);
            } else if (op.platingTicks == 18) {
                op.getWorld().playSound(null, op.getX(), op.getY() + 1.0, op.getZ(),
                        SoundEvents.ITEM_ARMOR_EQUIP_IRON.value(), SoundCategory.HOSTILE, 0.95F, 1.18F);
                if (op.getWorld() instanceof ServerWorld sw) {
                    sw.spawnParticles(ParticleTypes.CRIT, op.getX(), op.getY() + 1.05, op.getZ(),
                            5, 0.18, 0.12, 0.18, 0.03);
                }
            } else if (op.platingTicks <= 0) {
                op.setArmorPlates(op.getArmorPlates() + OperatorEntity.PLATE_HP);
                op.consumeSparePlate();
                op.getWorld().playSound(null, op.getX(), op.getY() + 1.0, op.getZ(),
                        SoundEvents.ITEM_ARMOR_EQUIP_NETHERITE.value(), SoundCategory.HOSTILE, 1.05F, 1.32F);
                if (op.getWorld() instanceof ServerWorld sw) {
                    sw.spawnParticles(ParticleTypes.ELECTRIC_SPARK, op.getX(), op.getY() + 1.05, op.getZ(),
                            10, 0.22, 0.18, 0.22, 0.06);
                }
                op.endHoldingPlateVisual();
            }
        }
    }

    @Override
    public void stop() {
        op.endHoldingPlateVisual();
        op.setSneaking(false);
        op.setPoseState(OperatorEntity.PoseState.IDLE);
        cooldown = 110; // 5.5s cooldown before plating again
    }

    private Vec3d findCoverPosition(LivingEntity target) {
        Vec3d targetEye = target.getEyePos();
        Vec3d best = null;
        double bestScore = -9999.0;

        for (int i = 0; i < 12; i++) {
            double angle = (Math.PI * 2.0 * i) / 12.0;
            double dist = 3.5 + (i % 2) * 2.5;
            int cx = (int) Math.floor(op.getX() + Math.cos(angle) * dist);
            int cz = (int) Math.floor(op.getZ() + Math.sin(angle) * dist);
            BlockPos bp = new BlockPos(cx, (int) Math.floor(op.getY()), cz);

            if (!isWalkable(bp)) {
                if (isWalkable(bp.up())) bp = bp.up();
                else if (isWalkable(bp.down())) bp = bp.down();
                else continue;
            }

            Vec3d candidateEye = Vec3d.ofCenter(bp).add(0.0, 1.2, 0.0);
            BlockHitResult los = op.getWorld().raycast(new RaycastContext(
                    targetEye, candidateEye, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, op
            ));
            boolean blocked = los.getType() != HitResult.Type.MISS;
            double dTarget = Math.sqrt(target.squaredDistanceTo(Vec3d.ofBottomCenter(bp)));
            double score = (blocked ? 25.0 : 0.0) + Math.min(dTarget, 16.0);
            if (score > bestScore) {
                bestScore = score;
                best = Vec3d.ofBottomCenter(bp);
            }
        }

        if (best != null) return best;

        Vec3d away = op.getPos().subtract(target.getPos()).normalize();
        Vec3d side = new Vec3d(-away.z, 0, away.x).multiply(op.getRandom().nextBoolean() ? 1 : -1);
        return op.getPos().add(away.multiply(3.5)).add(side.multiply(4.0));
    }

    private boolean isWalkable(BlockPos pos) {
        return op.getWorld().getBlockState(pos.down()).isSolidBlock(op.getWorld(), pos.down())
                && op.getWorld().getBlockState(pos).isAir()
                && op.getWorld().getBlockState(pos.up()).isAir();
    }
}
