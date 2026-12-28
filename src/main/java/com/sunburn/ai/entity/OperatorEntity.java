package com.sunburn.ai.entity;

import com.sunburn.ai.ai.SquadRadio;
import com.sunburn.ai.ai.TacticalCoverGoal;
import com.sunburn.ai.ai.TacticalFireGoal;
import com.sunburn.ai.net.ShotFxPayload;
import com.sunburn.ai.weapon.PointBlankBridge;
import com.sunburn.ai.weapon.TierLoadoutConfig;
import com.sunburn.ai.weapon.WeaponTable;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.Locale;

public class OperatorEntity extends HostileEntity {
    public enum PoseState {
        IDLE,
        AIMING,
        COVER,
        PLATING,
        RELOADING,
        SIGNALLING,
        FLANKING,
        TACTICAL_SPRINT,
        MELEE
    }

    public static final float PLATE_HP = 8.0F;

    private static final TrackedData<Integer> POSE_STATE = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> TIER = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Float> ARMOR_PLATES = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<String> WEAPON_ID = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<Boolean> FRIENDLY = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> HOLDING_PLATE = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> LASER_ENABLED = DataTracker.registerData(OperatorEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    public int platingTicks = 0;
    private int sparePlates = 0;
    private int signalTicks = 0;
    private int meleeAnimTicks = 0;
    private int escortTickCooldown = 0;
    private boolean dropLoot = true;
    private boolean silentRadio = false;
    private String customCallsign = "";
    private ItemStack savedWeaponBeforePlate = ItemStack.EMPTY;
    private String callsign;
    private LivingEntity lastTrackedTarget = null;
    private Vec3d lastKnownTargetPos = null;

    public OperatorEntity(EntityType<? extends HostileEntity> type, World world) {
        this(type, world, 1);
    }

    protected OperatorEntity(EntityType<? extends HostileEntity> type, World world, int defaultTier) {
        super(type, world);
        if (!world.isClient) {
            applyTier(defaultTier);
            ItemStack customTierWeapon = TierLoadoutConfig.createTierWeaponStack(defaultTier);
            if (!customTierWeapon.isEmpty()) {
                equipCustomWeapon(customTierWeapon);
            } else {
                equipWeaponById(WeaponTable.randomSpec().id());
            }
            refreshCallsign();
            syncCommandTags();
        }
    }

    public static DefaultAttributeContainer.Builder createOperatorAttributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 24.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.31)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48.0)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 4.0)
                .add(EntityAttributes.GENERIC_ARMOR, 0.0);
    }

    public static float getMaxHealthForTier(int tier) {
        return switch (tier) {
            case 2 -> 20.0F;
            case 3 -> 24.0F;
            default -> 16.0F;
        };
    }

    public static int getBasePlateCountForTier(int tier) {
        return switch (tier) {
            case 2 -> 2;
            case 3 -> 3;
            default -> 1;
        };
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(POSE_STATE, PoseState.IDLE.ordinal());
        builder.add(TIER, 1);
        builder.add(ARMOR_PLATES, 0.0F);
        builder.add(WEAPON_ID, "m4a1");
        builder.add(FRIENDLY, false);
        builder.add(HOLDING_PLATE, false);
        builder.add(LASER_ENABLED, false);
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(0, new SwimGoal(this));
        this.goalSelector.add(1, new TacticalCoverGoal(this));
        this.goalSelector.add(2, new TacticalFireGoal(this));
        this.goalSelector.add(3, new WanderAroundFarGoal(this, 0.85));
        this.goalSelector.add(4, new LookAtEntityGoal(this, PlayerEntity.class, 24.0F));
        this.goalSelector.add(5, new LookAroundGoal(this));

        this.targetSelector.add(1, new RevengeGoal(this, OperatorEntity.class));
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, PlayerEntity.class, 10, true, false,
                entity -> !this.isFriendly()));
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, OperatorEntity.class, 10, true, false,
                entity -> entity instanceof OperatorEntity other && other.isFriendly() != this.isFriendly()));
        this.targetSelector.add(3, new ActiveTargetGoal<>(this, HostileEntity.class, 10, true, false,
                entity -> this.isFriendly() && !(entity instanceof OperatorEntity)));
    }

    public void applyTier(int tier) {
        int clamped = Math.max(1, Math.min(3, tier));
        this.dataTracker.set(TIER, clamped);
        float maxHp = getMaxHealthForTier(clamped);
        var maxHpAttr = this.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(maxHp);
        }
        int plateCount = getBasePlateCountForTier(clamped);
        this.setArmorPlates(plateCount * PLATE_HP);
        this.sparePlates = plateCount;
        this.setHealth(maxHp);
        this.dataTracker.set(LASER_ENABLED, clamped >= 2 || isFriendly());
        refreshCallsign();
        syncCommandTags();
    }

    public int getTier() {
        return this.dataTracker.get(TIER);
    }

    public boolean isFriendly() {
        return this.dataTracker.get(FRIENDLY);
    }

    public void setFriendly(boolean friendly) {
        this.dataTracker.set(FRIENDLY, friendly);
        this.dataTracker.set(LASER_ENABLED, friendly || getTier() >= 2);
        this.setTarget(null);
        refreshCallsign();
        syncCommandTags();
    }

    public boolean isLaserEnabled() {
        return this.dataTracker.get(LASER_ENABLED);
    }

    public void setLaserEnabled(boolean enabled) {
        this.dataTracker.set(LASER_ENABLED, enabled);
    }

    public boolean isSilentRadio() {
        return silentRadio;
    }

    public Vec3d getLastKnownTargetPos() {
        return lastKnownTargetPos;
    }

    public void setLastKnownTargetPos(Vec3d pos) {
        this.lastKnownTargetPos = pos;
    }

    public String getCallsign() {
        if (customCallsign != null && !customCallsign.isEmpty()) return customCallsign;
        if (callsign == null || callsign.isEmpty()) refreshCallsign();
        return callsign;
    }

    private void refreshCallsign() {
        int num = (Math.abs(this.getUuid().hashCode()) % 9) + 1;
        String base = isFriendly() ? "BRAVO-" : "SHADOW-";
        this.callsign = base + num + " [T" + getTier() + "]";
    }

    private void syncCommandTags() {
        if (this.getWorld().isClient) return;
        this.removeCommandTag("sunburn_t1");
        this.removeCommandTag("sunburn_t2");
        this.removeCommandTag("sunburn_t3");
        this.removeCommandTag("sunburn_friendly");
        this.removeCommandTag("sunburn_hostile");

        this.addCommandTag("sunburn_operator");
        this.addCommandTag("sunburn_t" + getTier());
        this.addCommandTag(isFriendly() ? "sunburn_friendly" : "sunburn_hostile");
    }

    public float getMaxPlates() {
        return getBasePlateCountForTier(getTier()) * PLATE_HP;
    }

    public int getSparePlates() {
        return sparePlates;
    }

    public void consumeSparePlate() {
        if (sparePlates > 0) sparePlates--;
    }

    public boolean isHoldingPlate() {
        return this.dataTracker.get(HOLDING_PLATE);
    }

    public void beginHoldingPlateVisual() {
        if (this.getWorld().isClient || isHoldingPlate()) return;
        savedWeaponBeforePlate = this.getMainHandStack().copy();
        this.dataTracker.set(HOLDING_PLATE, true);
        this.equipStack(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
    }

    public void endHoldingPlateVisual() {
        if (this.getWorld().isClient || !isHoldingPlate()) return;
        this.dataTracker.set(HOLDING_PLATE, false);
        if (!savedWeaponBeforePlate.isEmpty()) {
            this.equipStack(EquipmentSlot.MAINHAND, savedWeaponBeforePlate.copy());
            savedWeaponBeforePlate = ItemStack.EMPTY;
        }
    }

    public void equipCustomWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        ItemStack copy = stack.copy();
        copy.setCount(1);
        this.dataTracker.set(HOLDING_PLATE, false);
        this.savedWeaponBeforePlate = ItemStack.EMPTY;
        this.equipStack(EquipmentSlot.MAINHAND, copy);
        this.setEquipmentDropChance(EquipmentSlot.MAINHAND, dropLoot ? 0.08F : 0.0F);
        this.dataTracker.set(WEAPON_ID, Registries.ITEM.getId(copy.getItem()).toString());
    }

    public void equipWeaponById(String id) {
        ItemStack stack = WeaponTable.getItemStackById(id);
        this.equipCustomWeapon(stack);
    }

    public WeaponTable.WeaponSpec getWeaponSpec() {
        ItemStack active = isHoldingPlate() && !savedWeaponBeforePlate.isEmpty()
                ? savedWeaponBeforePlate
                : this.getMainHandStack();
        if (!active.isEmpty()) {
            return WeaponTable.classifyItem(active);
        }
        return WeaponTable.getSpec(this.dataTracker.get(WEAPON_ID));
    }

    public boolean isHoldingPistol() {
        return getWeaponSpec().pistol();
    }

    public boolean isHoldingShotgun() {
        String id = getWeaponSpec().id().toLowerCase(Locale.ROOT);
        return id.contains("shotgun") || id.contains("benelli") || id.contains("spas")
                || id.contains("m870") || id.contains("m1014") || id.contains("bryson")
                || id.contains("pump") || id.contains("saiga") || id.contains("aa12");
    }

    public PoseState getPoseState() {
        int ord = this.dataTracker.get(POSE_STATE);
        PoseState[] vals = PoseState.values();
        return (ord >= 0 && ord < vals.length) ? vals[ord] : PoseState.IDLE;
    }

    public void setPoseState(PoseState state) {
        if (state != PoseState.SIGNALLING && signalTicks > 0 && state == PoseState.IDLE) {
            return;
        }
        this.dataTracker.set(POSE_STATE, state.ordinal());
    }

    public void triggerSignalAnimation(int ticks) {
        this.signalTicks = Math.max(this.signalTicks, ticks);
        this.dataTracker.set(POSE_STATE, PoseState.SIGNALLING.ordinal());
    }

    public void triggerMeleeAnimation(int ticks) {
        this.meleeAnimTicks = Math.max(this.meleeAnimTicks, ticks);
        this.swingHand(Hand.MAIN_HAND);
        this.dataTracker.set(POSE_STATE, PoseState.MELEE.ordinal());
    }

    public float getArmorPlates() {
        return this.dataTracker.get(ARMOR_PLATES);
    }

    public void setArmorPlates(float value) {
        float max = getMaxPlates();
        this.dataTracker.set(ARMOR_PLATES, Math.max(0.0F, Math.min(max, value)));
    }

    public float getTierAccuracyBonus() {
        return switch (getTier()) {
            case 2 -> 0.04F;
            case 3 -> 0.08F;
            default -> -0.04F;
        };
    }

    public float getTierDamageScale() {
        return switch (getTier()) {
            case 2 -> 1.00F;
            case 3 -> 1.12F;
            default -> 0.88F;
        };
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.getWorld().isClient) {
            if (signalTicks > 0) signalTicks--;
            if (meleeAnimTicks > 0) meleeAnimTicks--;

            LivingEntity current = this.getTarget();
            if (current != null && current.isAlive()) {
                if (this.canSee(current)) {
                    lastKnownTargetPos = current.getBoundingBox().getCenter();
                }
                if (current != lastTrackedTarget) {
                    lastTrackedTarget = current;
                    SquadRadio.broadcast(this, SquadRadio.Callout.CONTACT, current);
                }
            } else if (lastTrackedTarget != null && !lastTrackedTarget.isAlive()) {
                SquadRadio.broadcast(this, SquadRadio.Callout.TARGET_DOWN, null);
                lastTrackedTarget = null;
                lastKnownTargetPos = null;
            } else if (isFriendly() && --escortTickCooldown <= 0) {
                escortTickCooldown = 30;
                PlayerEntity nearest = this.getWorld().getClosestPlayer(this, 42.0);
                if (nearest != null && !nearest.isSpectator()) {
                    double dSq = this.squaredDistanceTo(nearest);
                    if (dSq > 14.0 * 14.0) {
                        this.getNavigation().startMovingTo(nearest, 1.08);
                    }
                }
            }
        }
    }

    public boolean isSignalling() {
        return signalTicks > 0;
    }

    public boolean isInMeleeSwing() {
        return meleeAnimTicks > 0;
    }

    @Override
    public boolean canTarget(LivingEntity target) {
        if (target == null || target == this || !target.isAlive()) return false;
        if (target instanceof OperatorEntity other) {
            return other.isFriendly() != this.isFriendly();
        }
        if (target instanceof PlayerEntity) {
            return !this.isFriendly() && super.canTarget(target);
        }
        if (this.isFriendly() && target instanceof HostileEntity) {
            return super.canTarget(target);
        }
        return false;
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.getAttacker() instanceof OperatorEntity attacker && attacker.isFriendly() == this.isFriendly()) {
            return false;
        }
        if (this.isFriendly() && source.getAttacker() instanceof PlayerEntity && !source.isSourceCreativePlayer()) {
            return false;
        }

        float platesBefore = getArmorPlates();
        if (platesBefore > 0.0F && !this.getWorld().isClient) {
            float absorbed = Math.min(platesBefore, amount);
            float remaining = amount - absorbed;
            float platesAfter = platesBefore - absorbed;
            setArmorPlates(platesAfter);

            int intactBefore = (int) Math.ceil(platesBefore / PLATE_HP);
            int intactAfter = (int) Math.ceil(platesAfter / PLATE_HP);
            if (intactBefore > intactAfter) {
                this.getWorld().playSound(null, this.getX(), this.getY() + 1.0, this.getZ(),
                        SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.HOSTILE, 1.15F, 1.40F);
                ((ServerWorld) this.getWorld()).spawnParticles(
                        ParticleTypes.ELECTRIC_SPARK, this.getX(), this.getEyeY() - 0.35, this.getZ(),
                        18, 0.25, 0.28, 0.25, 0.14
                );
                sendPlateBreakFx();
                if (this.getSparePlates() > 0) {
                    SquadRadio.broadcast(this, SquadRadio.Callout.PLATING, this.getTarget());
                } else if (this.getHealth() <= this.getMaxHealth() * 0.45F) {
                    SquadRadio.broadcast(this, SquadRadio.Callout.LOW_HEALTH, this.getTarget());
                }
            }

            if (remaining <= 0.0F) {
                float prevHp = this.getHealth();
                boolean hit = super.damage(source, 0.001F);
                if (hit && this.isAlive()) {
                    this.setHealth(prevHp);
                }
                return hit;
            }
            return super.damage(source, remaining);
        }

        boolean res = super.damage(source, amount);
        if (res && !this.getWorld().isClient && this.isAlive() && this.getHealth() <= this.getMaxHealth() * 0.40F) {
            SquadRadio.broadcast(this, SquadRadio.Callout.LOW_HEALTH, this.getTarget());
        }
        return res;
    }

    private void sendPlateBreakFx() {
        double y = this.getEyeY() - 0.35;
        ShotFxPayload payload = new ShotFxPayload(
                this.getId(), this.getX(), y, this.getZ(), this.getX(), y, this.getZ(), false, true
        );
        for (ServerPlayerEntity player : PlayerLookup.tracking(this)) {
            if (player.squaredDistanceTo(this) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    @Override
    protected void dropEquipment(ServerWorld world, DamageSource source, boolean causedByPlayer) {
        if (!dropLoot) return;
        if (isHoldingPlate()) {
            endHoldingPlateVisual();
        }
        super.dropEquipment(world, source, causedByPlayer);
    }

    public void performMeleeAttack(LivingEntity target) {
        if (!(this.getWorld() instanceof ServerWorld level)) return;
        WeaponTable.WeaponSpec spec = getWeaponSpec();
        float dmg = spec.damage() * getTierDamageScale();
        triggerMeleeAnimation(10);
        target.damage(level.getDamageSources().mobAttack(this), dmg);
        Vec3d kb = target.getPos().subtract(this.getPos()).normalize();
        target.addVelocity(kb.x * 0.35, 0.16, kb.z * 0.35);
        level.playSound(null, target.getX(), target.getY() + 1.0, target.getZ(),
                SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.HOSTILE, 0.85F, 0.95F + this.random.nextFloat() * 0.15F);
    }

    public void fireHitscan(LivingEntity target) {
        fireHitscanAtPoint(target.getBoundingBox().getCenter());
    }

    public void fireHitscanAtPoint(Vec3d aimPoint) {
        if (!(this.getWorld() instanceof ServerWorld level)) return;
        WeaponTable.WeaponSpec spec = getWeaponSpec();
        Item heldItem = this.getMainHandStack().getItem();

        Vec3d eye = this.getEyePos();
        Vec3d look = this.getRotationVec(1.0F).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0, 1, 0));
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();

        Vec3d desiredOrigin = eye.add(0.0, -0.20, 0.0).add(right.multiply(0.28)).add(look.multiply(0.82));
        BlockHitResult barrelCheck = level.raycast(new RaycastContext(
                eye, desiredOrigin, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, this
        ));
        Vec3d origin = barrelCheck.getType() != HitResult.Type.MISS ? eye : desiredOrigin;

        boolean shotgun = isHoldingShotgun();
        int pellets = shotgun ? 6 : 1;
        float baseDamage = shotgun ? (spec.damage() / 2.5F) : spec.damage();
        float effectiveAccuracy = Math.max(0.45F, Math.min(0.93F, spec.accuracy() + getTierAccuracyBonus()));
        double spread = shotgun ? 0.22 : (1.0 - effectiveAccuracy) * 0.14;

        SoundEvent pbFire = PointBlankBridge.getFireSound(heldItem);
        float pitch = 0.96F + this.random.nextFloat() * 0.08F;
        if (pbFire != null) {
            float vol = PointBlankBridge.getFireSoundVolume(heldItem);
            level.playSound(null, origin.x, origin.y, origin.z,
                    pbFire, SoundCategory.HOSTILE, vol, pitch);
        } else if (spec.weaponClass() == WeaponTable.WeaponClass.RANGED_VANILLA) {
            level.playSound(null, origin.x, origin.y, origin.z,
                    SoundEvents.ENTITY_ARROW_SHOOT, SoundCategory.HOSTILE, 0.95F, pitch);
        } else {
            level.playSound(null, origin.x, origin.y, origin.z,
                    SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.HOSTILE, 0.55F, shotgun ? 1.15F : 1.85F);
        }

        Vec3d baseDir = aimPoint.subtract(origin).normalize();
        for (int p = 0; p < pellets; p++) {
            Vec3d dir = baseDir.add(
                    (this.random.nextDouble() - 0.5) * spread,
                    (this.random.nextDouble() - 0.5) * spread,
                    (this.random.nextDouble() - 0.5) * spread
            ).normalize();

            Vec3d maxEnd = origin.add(dir.multiply(spec.effectiveRange()));
            BlockHitResult blockHit = level.raycast(new RaycastContext(
                    origin, maxEnd, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, this
            ));
            Vec3d endPos = blockHit.getType() != HitResult.Type.MISS ? blockHit.getPos() : maxEnd;

            Box searchBox = new Box(origin, endPos).expand(0.45);
            EntityHitResult entityHit = ProjectileUtil.raycast(
                    this, origin, endPos, searchBox,
                    e -> e instanceof LivingEntity le && this.canTarget(le) && !e.isSpectator() && e.canHit(),
                    origin.squaredDistanceTo(endPos)
            );

            boolean hitEntity = false;
            if (entityHit != null && entityHit.getEntity() instanceof LivingEntity hitLiving) {
                endPos = entityHit.getPos();
                hitEntity = true;
                boolean headshot = endPos.y >= hitLiving.getEyeY() - 0.18;
                float dmg = baseDamage * getTierDamageScale() * (headshot ? 1.25F : 1.0F);
                hitLiving.damage(level.getDamageSources().mobAttack(this), dmg);
                level.sendEntityStatus(hitLiving, (byte) 2);

                if (headshot) {
                    level.playSound(null, hitLiving.getX(), hitLiving.getEyeY(), hitLiving.getZ(),
                            SoundEvents.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.28F, 2.0F);
                } else {
                    SoundEvent hitSound = PointBlankBridge.getHitSound(spec.pistol());
                    if (hitSound != null) {
                        level.playSound(null, hitLiving.getX(), hitLiving.getEyeY(), hitLiving.getZ(),
                                hitSound, SoundCategory.HOSTILE, 1.0F, 1.0F);
                    }
                }
            }

            ShotFxPayload payload = new ShotFxPayload(
                    this.getId(), origin.x, origin.y, origin.z, endPos.x, endPos.y, endPos.z, hitEntity, false
            );
            for (ServerPlayerEntity player : PlayerLookup.tracking(this)) {
                if (player.squaredDistanceTo(this) <= 96.0 * 96.0) {
                    ServerPlayNetworking.send(player, payload);
                }
            }
        }
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putInt("SunburnTier", getTier());
        nbt.putFloat("SunburnPlates", getArmorPlates());
        nbt.putInt("SunburnSparePlates", sparePlates);
        nbt.putString("SunburnWeapon", this.dataTracker.get(WEAPON_ID));
        nbt.putBoolean("SunburnFriendly", isFriendly());
        nbt.putBoolean("SunburnLaser", isLaserEnabled());
        nbt.putBoolean("SunburnDropLoot", dropLoot);
        nbt.putBoolean("SunburnSilentRadio", silentRadio);
        if (customCallsign != null && !customCallsign.isEmpty()) {
            nbt.putString("SunburnCallsign", customCallsign);
        }
        if (!savedWeaponBeforePlate.isEmpty()) {
            nbt.putString("SunburnSavedWeapon", Registries.ITEM.getId(savedWeaponBeforePlate.getItem()).toString());
        }
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.contains("SunburnDropLoot")) {
            this.dropLoot = nbt.getBoolean("SunburnDropLoot");
        }
        if (nbt.contains("SunburnSilentRadio")) {
            this.silentRadio = nbt.getBoolean("SunburnSilentRadio");
        }
        if (nbt.contains("SunburnCallsign")) {
            this.customCallsign = nbt.getString("SunburnCallsign");
        }
        if (nbt.contains("SunburnTier")) {
            int t = Math.max(1, Math.min(3, nbt.getInt("SunburnTier")));
            this.dataTracker.set(TIER, t);
            float maxHp = getMaxHealthForTier(t);
            var maxHpAttr = this.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (maxHpAttr != null) maxHpAttr.setBaseValue(maxHp);
            if (!nbt.contains("Health") || this.getHealth() > maxHp) {
                this.setHealth(maxHp);
            }
            if (!nbt.contains("SunburnPlates")) {
                this.setArmorPlates(getBasePlateCountForTier(t) * PLATE_HP);
            }
            if (!nbt.contains("SunburnSparePlates")) {
                this.sparePlates = getBasePlateCountForTier(t);
            }
        }
        if (nbt.contains("SunburnFriendly")) {
            this.dataTracker.set(FRIENDLY, nbt.getBoolean("SunburnFriendly"));
        }
        if (nbt.contains("SunburnLaser")) {
            this.dataTracker.set(LASER_ENABLED, nbt.getBoolean("SunburnLaser"));
        } else {
            this.dataTracker.set(LASER_ENABLED, isFriendly() || getTier() >= 2);
        }
        if (nbt.contains("SunburnPlates")) {
            this.setArmorPlates(nbt.getFloat("SunburnPlates"));
        }
        if (nbt.contains("SunburnSparePlates")) {
            this.sparePlates = Math.max(0, nbt.getInt("SunburnSparePlates"));
        }
        if (nbt.contains("SunburnSavedWeapon")) {
            this.equipWeaponById(nbt.getString("SunburnSavedWeapon"));
        } else if (nbt.contains("SunburnWeapon")) {
            this.equipWeaponById(nbt.getString("SunburnWeapon"));
        }
        refreshCallsign();
        syncCommandTags();
    }
}
