package dev.denismasterherobrine.animatio.common;

import com.mojang.serialization.Codec;
import dev.denismasterherobrine.animatio.Animatio;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

public final class AnimatioAttachments {
    /** Transient (not saved): animation state is rebuilt by game logic after loading. */
    public static final AttachmentType<ControllerHolder> CONTROLLER = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(Animatio.MODID, "controller"));

    /**
     * Model chosen at runtime for one entity (see {@code AnimatioApi.setModel}), as an identifier string;
     * empty when none. Saved with the entity and kept by players across death.
     */
    public static final AttachmentType<String> ENTITY_MODEL = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(Animatio.MODID, "entity_model"),
            builder -> builder.persistent(Codec.STRING).copyOnDeath());

    private AnimatioAttachments() {
    }

    public static ControllerHolder controller(AttachmentTarget owner) {
        return owner.getAttachedOrCreate(CONTROLLER, () -> ControllerHolder.create(owner));
    }

    public static @Nullable ControllerHolder getControllerIfPresent(AttachmentTarget owner) {
        return owner.getAttached(CONTROLLER);
    }

    public static void register() {
        // Class initialization registers attachment types.
    }
}
