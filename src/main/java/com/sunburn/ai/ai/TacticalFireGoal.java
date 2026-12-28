package com.sunburn.ai.ai;

import com.sunburn.ai.entity.OperatorEntity;
import com.sunburn.ai.weapon.WeaponTable;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;

public class TacticalFireGoal extends Goal {
    private final OperatorEntity op;
    private int fireTimer = 0;
    private int burstLeft = 0;
    private int magLeft = 0;
    private int reloadTimer = 0;
    private int strafeDir = 1;
    private int strafeTimer = 0;
    private int flankCooldown = 0;
    private int meleeCooldown = 0;
    private int suppressShotsLeft = 0;
    private boolean peekingCrouch = false;
    private int peekTimer = 0;

    public TacticalFireGoal(OperatorEntity op) {
        this.op = op;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return op.getTarget() != null && op.getTarget().isAlive() && op.platingTicks <= 0;
    }

    @Override
    public void start() {
        WeaponTable.WeaponSpec spec = op.getWeaponSpec();
        if (magLeft <= 0) magLeft = Math.max(1, spec.magSize());
        burstLeft = spec.burstMin() + op.getRandom().nextInt(Math.max(1, spec.burstMax() - spec.burstMin() + 1));
        fireTimer = switch (op.getTier()) {
            case 2 -> 6;
            case 3 -> 4;
            default -> 9;
        };
        if (!op.isSignalling()) {
            op.setPoseState(OperatorEntity.PoseState.AIMING);
        }
    }

    @Override
    public void stop() {
        op.setSneaking(false);
        op.setSprinting(false);
        op.setPoseState(OperatorEntity.PoseState.IDLE);
    }

    @Override
    public void tick() {
        LivingEntity target = op.getTarget();
        if (target == null) return;

        op.getLookControl().lookAt(target, 32.0F, 32.0F);
        WeaponTable.WeaponSpec spec = op.getWeaponSpec();
        double distSq = op.squaredDistanceTo(target);
        if (flankCooldown > 0) flankCooldown--;
        if (meleeCooldown > 0) meleeCooldown--;

        if (spec.weaponClass() == WeaponTable.WeaponClass.MELEE) {
            op.setSneaking(false);
            if (distSq > 9.0) {
                op.setSprinting(true);
                if (!op.isSignalling() && !op.isInMeleeSwing()) {
                    op.setPoseState(OperatorEntity.PoseState.TACTICAL_SPRINT);
                }
                op.getNavigation().startMovingTo(target, 1.35);
            } else {
                op.setSprinting(false);
                if (--strafeTimer <= 0) {
                    strafeDir = op.getRandom().nextBoolean() ? 1 : -1;
                    strafeTimer = 16 + op.getRandom().nextInt(14);
                }
                op.getMoveControl().strafeTo(0.45F, 0.35F * strafeDir);
                if (meleeCooldown <= 0) {
                    op.performMeleeAttack(target);
                    meleeCooldown = spec.intervalTicks();
                } else if (!op.isInMeleeSwing() && !op.isSignalling()) {
                    op.setPoseState(OperatorEntity.PoseState.AIMING);
                }
            }
            return;
        }

        if (--strafeTimer <= 0) {
            strafeDir = op.getRandom().nextBoolean() ? 1 : -1;
            strafeTimer = 18 + op.getRandom().nextInt(22);
        }
        if (--peekTimer <= 0) {
            peekingCrouch = op.getRandom().nextFloat() < 0.38F;
            peekTimer = 16 + op.getRandom().nextInt(20);
        }

        boolean canSee = op.canSee(target);
        double idealMaxSq = Math.min(spec.effectiveRange() * spec.effectiveRange() * 0.72, 900.0);

        if (reloadTimer > 0) {
            op.setSneaking(true);
            op.setSprinting(false);
            op.getMoveControl().strafeTo(-0.38F, 0.28F * strafeDir);
            op.setPoseState(OperatorEntity.PoseState.RELOADING);
            reloadTimer--;
            if (reloadTimer <= 0) {
                magLeft = Math.max(1, spec.magSize());
                op.setSneaking(false);
                op.setPoseState(OperatorEntity.PoseState.AIMING);
                op.getWorld().playSound(null, op.getX(), op.getY() + 1.0, op.getZ(),
                        SoundEvents.ITEM_ARMOR_EQUIP_IRON.value(), SoundCategory.HOSTILE, 0.60F, 1.85F);
            }
            return;
        }

        if (canSee && distSq <= idealMaxSq) {
            suppressShotsLeft = 2 + op.getRandom().nextInt(2);
            op.setSprinting(false);
            op.setSneaking(peekingCrouch);
            float forward = distSq < 56.0 ? -0.35F : (distSq > 260.0 ? 0.22F : 0.0F);
            op.getMoveControl().strafeTo(forward, 0.42F * strafeDir);
            if (!op.isSignalling()) {
                op.setPoseState(peekingCrouch ? OperatorEntity.PoseState.FLANKING : OperatorEntity.PoseState.AIMING);
            }
        } else {
            op.setSneaking(false);
            op.setSprinting(distSq > 225.0);
            if (!canSee && flankCooldown <= 0) {
                Vec3d toTarget = target.getPos().subtract(op.getPos()).normalize();
                Vec3d perp = new Vec3d(-toTarget.z, 0, toTarget.x).multiply(op.getRandom().nextBoolean() ? 5.5 : -5.5);
                Vec3d flankGoal = target.getPos().add(perp).add(toTarget.multiply(-2.0));
                op.getNavigation().startMovingTo(flankGoal.x, flankGoal.y, flankGoal.z, 1.25);
                flankCooldown = 70;
                SquadRadio.broadcast(op, SquadRadio.Callout.FLANKING, target);
                if (!op.isSignalling()) op.setPoseState(OperatorEntity.PoseState.FLANKING);
            } else {
                op.getNavigation().startMovingTo(target, 1.15);
                if (!op.isSignalling()) {
                    op.setPoseState(distSq > 225.0 ? OperatorEntity.PoseState.TACTICAL_SPRINT : OperatorEntity.PoseState.AIMING);
                }
            }
            if (!canSee) {
                Vec3d lastPos = op.getLastKnownTargetPos();
                if (suppressShotsLeft > 0 && lastPos != null && --fireTimer <= 0 && magLeft > 0) {
                    op.fireHitscanAtPoint(lastPos);
                    magLeft--;
                    suppressShotsLeft--;
                    fireTimer = Math.max(4, spec.intervalTicks() + 2);
                }
                return;
            }
        }

        if (--fireTimer <= 0) {
            if (magLeft <= 0) {
                reloadTimer = Math.max(12, spec.reloadTicks());
                op.getWorld().playSound(null, op.getX(), op.getY() + 1.0, op.getZ(),
                        SoundEvents.ITEM_ARMOR_EQUIP_CHAIN.value(), SoundCategory.HOSTILE, 0.60F, 1.60F);
                SquadRadio.broadcast(op, SquadRadio.Callout.RELOADING, target);
                return;
            }
            op.fireHitscan(target);
            magLeft--;
            burstLeft--;
            if (burstLeft <= 0) {
                burstLeft = spec.burstMin() + op.getRandom().nextInt(Math.max(1, spec.burstMax() - spec.burstMin() + 1));
                fireTimer = 12 + op.getRandom().nextInt(12);
            } else {
                fireTimer = spec.intervalTicks();
            }
        }
    }
}
