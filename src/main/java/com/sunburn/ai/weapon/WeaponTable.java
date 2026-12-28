package com.sunburn.ai.weapon;

import com.sunburn.ai.SunburnAIMod;
import net.minecraft.item.*;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public final class WeaponTable {
    public enum WeaponClass {
        GUN,
        RANGED_VANILLA,
        MELEE
    }

    public record WeaponSpec(
            String id,
            WeaponClass weaponClass,
            float damage,
            int rpm,
            int magSize,
            int reloadTicks,
            float accuracy,
            float effectiveRange,
            boolean automatic,
            boolean pistol,
            int burstMin,
            int burstMax
    ) {
        public int intervalTicks() {
            return Math.max(2, (int) Math.round(1200.0 / Math.max(60, rpm)));
        }
    }

    public static final Map<String, WeaponSpec> STAPLES = Map.of(
            "m4a1",        new WeaponSpec("m4a1",        WeaponClass.GUN, 6.0F, 720, 30, 42, 0.78F, 42.0F, true,  false, 3, 5),
            "ak47",        new WeaponSpec("ak47",        WeaponClass.GUN, 7.2F, 560, 30, 44, 0.75F, 40.0F, true,  false, 3, 4),
            "mp7",         new WeaponSpec("mp7",         WeaponClass.GUN, 3.8F, 880, 40, 38, 0.70F, 28.0F, true,  false, 4, 6),
            "deserteagle", new WeaponSpec("deserteagle", WeaponClass.GUN, 8.5F, 420,  8, 30, 0.84F, 34.0F, false, true,  1, 2),
            "glock17",     new WeaponSpec("glock17",     WeaponClass.GUN, 4.0F, 680, 17, 30, 0.76F, 26.0F, false, true,  2, 3)
    );

    public static final List<String> POOL = List.of("m4a1", "ak47", "mp7", "deserteagle", "glock17");
    public static final List<String> SUGGESTIONS = List.of("m4a1", "ak47", "mp7", "deserteagle", "glock17", "m4", "ak", "deagle", "pistol");
    private static final Random RNG = new Random();
    private static boolean warnedMissingPb = false;

    public static String resolveId(String input) {
        if (input == null || input.isEmpty()) return "m4a1";
        String key = input.toLowerCase(Locale.ROOT);
        return switch (key) {
            case "m4", "m4a1" -> "m4a1";
            case "ak", "ak47" -> "ak47";
            case "deagle", "deserteagle" -> "deserteagle";
            case "pistol", "glock", "glock17" -> "glock17";
            case "mp7" -> "mp7";
            default -> key;
        };
    }

    public static WeaponSpec getSpec(String id) {
        String resolved = resolveId(id);
        WeaponSpec preset = STAPLES.get(resolved);
        if (preset != null) return preset;
        Identifier parsed = Identifier.tryParse(resolved.contains(":") ? resolved : "pointblank:" + resolved);
        if (parsed != null) {
            Item item = Registries.ITEM.get(parsed);
            if (item != null && item != Items.AIR) {
                return classifyItem(new ItemStack(item));
            }
        }
        return STAPLES.get("m4a1");
    }

    public static WeaponSpec randomSpec() {
        return STAPLES.get(POOL.get(RNG.nextInt(POOL.size())));
    }

    /**
     * Dynamically adapts to ANY held ItemStack (Point Blank gun, modded gun, bow, crossbow, sword, axe, etc.)
     */
    public static WeaponSpec classifyItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new WeaponSpec("unarmed", WeaponClass.MELEE, 3.0F, 120, 1, 0, 1.0F, 3.0F, false, false, 1, 1);
        }

        Item item = stack.getItem();
        Identifier id = Registries.ITEM.getId(item);
        String fullId = id.toString().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);

        // Exact staple match first
        WeaponSpec staple = STAPLES.get(resolveId(path));
        if (staple != null) return staple;

        // Point Blank or gun-like modded weapon
        if (PointBlankBridge.isGunItem(item) || looksLikeGun(fullId, path)) {
            if (containsAny(path, "sniper", "awp", "barrett", "m200", "dmr", "marksman", "svd", "kar98", "mosin", "sr25", "m110")) {
                return new WeaponSpec(fullId, WeaponClass.GUN, 9.5F, 140, 8, 46, 0.90F, 56.0F, false, false, 1, 1);
            }
            if (containsAny(path, "shotgun", "benelli", "spas", "aa12", "m870", "m1014", "bryson", "pump", "db", "saiga")) {
                return new WeaponSpec(fullId, WeaponClass.GUN, 7.5F, 180, 6, 48, 0.62F, 18.0F, false, false, 1, 1);
            }
            if (containsAny(path, "lmg", "m249", "pkp", "rpk", "mg", "minigun", "gatling")) {
                return new WeaponSpec(fullId, WeaponClass.GUN, 5.2F, 720, 60, 60, 0.68F, 40.0F, true, false, 5, 8);
            }
            if (containsAny(path, "smg", "mp5", "mp7", "p90", "ump", "vector", "uzi", "mac", "fennec", "vel", "pp19", "bizon")) {
                return new WeaponSpec(fullId, WeaponClass.GUN, 3.8F, 860, 32, 36, 0.71F, 28.0F, true, false, 4, 6);
            }
            if (containsAny(path, "pistol", "glock", "deagle", "m9", "m1911", "usp", "revolver", "magnum", "handgun", "beretta", "five", "p226")) {
                return new WeaponSpec(fullId, WeaponClass.GUN, 4.8F, 520, 14, 28, 0.78F, 28.0F, false, true, 1, 3);
            }
            // Generic rifle / carbine / unknown gun
            return new WeaponSpec(fullId, WeaponClass.GUN, 5.8F, 640, 28, 42, 0.77F, 40.0F, true, false, 3, 5);
        }

        // Vanilla ranged weapons
        if (item instanceof CrossbowItem) {
            return new WeaponSpec(fullId, WeaponClass.RANGED_VANILLA, 7.0F, 100, 1, 28, 0.80F, 34.0F, false, false, 1, 1);
        }
        if (item instanceof BowItem) {
            return new WeaponSpec(fullId, WeaponClass.RANGED_VANILLA, 6.0F, 110, 1, 22, 0.78F, 32.0F, false, false, 1, 1);
        }
        if (item instanceof TridentItem) {
            return new WeaponSpec(fullId, WeaponClass.MELEE, 7.5F, 100, 1, 0, 1.0F, 3.8F, false, false, 1, 1);
        }

        // Melee weapons (swords, axes, maces, anything else)
        if (item instanceof SwordItem) {
            return new WeaponSpec(fullId, WeaponClass.MELEE, 6.0F, 140, 1, 0, 1.0F, 3.2F, false, false, 1, 1);
        }
        if (item instanceof AxeItem) {
            return new WeaponSpec(fullId, WeaponClass.MELEE, 7.5F, 95, 1, 0, 1.0F, 3.2F, false, false, 1, 1);
        }
        if (item instanceof MaceItem) {
            return new WeaponSpec(fullId, WeaponClass.MELEE, 8.5F, 80, 1, 0, 1.0F, 3.4F, false, false, 1, 1);
        }
        return new WeaponSpec(fullId, WeaponClass.MELEE, 4.0F, 120, 1, 0, 1.0F, 3.0F, false, false, 1, 1);
    }

    private static boolean looksLikeGun(String fullId, String path) {
        if (fullId.startsWith("pointblank:") || fullId.startsWith("tacz:") || fullId.startsWith("guns:")) {
            return true;
        }
        return containsAny(path, "rifle", "carbine", "smg", "pistol", "shotgun", "sniper", "lmg", "blaster", "gun", "ak", "m4", "mp5", "mp7", "glock", "deagle", "scar", "hk");
    }

    private static boolean containsAny(String s, String... tokens) {
        for (String tok : tokens) {
            if (s.contains(tok)) return true;
        }
        return false;
    }

    public static ItemStack getItemStackById(String id) {
        if (id == null || id.isEmpty()) return new ItemStack(Items.CROSSBOW);
        String resolved = resolveId(id);
        Identifier parsed = resolved.contains(":") ? Identifier.tryParse(resolved) : Identifier.of("pointblank", resolved);
        if (parsed != null) {
            Item item = Registries.ITEM.get(parsed);
            if (item != null && item != Items.AIR) {
                return new ItemStack(item);
            }
        }
        // Try vanilla namespace fallback
        if (!resolved.contains(":")) {
            Item vanilla = Registries.ITEM.get(Identifier.of("minecraft", resolved));
            if (vanilla != null && vanilla != Items.AIR) {
                return new ItemStack(vanilla);
            }
        }
        if (!warnedMissingPb) {
            warnedMissingPb = true;
            SunburnAIMod.LOGGER.warn("[Sunburn AI] Weapon '{}' not found in registry, falling back to crossbow.", id);
        }
        return new ItemStack(Items.CROSSBOW);
    }
}
