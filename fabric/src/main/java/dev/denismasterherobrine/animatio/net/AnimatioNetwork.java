package dev.denismasterherobrine.animatio.net;

import dev.denismasterherobrine.animatio.anim.runtime.ControllerCommand;
import dev.denismasterherobrine.animatio.common.AnimatioAttachments;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.Collection;

public final class AnimatioNetwork {
    /** Seconds of catch-up applied at most when a packet arrives late. */
    private static final float MAX_LAG = 5f;

    private AnimatioNetwork() {
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(ControllerSyncPayload.TYPE, ControllerSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(EntityModelPayload.TYPE, EntityModelPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CameraViewPayload.TYPE, CameraViewPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ItemAnimationPayload.TYPE, ItemAnimationPayload.STREAM_CODEC);
    }

    public static void sendToTracking(Entity entity, CustomPacketPayload payload) {
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    public static void sendToTrackingAndSelf(Entity entity, CustomPacketPayload payload) {
        Collection<ServerPlayer> trackers = PlayerLookup.tracking(entity);
        for (ServerPlayer player : trackers) {
            ServerPlayNetworking.send(player, payload);
        }
        if (entity instanceof ServerPlayer self && !trackers.contains(self)) {
            ServerPlayNetworking.send(self, payload);
        }
    }

    public static void sendToTrackingChunk(ServerLevel level, BlockPos pos, CustomPacketPayload payload) {
        for (ServerPlayer player : PlayerLookup.tracking(level, pos)) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    public static void applyEntityModel(Level level, EntityModelPayload payload) {
        Entity entity = level.getEntity(payload.entityId());
        if (entity != null) dev.denismasterherobrine.animatio.common.EntityModels.applyRemote(entity, payload.model());
    }

    public static void applyControllerSync(Level level, ControllerSyncPayload payload) {
        AttachmentTarget owner = payload.entity() ? level.getEntity(payload.entityId()) : level.getBlockEntity(payload.pos());
        if (owner == null) return;
        ControllerHolder holder = AnimatioAttachments.controller(owner);
        holder.refreshBinding();
        double now = holder.now();
        holder.controller().update(now);
        float lag = (float) Math.min(MAX_LAG, Math.max(0.0, now - payload.time()));
        for (ControllerCommand command : payload.commands()) holder.controller().applyRemote(command, lag);
    }
}
