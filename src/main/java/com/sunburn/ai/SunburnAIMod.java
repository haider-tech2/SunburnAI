package com.sunburn.ai;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.sunburn.ai.ai.SquadRadio;
import com.sunburn.ai.entity.OperatorEntity;
import com.sunburn.ai.entity.OperatorT1Entity;
import com.sunburn.ai.entity.OperatorT2Entity;
import com.sunburn.ai.entity.OperatorT3Entity;
import com.sunburn.ai.net.ShotFxPayload;
import com.sunburn.ai.weapon.TierLoadoutConfig;
import com.sunburn.ai.weapon.WeaponTable;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.Vec3ArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

public class SunburnAIMod implements ModInitializer {
    public static final String MOD_ID = "sunburn_ai";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final EntityType<OperatorEntity> OPERATOR = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(MOD_ID, "operator"),
            EntityType.Builder.create(OperatorEntity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6F, 1.8F)
                    .maxTrackingRange(96)
                    .build()
    );

    public static final EntityType<OperatorT1Entity> OPERATOR_T1 = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(MOD_ID, "operator_t1"),
            EntityType.Builder.create(OperatorT1Entity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6F, 1.8F)
                    .maxTrackingRange(96)
                    .build()
    );

    public static final EntityType<OperatorT2Entity> OPERATOR_T2 = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(MOD_ID, "operator_t2"),
            EntityType.Builder.create(OperatorT2Entity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6F, 1.8F)
                    .maxTrackingRange(96)
                    .build()
    );

    public static final EntityType<OperatorT3Entity> OPERATOR_T3 = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(MOD_ID, "operator_t3"),
            EntityType.Builder.create(OperatorT3Entity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6F, 1.8F)
                    .maxTrackingRange(96)
                    .build()
    );

    private static final List<String> TIER_SUGGESTIONS = List.of("t1", "t2", "t3");
    private static final List<String> MODE_SUGGESTIONS = List.of("hostile", "friendly");
    private static final List<String> FILTER_SUGGESTIONS = List.of("all", "hostile", "friendly");
    private static final List<String> RADIO_SUGGESTIONS = List.of("chat", "actionbar", "off");
    private static final List<String> TIER_AND_WEAPON_SUGGESTIONS = List.of(
            "t1", "t2", "t3", "hostile", "friendly", "m4a1", "ak47", "mp7", "deserteagle", "glock17"
    );
    private static final List<String> MODE_AND_WEAPON_SUGGESTIONS = List.of(
            "hostile", "friendly", "m4a1", "ak47", "mp7", "deserteagle", "glock17"
    );

    @Override
    public void onInitialize() {
        TierLoadoutConfig.load();
        PayloadTypeRegistry.playS2C().register(ShotFxPayload.ID, ShotFxPayload.CODEC);

        FabricDefaultAttributeRegistry.register(OPERATOR, OperatorEntity.createOperatorAttributes());
        FabricDefaultAttributeRegistry.register(OPERATOR_T1, OperatorEntity.createOperatorAttributes());
        FabricDefaultAttributeRegistry.register(OPERATOR_T2, OperatorEntity.createOperatorAttributes());
        FabricDefaultAttributeRegistry.register(OPERATOR_T3, OperatorEntity.createOperatorAttributes());

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(CommandManager.literal("sunburn")
                    .requires(source -> source.hasPermissionLevel(2))

                    // Console & zombies.sk safe:
                    // /sunburn at <x> <y> <z> <t1|t2|t3> <hostile|friendly> [count] [weapon]
                    .then(CommandManager.literal("at")
                            .then(CommandManager.argument("pos", Vec3ArgumentType.vec3())
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests((ctx, builder) -> CommandSource.suggestMatching(TIER_SUGGESTIONS, builder))
                                            .then(CommandManager.argument("mode", StringArgumentType.word())
                                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(MODE_SUGGESTIONS, builder))
                                                    .executes(ctx -> spawnAt(
                                                            ctx.getSource(),
                                                            Vec3ArgumentType.getVec3(ctx, "pos"),
                                                            parseTierOrDefault(StringArgumentType.getString(ctx, "tier")),
                                                            parseFriendly(StringArgumentType.getString(ctx, "mode")),
                                                            1,
                                                            null
                                                    ))
                                                    .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 20))
                                                            .executes(ctx -> spawnAt(
                                                                    ctx.getSource(),
                                                                    Vec3ArgumentType.getVec3(ctx, "pos"),
                                                                    parseTierOrDefault(StringArgumentType.getString(ctx, "tier")),
                                                                    parseFriendly(StringArgumentType.getString(ctx, "mode")),
                                                                    IntegerArgumentType.getInteger(ctx, "count"),
                                                                    null
                                                            ))
                                                            .then(CommandManager.argument("weapon", StringArgumentType.greedyString())
                                                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(WeaponTable.SUGGESTIONS, builder))
                                                                    .executes(ctx -> spawnAt(
                                                                            ctx.getSource(),
                                                                            Vec3ArgumentType.getVec3(ctx, "pos"),
                                                                            parseTierOrDefault(StringArgumentType.getString(ctx, "tier")),
                                                                            parseFriendly(StringArgumentType.getString(ctx, "mode")),
                                                                            IntegerArgumentType.getInteger(ctx, "count"),
                                                                            StringArgumentType.getString(ctx, "weapon").trim()
                                                                    ))
                                                            )
                                                    )
                                            )
                                    )
                            )
                    )

                    // Quick player-relative shorthand: /sunburn spawn [tier] [hostile|friendly|weapon] [weapon]
                    .then(CommandManager.literal("spawn")
                            .executes(ctx -> spawnFromPlayer(ctx.getSource(), 1, false, null))
                            .then(CommandManager.argument("arg1", StringArgumentType.word())
                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(TIER_AND_WEAPON_SUGGESTIONS, builder))
                                    .executes(ctx -> {
                                        String a1 = StringArgumentType.getString(ctx, "arg1").toLowerCase();
                                        int t = parseTier(a1);
                                        if (t > 0) return spawnFromPlayer(ctx.getSource(), t, false, null);
                                        if (a1.equals("friendly")) return spawnFromPlayer(ctx.getSource(), 1, true, null);
                                        if (a1.equals("hostile")) return spawnFromPlayer(ctx.getSource(), 1, false, null);
                                        return spawnFromPlayer(ctx.getSource(), 1, false, a1);
                                    })
                                    .then(CommandManager.argument("arg2", StringArgumentType.word())
                                            .suggests((ctx, builder) -> CommandSource.suggestMatching(MODE_AND_WEAPON_SUGGESTIONS, builder))
                                            .executes(ctx -> {
                                                String a1 = StringArgumentType.getString(ctx, "arg1").toLowerCase();
                                                String a2 = StringArgumentType.getString(ctx, "arg2").toLowerCase();
                                                int t = Math.max(1, parseTier(a1));
                                                if (a2.equals("friendly")) return spawnFromPlayer(ctx.getSource(), t, true, null);
                                                if (a2.equals("hostile")) return spawnFromPlayer(ctx.getSource(), t, false, null);
                                                return spawnFromPlayer(ctx.getSource(), t, false, a2);
                                            })
                                            .then(CommandManager.argument("weapon", StringArgumentType.greedyString())
                                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(WeaponTable.SUGGESTIONS, builder))
                                                    .executes(ctx -> {
                                                        String a1 = StringArgumentType.getString(ctx, "arg1").toLowerCase();
                                                        String a2 = StringArgumentType.getString(ctx, "arg2").toLowerCase();
                                                        String w = StringArgumentType.getString(ctx, "weapon").trim();
                                                        int t = Math.max(1, parseTier(a1));
                                                        boolean friendly = a2.equals("friendly");
                                                        return spawnFromPlayer(ctx.getSource(), t, friendly, w);
                                                    })
                                            )
                                    )
                            )
                    )

                    // /sunburn clear [all|hostile|friendly] [radius]
                    .then(CommandManager.literal("clear")
                            .executes(ctx -> clearOperators(ctx.getSource(), "all", -1))
                            .then(CommandManager.argument("filter", StringArgumentType.word())
                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(FILTER_SUGGESTIONS, builder))
                                    .executes(ctx -> clearOperators(ctx.getSource(), StringArgumentType.getString(ctx, "filter").toLowerCase(), -1))
                                    .then(CommandManager.argument("radius", IntegerArgumentType.integer(1, 512))
                                            .executes(ctx -> clearOperators(
                                                    ctx.getSource(),
                                                    StringArgumentType.getString(ctx, "filter").toLowerCase(),
                                                    IntegerArgumentType.getInteger(ctx, "radius")
                                            ))
                                    )
                            )
                    )

                    // /sunburn count [all|hostile|friendly]
                    .then(CommandManager.literal("count")
                            .executes(ctx -> countOperators(ctx.getSource(), "all"))
                            .then(CommandManager.argument("filter", StringArgumentType.word())
                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(FILTER_SUGGESTIONS, builder))
                                    .executes(ctx -> countOperators(ctx.getSource(), StringArgumentType.getString(ctx, "filter").toLowerCase()))
                            )
                    )

                    // /sunburn radio <chat|actionbar|off>
                    .then(CommandManager.literal("radio")
                            .then(CommandManager.argument("mode", StringArgumentType.word())
                                    .suggests((ctx, builder) -> CommandSource.suggestMatching(RADIO_SUGGESTIONS, builder))
                                    .executes(ctx -> {
                                        String modeStr = StringArgumentType.getString(ctx, "mode").toLowerCase();
                                        SquadRadio.RadioMode mode = switch (modeStr) {
                                            case "actionbar", "bar", "hud" -> SquadRadio.RadioMode.ACTION_BAR;
                                            case "off", "mute", "silent" -> SquadRadio.RadioMode.OFF;
                                            default -> SquadRadio.RadioMode.CHAT;
                                        };
                                        SquadRadio.setMode(mode);
                                        ctx.getSource().sendFeedback(
                                                () -> Text.literal("§8[§6Sunburn AI§8] §7Radio mode set to §f" + mode.name()),
                                                false
                                        );
                                        return 1;
                                    })
                            )
                    )

                    // /sunburn weapon <set|get|clear> <t1|t2|t3>
                    .then(CommandManager.literal("weapon")
                            .then(CommandManager.literal("set")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests((ctx, builder) -> CommandSource.suggestMatching(TIER_SUGGESTIONS, builder))
                                            .executes(ctx -> {
                                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                                int tier = parseTier(StringArgumentType.getString(ctx, "tier").toLowerCase());
                                                if (tier <= 0) {
                                                    ctx.getSource().sendError(Text.literal("§c[Sunburn AI] Use t1, t2, or t3."));
                                                    return 0;
                                                }
                                                ItemStack held = player.getMainHandStack();
                                                if (held.isEmpty()) {
                                                    ctx.getSource().sendError(Text.literal("§c[Sunburn AI] Hold the weapon you want to assign in your main hand!"));
                                                    return 0;
                                                }
                                                TierLoadoutConfig.setTierWeapon(tier, held);
                                                WeaponTable.WeaponSpec spec = WeaponTable.classifyItem(held);
                                                ctx.getSource().sendFeedback(() -> Text.literal(
                                                        "§a[Sunburn AI] T" + tier + " default weapon set to §f"
                                                                + Registries.ITEM.getId(held.getItem())
                                                                + " §7(" + spec.weaponClass().name() + ", dmg=" + spec.damage() + ")"
                                                ), false);
                                                return 1;
                                            })
                                    )
                            )
                            .then(CommandManager.literal("clear")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests((ctx, builder) -> CommandSource.suggestMatching(TIER_SUGGESTIONS, builder))
                                            .executes(ctx -> {
                                                int tier = parseTier(StringArgumentType.getString(ctx, "tier").toLowerCase());
                                                if (tier <= 0) {
                                                    ctx.getSource().sendError(Text.literal("§c[Sunburn AI] Use t1, t2, or t3."));
                                                    return 0;
                                                }
                                                TierLoadoutConfig.clearTierWeapon(tier);
                                                ctx.getSource().sendFeedback(() -> Text.literal(
                                                        "§e[Sunburn AI] T" + tier + " weapon reset to random default pool."
                                                ), false);
                                                return 1;
                                            })
                                    )
                            )
                            .then(CommandManager.literal("get")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests((ctx, builder) -> CommandSource.suggestMatching(TIER_SUGGESTIONS, builder))
                                            .executes(ctx -> {
                                                int tier = parseTier(StringArgumentType.getString(ctx, "tier").toLowerCase());
                                                if (tier <= 0) {
                                                    ctx.getSource().sendError(Text.literal("§c[Sunburn AI] Use t1, t2, or t3."));
                                                    return 0;
                                                }
                                                String id = TierLoadoutConfig.getTierWeaponId(tier);
                                                ctx.getSource().sendFeedback(() -> Text.literal(
                                                        "§7[Sunburn AI] T" + tier + " weapon: §f"
                                                                + (id == null ? "(random preset pool)" : id)
                                                ), false);
                                                return 1;
                                            })
                                    )
                            )
                    )
            );
        });
    }

    private static int parseTier(String s) {
        return switch (s.toLowerCase()) {
            case "t1", "1", "tier1" -> 1;
            case "t2", "2", "tier2" -> 2;
            case "t3", "3", "tier3" -> 3;
            default -> 0;
        };
    }

    private static int parseTierOrDefault(String s) {
        int t = parseTier(s);
        return t > 0 ? t : 1;
    }

    private static boolean parseFriendly(String s) {
        return s.equalsIgnoreCase("friendly") || s.equalsIgnoreCase("bravo") || s.equalsIgnoreCase("ally");
    }

    private static int spawnFromPlayer(ServerCommandSource source, int tier, boolean friendly, String weaponId) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("§c[Sunburn AI] Console must use: /sunburn at <x> <y> <z> <t1|t2|t3> <hostile|friendly> [count] [weapon]"));
            return 0;
        }
        Vec3d pos = player.getPos().add(player.getRotationVector().multiply(6.0));
        return spawnAt(source, new Vec3d(pos.x, player.getY(), pos.z), tier, friendly, 1, weaponId, player.getYaw() + 180.0F);
    }

    private static int spawnAt(ServerCommandSource source, Vec3d basePos, int tier, boolean friendly, int count, String weaponId) {
        return spawnAt(source, basePos, tier, friendly, count, weaponId, 0.0F);
    }

    private static int spawnAt(ServerCommandSource source, Vec3d basePos, int tier, boolean friendly, int count, String weaponId, float yaw) {
        ServerWorld world = source.getWorld();
        String lastWeapon = "unknown";
        String lastCallsign = "";

        for (int i = 0; i < count; i++) {
            double ox = 0.0;
            double oz = 0.0;
            if (count > 1) {
                double angle = (Math.PI * 2.0 * i) / count;
                double radius = count <= 4 ? 1.35 : 2.15;
                ox = Math.cos(angle) * radius;
                oz = Math.sin(angle) * radius;
            }

            OperatorEntity op = switch (tier) {
                case 2 -> new OperatorT2Entity(OPERATOR_T2, world);
                case 3 -> new OperatorT3Entity(OPERATOR_T3, world);
                default -> new OperatorT1Entity(OPERATOR_T1, world);
            };
            op.refreshPositionAndAngles(basePos.x + ox, basePos.y, basePos.z + oz, yaw, 0.0F);
            op.applyTier(tier);
            op.setFriendly(friendly);

            if (weaponId != null && !weaponId.isEmpty()) {
                op.equipWeaponById(weaponId);
            } else {
                ItemStack tierStack = TierLoadoutConfig.createTierWeaponStack(tier);
                if (!tierStack.isEmpty()) {
                    op.equipCustomWeapon(tierStack);
                } else {
                    op.equipWeaponById(WeaponTable.randomSpec().id());
                }
            }

            world.spawnEntity(op);
            lastWeapon = Registries.ITEM.getId(op.getMainHandStack().getItem()).toString();
            lastCallsign = op.getCallsign();
        }

        int plates = OperatorEntity.getBasePlateCountForTier(tier);
        String modeStr = friendly ? "§aFRIENDLY" : "§cHOSTILE";
        String finalWeapon = lastWeapon;
        String finalCallsign = count == 1 ? " (" + lastCallsign + ")" : " x" + count;

        source.sendFeedback(() -> Text.literal(
                "§8[§6Sunburn AI§8] §fSpawned " + modeStr + " §fT" + tier + finalCallsign
                        + " §7— " + ((int) OperatorEntity.getMaxHealthForTier(tier) / 2) + " hearts + "
                        + plates + " plate" + (plates > 1 ? "s" : "") + " | §f" + finalWeapon
        ), false);
        return count;
    }

    private static int clearOperators(ServerCommandSource source, String filter, int radius) {
        ServerWorld world = source.getWorld();
        Vec3d origin = source.getPosition();
        List<OperatorEntity> targets = new ArrayList<>();

        if (radius > 0) {
            Box box = new Box(origin.x - radius, origin.y - radius, origin.z - radius,
                    origin.x + radius, origin.y + radius, origin.z + radius);
            targets.addAll(world.getEntitiesByClass(OperatorEntity.class, box, op -> matchesFilter(op, filter)));
        } else {
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof OperatorEntity op && matchesFilter(op, filter)) {
                    targets.add(op);
                }
            }
        }

        for (OperatorEntity op : targets) {
            op.discard();
        }

        int removed = targets.size();
        source.sendFeedback(() -> Text.literal(
                "§8[§6Sunburn AI§8] §7Cleared §f" + removed + " §7operator(s) [filter=" + filter + "]"
        ), false);
        return removed;
    }

    private static int countOperators(ServerCommandSource source, String filter) {
        ServerWorld world = source.getWorld();
        int count = 0;
        for (Entity entity : world.iterateEntities()) {
            if (entity instanceof OperatorEntity op && op.isAlive() && matchesFilter(op, filter)) {
                count++;
            }
        }
        int finalCount = count;
        source.sendFeedback(() -> Text.literal(
                "§8[§6Sunburn AI§8] §7Active operators [" + filter + "]: §f" + finalCount
        ), false);
        return finalCount;
    }

    private static boolean matchesFilter(OperatorEntity op, String filter) {
        return switch (filter) {
            case "friendly", "bravo", "ally" -> op.isFriendly();
            case "hostile", "shadow", "enemy" -> !op.isFriendly();
            default -> true;
        };
    }
}
