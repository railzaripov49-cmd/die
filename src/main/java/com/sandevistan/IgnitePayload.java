package com.sandevistan;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Клиент -> сервер: скрипт «Поджог» по цели (id существа). */
public record IgnitePayload(int entityId) implements CustomPayload {
    public static final CustomPayload.Id<IgnitePayload> ID =
            new CustomPayload.Id<>(Identifier.of("sandevistan", "script_ignite"));

    public static final PacketCodec<RegistryByteBuf, IgnitePayload> CODEC =
            PacketCodec.of(IgnitePayload::write, IgnitePayload::read);

    private void write(RegistryByteBuf buf) {
        buf.writeVarInt(entityId);
    }

    private static IgnitePayload read(RegistryByteBuf buf) {
        return new IgnitePayload(buf.readVarInt());
    }

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
