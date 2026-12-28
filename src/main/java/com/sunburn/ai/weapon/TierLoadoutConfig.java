package com.sunburn.ai.weapon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.sunburn.ai.SunburnAIMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class TierLoadoutConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("sunburn_ai_loadouts.json");
    private static final Map<Integer, String> TIER_WEAPONS = new ConcurrentHashMap<>();

    private TierLoadoutConfig() {}

    public static void load() {
        try {
            if (!Files.exists(CONFIG_PATH)) return;
            String raw = Files.readString(CONFIG_PATH);
            JsonObject obj = GSON.fromJson(raw, JsonObject.class);
            if (obj == null) return;
            for (int t = 1; t <= 3; t++) {
                String key = "t" + t;
                if (obj.has(key) && !obj.get(key).isJsonNull()) {
                    String val = obj.get(key).getAsString().trim();
                    if (!val.isEmpty()) {
                        TIER_WEAPONS.put(t, val);
                    }
                }
            }
        } catch (Throwable t) {
            SunburnAIMod.LOGGER.warn("[Sunburn AI] Failed to load tier loadouts config: {}", t.getMessage());
        }
    }

    public static void save() {
        try {
            JsonObject obj = new JsonObject();
            for (int t = 1; t <= 3; t++) {
                String val = TIER_WEAPONS.get(t);
                if (val != null && !val.isEmpty()) {
                    obj.addProperty("t" + t, val);
                }
            }
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(obj));
        } catch (Throwable t) {
            SunburnAIMod.LOGGER.warn("[Sunburn AI] Failed to save tier loadouts config: {}", t.getMessage());
        }
    }

    public static void setTierWeapon(int tier, ItemStack stack) {
        int t = clampTier(tier);
        if (stack == null || stack.isEmpty()) {
            TIER_WEAPONS.remove(t);
        } else {
            Identifier id = Registries.ITEM.getId(stack.getItem());
            TIER_WEAPONS.put(t, id.toString());
        }
        save();
    }

    public static void clearTierWeapon(int tier) {
        TIER_WEAPONS.remove(clampTier(tier));
        save();
    }

    public static String getTierWeaponId(int tier) {
        return TIER_WEAPONS.get(clampTier(tier));
    }

    public static ItemStack createTierWeaponStack(int tier) {
        String rawId = getTierWeaponId(tier);
        if (rawId == null || rawId.isEmpty()) return ItemStack.EMPTY;
        Identifier parsed = Identifier.tryParse(rawId);
        if (parsed == null) return ItemStack.EMPTY;
        Item item = Registries.ITEM.get(parsed);
        if (item == null || item == Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(item);
    }

    private static int clampTier(int tier) {
        return Math.max(1, Math.min(3, tier));
    }
}
