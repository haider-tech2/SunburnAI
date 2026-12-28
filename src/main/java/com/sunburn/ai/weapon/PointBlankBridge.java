package com.sunburn.ai.weapon;

import com.sunburn.ai.SunburnAIMod;
import net.minecraft.item.Item;
import net.minecraft.sound.SoundEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class PointBlankBridge {
    private static boolean initialized = false;
    private static Class<?> gunItemClass;
    private static Method getFireSoundMethod;
    private static Method getFireSoundVolumeMethod;
    private static Object pistolHitSupplier;
    private static Object hitHeavySupplier;

    private PointBlankBridge() {}

    private static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            gunItemClass = Class.forName("com.vicmatskiv.pointblank.item.GunItem");
            getFireSoundMethod = gunItemClass.getMethod("getFireSound");
            getFireSoundVolumeMethod = gunItemClass.getMethod("getFireSoundVolume");
            SunburnAIMod.LOGGER.info("[Sunburn AI] Hooked Point Blank GunItem sound methods.");
        } catch (Throwable t) {
            SunburnAIMod.LOGGER.warn("[Sunburn AI] Point Blank GunItem sounds unavailable ({}), falling back to vanilla sounds.", t.getClass().getSimpleName());
        }

        try {
            Class<?> soundRegClass = Class.forName("com.vicmatskiv.pointblank.registry.SoundRegistry");
            Field pistolField = soundRegClass.getField("PISTOL_HIT");
            Field heavyField = soundRegClass.getField("HIT_HEAVY");
            pistolHitSupplier = pistolField.get(null);
            hitHeavySupplier = heavyField.get(null);
            SunburnAIMod.LOGGER.info("[Sunburn AI] Hooked Point Blank SoundRegistry hit sounds.");
        } catch (Throwable t) {
            SunburnAIMod.LOGGER.warn("[Sunburn AI] Point Blank SoundRegistry hit sounds unavailable ({}).", t.getClass().getSimpleName());
        }
    }

    public static boolean isGunItem(Item item) {
        init();
        return gunItemClass != null && gunItemClass.isInstance(item);
    }

    public static SoundEvent getFireSound(Item item) {
        init();
        if (getFireSoundMethod == null || gunItemClass == null || !gunItemClass.isInstance(item)) {
            return null;
        }
        try {
            return unwrapSound(getFireSoundMethod.invoke(item));
        } catch (Throwable t) {
            return null;
        }
    }

    public static float getFireSoundVolume(Item item) {
        init();
        if (getFireSoundVolumeMethod == null || gunItemClass == null || !gunItemClass.isInstance(item)) {
            return 2.0F;
        }
        try {
            Object val = getFireSoundVolumeMethod.invoke(item);
            if (val instanceof Number num) {
                return Math.max(num.floatValue(), 2.0F);
            }
        } catch (Throwable ignored) {}
        return 2.0F;
    }

    public static SoundEvent getHitSound(boolean isPistol) {
        init();
        Object holder = isPistol ? pistolHitSupplier : hitHeavySupplier;
        if (holder == null) return null;
        return unwrapSound(holder);
    }

    private static SoundEvent unwrapSound(Object obj) {
        if (obj == null) return null;
        if (obj instanceof SoundEvent se) return se;
        try {
            Method get = obj.getClass().getMethod("get");
            Object result = get.invoke(obj);
            if (result instanceof SoundEvent se) return se;
        } catch (Throwable ignored) {}
        return null;
    }
}
