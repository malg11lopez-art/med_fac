package com.medievalfactions.network;

import com.medievalfactions.MedievalFactions;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import io.netty.buffer.ByteBuf;

/** Client request for one bounded, server-authoritative management dashboard page. */
public record MFManagementRequestPayload(int page, int requestId) implements CustomPacketPayload {
    public static final int PAGE_COUNT = 8;
    public static final Type<MFManagementRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MedievalFactions.MOD_ID, "management_request"));
    public static final StreamCodec<ByteBuf, MFManagementRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, MFManagementRequestPayload::page,
            ByteBufCodecs.VAR_INT, MFManagementRequestPayload::requestId,
            MFManagementRequestPayload::new);

    public MFManagementRequestPayload {
        if (page < 0 || page >= PAGE_COUNT) throw new IllegalArgumentException("Invalid management page");
        if (requestId <= 0) throw new IllegalArgumentException("Invalid management request id");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
