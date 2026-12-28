package com.sunburn.ai.ai;

import com.sunburn.ai.entity.OperatorEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class SquadRadio {
    public enum RadioMode {
        CHAT,
        ACTION_BAR,
        OFF
    }

    public enum Callout {
        CONTACT,
        FLANKING,
        PLATING,
        RELOADING,
        TARGET_DOWN,
        PUSHING,
        LOW_HEALTH
    }

    private static volatile RadioMode mode = RadioMode.CHAT;

    private static final String[] HOSTILE_LINES_CONTACT = {
            "Contact! Target acquired, weapons free.",
            "Eyes on hostile — engaging!",
            "Movement spotted! Light 'em up!",
            "Visual confirmed. Opening fire!"
    };
    private static final String[] FRIENDLY_LINES_CONTACT = {
            "Contact front! Engaging hostile.",
            "Target locked — suppressing!",
            "Tango spotted, taking the shot.",
            "Threat identified. Moving to engage."
    };
    private static final String[] LINES_FLANKING = {
            "Moving to flank, keep eyes on 'em!",
            "Bounding left — cover my cross!",
            "Breaking angle, taking flank route.",
            "Hold suppression, I'm pushing wide."
    };
    private static final String[] LINES_PLATING = {
            "Armor cracked — falling back to replate!",
            "Plates shattered, popping a fresh one!",
            "Taking cover, slotting fresh armor!",
            "Hold my lane — swapping plates."
    };
    private static final String[] LINES_RELOADING = {
            "Changing mag! Cover me!",
            "Reloading — hold your angles!",
            "Dry! Swapping mag, give me two.",
            "Mag out, cover fire!"
    };
    private static final String[] LINES_DOWN = {
            "Tango down. Sector clear.",
            "Target neutralized. Scanning perimeter.",
            "One down. Stay frosty.",
            "Hostile eliminated. Hold tight."
    };
    private static final String[] LINES_PUSHING = {
            "Pushing up — stack on me!",
            "Closing distance, stay sharp.",
            "Advancing to contact."
    };
    private static final String[] LINES_LOW = {
            "I'm tagged bad! Need cover!",
            "Taking heavy fire — falling back!"
    };

    private static final Map<Integer, Long> LAST_ENTITY_CALL = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_TEAM_CALL = new ConcurrentHashMap<>();

    private SquadRadio() {}

    public static RadioMode getMode() {
        return mode;
    }

    public static void setMode(RadioMode newMode) {
        mode = newMode == null ? RadioMode.CHAT : newMode;
    }

    public static void broadcast(OperatorEntity op, Callout callout, LivingEntity target) {
        if (!(op.getWorld() instanceof ServerWorld world)) return;
        long now = System.currentTimeMillis();
        String teamKey = (op.isFriendly() ? "F:" : "H:") + callout.name();

        long entityLast = LAST_ENTITY_CALL.getOrDefault(op.getId(), 0L);
        if (now - entityLast < 4500L) return;
        long teamLast = LAST_TEAM_CALL.getOrDefault(teamKey, 0L);
        if (now - teamLast < 3200L) return;

        LAST_ENTITY_CALL.put(op.getId(), now);
        LAST_TEAM_CALL.put(teamKey, now);
        if (LAST_ENTITY_CALL.size() > 256) {
            LAST_ENTITY_CALL.entrySet().removeIf(e -> now - e.getValue() > 30000L);
        }

        op.triggerSignalAnimation(18);
        Vector3f color = op.isFriendly()
                ? new Vector3f(0.18F, 0.95F, 0.42F)
                : new Vector3f(1.0F, 0.30F, 0.16F);
        world.spawnParticles(
                new DustParticleEffect(color, 1.15F),
                op.getX(), op.getEyeY() + 0.55, op.getZ(),
                8, 0.22, 0.18, 0.22, 0.02
        );

        if (target != null && target.isAlive() && (callout == Callout.CONTACT || callout == Callout.FLANKING || callout == Callout.PUSHING)) {
            Box squadBox = op.getBoundingBox().expand(28.0);
            List<OperatorEntity> mates = world.getEntitiesByClass(OperatorEntity.class, squadBox,
                    other -> other != op && other.isAlive() && other.isFriendly() == op.isFriendly());
            for (OperatorEntity mate : mates) {
                if (mate.getTarget() == null && mate.canTarget(target)) {
                    mate.setTarget(target);
                }
            }
        }

        if (mode == RadioMode.OFF || op.isSilentRadio()) return;

        world.playSound(null, op.getX(), op.getEyeY(), op.getZ(),
                SoundEvents.BLOCK_NOTE_BLOCK_BIT.value(), SoundCategory.HOSTILE,
                0.35F, op.isFriendly() ? 1.55F : 1.15F);

        String line = pickLine(op, callout);
        String prefix = op.isFriendly()
                ? "§8[§a" + op.getCallsign() + "§8] §7"
                : "§8[§c" + op.getCallsign() + "§8] §7";
        Text msg = Text.literal(prefix + line);
        boolean overlay = (mode == RadioMode.ACTION_BAR);

        Box playerBox = op.getBoundingBox().expand(32.0);
        for (ServerPlayerEntity player : world.getEntitiesByClass(ServerPlayerEntity.class, playerBox, p -> p.isAlive())) {
            player.sendMessage(msg, overlay);
        }
    }

    private static String pickLine(OperatorEntity op, Callout callout) {
        String[] pool = switch (callout) {
            case CONTACT -> op.isFriendly() ? FRIENDLY_LINES_CONTACT : HOSTILE_LINES_CONTACT;
            case FLANKING -> LINES_FLANKING;
            case PLATING -> LINES_PLATING;
            case RELOADING -> LINES_RELOADING;
            case TARGET_DOWN -> LINES_DOWN;
            case PUSHING -> LINES_PUSHING;
            case LOW_HEALTH -> LINES_LOW;
        };
        return pool[op.getRandom().nextInt(pool.length)];
    }
}
