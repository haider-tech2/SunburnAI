package com.sunburn.ai.net;

import com.sunburn.ai.SunburnAIMod;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ShotFxPayload(
        int shooterId,
        double ox, double oy, double oz,
        double ex, double ey, double ez,
        boolean hitEntity,
        boolean plateBreak
) implements CustomPayload {
    public static final Id<ShotFxPayload> ID = new Id<>(Identifier.of(SunburnAIMod.MOD_ID, "shot_fx"));

    public static final PacketCodec<RegistryByteBuf, ShotFxPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeInt(value.shooterId);
                buf.writeDouble(value.ox);
                buf.writeDouble(value.oy);
                buf.writeDouble(value.oz);
                buf.writeDouble(value.ex);
                buf.writeDouble(value.ey);
                buf.writeDouble(value.ez);
                buf.writeBoolean(value.hitEntity);
                buf.writeBoolean(value.plateBreak);
            },
            buf -> new ShotFxPayload(
                    buf.readInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readBoolean(),
                    buf.readBoolean()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
