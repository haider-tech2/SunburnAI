package com.sunburn.ai.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.sunburn.ai.SunburnAIMod;
import com.sunburn.ai.entity.OperatorEntity;
import com.sunburn.ai.net.ShotFxPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class SunburnAIClient implements ClientModInitializer {
    private record GlowTracer(Vec3d start, Vec3d end, long startMs, long expireMs, boolean hitEntity, int tier, boolean friendly) {}
    private record PlateBreakFx(Vec3d center, long startMs, long expireMs) {}

    private static final List<GlowTracer> TRACERS = new CopyOnWriteArrayList<>();
    private static final List<PlateBreakFx> PLATE_BREAKS = new CopyOnWriteArrayList<>();
    private static final Map<Integer, Long> LAST_SHOT_MS = new ConcurrentHashMap<>();

    public static float getRecoilFactor(int entityId) {
        Long shotTime = LAST_SHOT_MS.get(entityId);
        if (shotTime == null) return 0.0F;
        long elapsed = System.currentTimeMillis() - shotTime;
        if (elapsed >= 140L || elapsed < 0L) return 0.0F;
        return 1.0F - (elapsed / 140.0F);
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(SunburnAIMod.OPERATOR, OperatorRenderer::new);
        EntityRendererRegistry.register(SunburnAIMod.OPERATOR_T1, OperatorRenderer::new);
        EntityRendererRegistry.register(SunburnAIMod.OPERATOR_T2, OperatorRenderer::new);
        EntityRendererRegistry.register(SunburnAIMod.OPERATOR_T3, OperatorRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(ShotFxPayload.ID, (payload, ctx) -> {
            long now = System.currentTimeMillis();
            Vec3d start = new Vec3d(payload.ox(), payload.oy(), payload.oz());
            Vec3d end = new Vec3d(payload.ex(), payload.ey(), payload.ez());

            if (payload.plateBreak()) {
                PLATE_BREAKS.add(new PlateBreakFx(start, now, now + 380L));
                ctx.client().execute(() -> {
                    if (ctx.client().world == null) return;
                    for (int i = 0; i < 8; i++) {
                        double a = (Math.PI * 2.0 * i) / 8.0;
                        ctx.client().world.addParticle(ParticleTypes.ELECTRIC_SPARK,
                                start.x, start.y, start.z, Math.cos(a) * 0.25, 0.08, Math.sin(a) * 0.25);
                    }
                });
                return;
            }

            if (LAST_SHOT_MS.size() > 128) {
                LAST_SHOT_MS.entrySet().removeIf(e -> now - e.getValue() > 500L);
            }
            LAST_SHOT_MS.put(payload.shooterId(), now);

            ctx.client().execute(() -> {
                if (ctx.client().world == null) return;
                int tier = 1;
                boolean friendly = false;
                Entity shooter = ctx.client().world.getEntityById(payload.shooterId());
                if (shooter instanceof OperatorEntity op) {
                    tier = op.getTier();
                    friendly = op.isFriendly();
                }
                TRACERS.add(new GlowTracer(start, end, now, now + 220L, payload.hitEntity(), tier, friendly));

                ctx.client().world.addParticle(ParticleTypes.FLAME, start.x, start.y, start.z, 0, 0, 0);
                ctx.client().world.addParticle(ParticleTypes.SMOKE, start.x, start.y, start.z, 0, 0.02, 0);
                if (!payload.hitEntity()) {
                    ctx.client().world.addParticle(ParticleTypes.CRIT, end.x, end.y, end.z, 0, 0.05, 0);
                    ctx.client().world.addParticle(ParticleTypes.SMOKE, end.x, end.y, end.z, 0, 0.03, 0);
                } else {
                    ctx.client().world.addParticle(ParticleTypes.CRIT, end.x, end.y, end.z, 0, 0.02, 0);
                }
            });
        });

        WorldRenderEvents.LAST.register(context -> {
            long now = System.currentTimeMillis();
            TRACERS.removeIf(t -> now >= t.expireMs);
            PLATE_BREAKS.removeIf(p -> now >= p.expireMs);

            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world == null) return;

            MatrixStack matrices = context.matrixStack();
            if (matrices == null) return;

            Vec3d cam = context.camera().getPos();
            matrices.push();
            matrices.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f mat = matrices.peek().getPositionMatrix();

            // --- Additive Pass: Tracers, Muzzle Flashes, Plate Break Rings & Tactical Lasers ---
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);

            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            boolean drewAdditive = false;

            // 1. Tracers & impacts
            for (GlowTracer t : TRACERS) {
                drewAdditive = true;
                long elapsed = Math.max(0L, now - t.startMs);
                float totalDur = Math.max(1.0F, (float) (t.expireMs - t.startMs));
                float fade = Math.max(0.0F, 1.0F - elapsed / totalDur);

                float r1 = 1.0F, g1 = 0.56F, b1 = 0.12F;
                float r2 = 1.0F, g2 = 0.30F, b2 = 0.04F;
                if (t.friendly) {
                    r1 = 0.18F; g1 = 1.0F; b1 = 0.52F;
                    r2 = 0.06F; g2 = 0.72F; b2 = 0.28F;
                } else if (t.tier == 3) {
                    r1 = 1.0F; g1 = 0.22F; b1 = 0.08F;
                    r2 = 0.85F; g2 = 0.05F; b2 = 0.02F;
                } else if (t.tier == 2) {
                    r1 = 1.0F; g1 = 0.42F; b1 = 0.08F;
                    r2 = 1.0F; g2 = 0.20F; b2 = 0.02F;
                }

                emitTracerRibbon(buf, mat, cam, t.start, t.end, 0.062, r1, g1, b1, fade * 0.55F, r2, g2, b2, fade * 0.25F);
                emitTracerRibbon(buf, mat, cam, t.start, t.end, 0.020, 1.0F, 0.98F, 0.88F, fade * 0.95F, r1, g1, b1, fade * 0.80F);

                if (elapsed < 90L) {
                    float prog = elapsed / 90.0F;
                    Vec3d fullVec = t.end.subtract(t.start);
                    double len = fullVec.length();
                    if (len > 0.2) {
                        double slugLen = Math.min(len, 5.0);
                        double headDist = Math.min(len, prog * (len + slugLen));
                        double tailDist = Math.max(0.0, headDist - slugLen);
                        Vec3d unit = fullVec.multiply(1.0 / len);
                        emitTracerRibbon(buf, mat, cam,
                                t.start.add(unit.multiply(tailDist)),
                                t.start.add(unit.multiply(headDist)),
                                0.036, r1, g1, b1, 0.55F, 1.0F, 1.0F, 0.95F, 1.0F);
                    }
                }

                if (elapsed < 65L) {
                    float mFade = 1.0F - (elapsed / 65.0F);
                    emitBillboardQuad(buf, mat, cam, t.start, 0.24 * (0.65 + 0.35 * mFade),
                            1.0F, 0.92F, 0.55F, mFade * 0.90F);
                }

                if (elapsed < 85L) {
                    float iFade = 1.0F - (elapsed / 85.0F);
                    if (t.hitEntity) {
                        emitBillboardQuad(buf, mat, cam, t.end, 0.18 * iFade,
                                1.0F, 0.35F, 0.15F, iFade * 0.75F);
                    } else {
                        emitBillboardQuad(buf, mat, cam, t.end, 0.16 * iFade,
                                1.0F, 0.88F, 0.45F, iFade * 0.85F);
                    }
                }
            }

            // 2. Plate-break electric cyan shockwave rings
            for (PlateBreakFx p : PLATE_BREAKS) {
                drewAdditive = true;
                float prog = Math.min(1.0F, (now - p.startMs) / Math.max(1.0F, (float) (p.expireMs - p.startMs)));
                float alpha = (1.0F - prog) * 0.90F;
                double radius = 0.25 + prog * 1.15;
                int segs = 12;
                for (int i = 0; i < segs; i++) {
                    double a0 = (Math.PI * 2.0 * i) / segs;
                    double a1 = (Math.PI * 2.0 * (i + 1)) / segs;
                    Vec3d p0 = p.center.add(Math.cos(a0) * radius, 0.0, Math.sin(a0) * radius);
                    Vec3d p1 = p.center.add(Math.cos(a1) * radius, 0.0, Math.sin(a1) * radius);
                    emitTracerRibbon(buf, mat, cam, p0, p1, 0.045 * (1.0 - prog * 0.5),
                            0.18F, 0.88F, 1.0F, alpha, 0.45F, 0.96F, 1.0F, alpha);
                }
                if (prog < 0.35F) {
                    emitBillboardQuad(buf, mat, cam, p.center, 0.45 * (1.0F - prog),
                            0.28F, 0.92F, 1.0F, (0.35F - prog) * 2.2F);
                }
            }

            // 3. Wall-clipped tactical laser sights
            for (Entity entity : mc.world.getEntities()) {
                if (!(entity instanceof OperatorEntity op) || !op.isAlive() || !op.isLaserEnabled()) continue;
                OperatorEntity.PoseState pose = op.getPoseState();
                if (pose != OperatorEntity.PoseState.AIMING && pose != OperatorEntity.PoseState.FLANKING) continue;
                if (op.squaredDistanceTo(cam) > 48.0 * 48.0) continue;

                Vec3d eye = op.getEyePos();
                Vec3d look = op.getRotationVec(1.0F).normalize();
                Vec3d right = look.crossProduct(new Vec3d(0, 1, 0));
                if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
                right = right.normalize();

                Vec3d origin = eye.add(0.0, -0.20, 0.0).add(right.multiply(0.28)).add(look.multiply(0.75));
                Vec3d maxEnd = origin.add(look.multiply(22.0));
                BlockHitResult hit = mc.world.raycast(new RaycastContext(
                        origin, maxEnd, RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, op
                ));
                Vec3d end = hit.getType() != HitResult.Type.MISS ? hit.getPos() : maxEnd;

                float lr = op.isFriendly() ? 0.14F : 1.0F;
                float lg = op.isFriendly() ? 1.0F : 0.14F;
                float lb = op.isFriendly() ? 0.42F : 0.10F;
                emitTracerRibbon(buf, mat, cam, origin, end, 0.012, lr, lg, lb, 0.34F, lr, lg, lb, 0.08F);
                if (hit.getType() != HitResult.Type.MISS) {
                    emitBillboardQuad(buf, mat, cam, end, 0.055, lr, lg, lb, 0.72F);
                }
                drewAdditive = true;
            }

            if (drewAdditive) {
                BuiltBuffer built = buf.endNullable();
                if (built != null) BufferRenderer.drawWithGlobalProgram(built);
            } else {
                BuiltBuffer built = buf.endNullable();
                if (built != null) built.close();
            }

            // --- Normal Alpha Pass: Diegetic Overhead Health + Armor Plate Pip Bars ---
            RenderSystem.defaultBlendFunc();
            BufferBuilder hudBuf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            boolean drewHud = false;

            for (Entity entity : mc.world.getEntities()) {
                if (!(entity instanceof OperatorEntity op) || !op.isAlive()) continue;
                double distSq = op.squaredDistanceTo(cam);
                if (distSq > 28.0 * 28.0) continue;

                Vec3d base = new Vec3d(op.getX(), op.getY() + op.getHeight() + 0.42, op.getZ());
                Vec3d toCam = cam.subtract(base).normalize();
                Vec3d right = toCam.crossProduct(new Vec3d(0, 1, 0));
                if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
                right = right.normalize();
                Vec3d up = right.crossProduct(toCam).normalize();

                double barW = 0.72;
                double barH = 0.068;

                // Dark backing panel
                emitOrientedRect(hudBuf, mat, base, right, up, -barW * 0.5 - 0.025, barW * 0.5 + 0.025, -barH * 0.5 - 0.025, barH * 0.5 + 0.095,
                        0.04F, 0.05F, 0.07F, 0.65F);

                // Health bar fill
                float hpPct = Math.max(0.0F, Math.min(1.0F, op.getHealth() / Math.max(1.0F, op.getMaxHealth())));
                float hr = op.isFriendly() ? 0.16F : (hpPct < 0.4F ? 1.0F : 0.94F);
                float hg = op.isFriendly() ? 0.92F : (hpPct < 0.4F ? 0.62F : 0.24F);
                float hb = op.isFriendly() ? 0.46F : 0.18F;
                emitOrientedRect(hudBuf, mat, base, right, up, -barW * 0.5, -barW * 0.5 + barW * hpPct, -barH * 0.5, barH * 0.5,
                        hr, hg, hb, 0.95F);

                // Segmented cyan armor plate pips above health bar
                int maxPlates = Math.max(1, OperatorEntity.getBasePlateCountForTier(op.getTier()));
                float platesHp = op.getArmorPlates();
                double gap = 0.028;
                double segW = (barW - gap * (maxPlates - 1)) / maxPlates;
                double pipBottom = barH * 0.5 + 0.024;
                double pipTop = pipBottom + 0.046;

                for (int i = 0; i < maxPlates; i++) {
                    double x0 = -barW * 0.5 + i * (segW + gap);
                    double x1 = x0 + segW;
                    float segFill = Math.max(0.0F, Math.min(1.0F, (platesHp - i * OperatorEntity.PLATE_HP) / OperatorEntity.PLATE_HP));
                    emitOrientedRect(hudBuf, mat, base, right, up, x0, x1, pipBottom, pipTop, 0.12F, 0.16F, 0.20F, 0.72F);
                    if (segFill > 0.01F) {
                        emitOrientedRect(hudBuf, mat, base, right, up, x0, x0 + segW * segFill, pipBottom, pipTop, 0.18F, 0.85F, 1.0F, 0.95F);
                    }
                }
                drewHud = true;
            }

            if (drewHud) {
                BuiltBuffer builtHud = hudBuf.endNullable();
                if (builtHud != null) BufferRenderer.drawWithGlobalProgram(builtHud);
            } else {
                BuiltBuffer builtHud = hudBuf.endNullable();
                if (builtHud != null) builtHud.close();
            }

            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            matrices.pop();
        });
    }

    private static void emitOrientedRect(BufferBuilder buf, Matrix4f mat, Vec3d center, Vec3d right, Vec3d up,
                                         double x0, double x1, double y0, double y1,
                                         float r, float g, float b, float a) {
        Vec3d c1 = center.add(right.multiply(x0)).add(up.multiply(y0));
        Vec3d c2 = center.add(right.multiply(x1)).add(up.multiply(y0));
        Vec3d c3 = center.add(right.multiply(x1)).add(up.multiply(y1));
        Vec3d c4 = center.add(right.multiply(x0)).add(up.multiply(y1));
        buf.vertex(mat, (float) c1.x, (float) c1.y, (float) c1.z).color(r, g, b, a);
        buf.vertex(mat, (float) c2.x, (float) c2.y, (float) c2.z).color(r, g, b, a);
        buf.vertex(mat, (float) c3.x, (float) c3.y, (float) c3.z).color(r, g, b, a);
        buf.vertex(mat, (float) c4.x, (float) c4.y, (float) c4.z).color(r, g, b, a);
    }

    private static void emitTracerRibbon(BufferBuilder buf, Matrix4f mat, Vec3d cam,
                                         Vec3d start, Vec3d end, double halfWidth,
                                         float r1, float g1, float b1, float a1,
                                         float r2, float g2, float b2, float a2) {
        Vec3d dir = end.subtract(start);
        if (dir.lengthSquared() < 1e-4) return;
        Vec3d mid = start.add(end).multiply(0.5);
        Vec3d toCam = cam.subtract(mid);
        Vec3d side = dir.crossProduct(toCam);
        if (side.lengthSquared() < 1e-6) {
            side = dir.crossProduct(new Vec3d(0, 1, 0));
            if (side.lengthSquared() < 1e-6) side = dir.crossProduct(new Vec3d(1, 0, 0));
        }
        side = side.normalize().multiply(halfWidth);

        Vec3d p1 = start.subtract(side);
        Vec3d p2 = start.add(side);
        Vec3d p3 = end.add(side);
        Vec3d p4 = end.subtract(side);

        buf.vertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).color(r1, g1, b1, a1);
        buf.vertex(mat, (float) p2.x, (float) p2.y, (float) p2.z).color(r1, g1, b1, a1);
        buf.vertex(mat, (float) p3.x, (float) p3.y, (float) p3.z).color(r2, g2, b2, a2);
        buf.vertex(mat, (float) p4.x, (float) p4.y, (float) p4.z).color(r2, g2, b2, a2);
    }

    private static void emitBillboardQuad(BufferBuilder buf, Matrix4f mat, Vec3d cam,
                                          Vec3d center, double halfSize,
                                          float r, float g, float b, float a) {
        Vec3d toCam = cam.subtract(center);
        if (toCam.lengthSquared() < 1e-6) toCam = new Vec3d(0, 0, 1);
        toCam = toCam.normalize();
        Vec3d upRef = Math.abs(toCam.y) > 0.9 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d right = toCam.crossProduct(upRef).normalize().multiply(halfSize);
        Vec3d up = right.crossProduct(toCam).normalize().multiply(halfSize);

        Vec3d c1 = center.subtract(right).subtract(up);
        Vec3d c2 = center.add(right).subtract(up);
        Vec3d c3 = center.add(right).add(up);
        Vec3d c4 = center.subtract(right).add(up);

        buf.vertex(mat, (float) c1.x, (float) c1.y, (float) c1.z).color(r, g, b, a);
        buf.vertex(mat, (float) c2.x, (float) c2.y, (float) c2.z).color(r, g, b, a);
        buf.vertex(mat, (float) c3.x, (float) c3.y, (float) c3.z).color(r, g, b, a);
        buf.vertex(mat, (float) c4.x, (float) c4.y, (float) c4.z).color(r, g, b, a);
    }
}
