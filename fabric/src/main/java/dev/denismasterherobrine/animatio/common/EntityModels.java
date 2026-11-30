package dev.denismasterherobrine.animatio.common;

import dev.denismasterherobrine.animatio.net.AnimatioNetwork;
import dev.denismasterherobrine.animatio.net.EntityModelPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Per-entity model replacement at runtime, for any entity including players. The choice is an entity attachment:
 * saved with the entity, kept by players through death, and synced to every client that tracks the entity.
 */
public final class EntityModels {
    private EntityModels() {
    }

    /** The entity's runtime model, or {@code null}. Either side; never creates the attachment. */
    public static @Nullable Identifier get(Entity entity) {
        String id = entity.getAttached(AnimatioAttachments.ENTITY_MODEL);
        return id == null || id.isEmpty() ? null : Identifier.tryParse(id);
    }

    /**
     * Set or clear ({@code null}) the entity's model. On the server the change is saved and sent to every tracking
     * client; on a client it only changes that client's view until the server says otherwise.
     */
    public static void set(Entity entity, @Nullable Identifier model) {
        String id = model == null ? "" : model.toString();
        if (id.isEmpty() && !entity.hasAttached(AnimatioAttachments.ENTITY_MODEL)) return;
        entity.setAttached(AnimatioAttachments.ENTITY_MODEL, id);
        if (!entity.level().isClientSide()) {
            AnimatioNetwork.sendToTrackingAndSelf(entity, new EntityModelPayload(entity.getId(), id));
        }
    }

    /** Tell {@code receiver} about {@code entity}'s runtime model, if it has one (start of tracking, login, respawn). */
    public static void sendTo(ServerPlayer receiver, Entity entity) {
        Identifier model = get(entity);
        if (model != null) ServerPlayNetworking.send(receiver, new EntityModelPayload(entity.getId(), model.toString()));
    }

    /** Client: apply a received change. */
    public static void applyRemote(Entity entity, String model) {
        entity.setAttached(AnimatioAttachments.ENTITY_MODEL, model);
    }
}
