package dev.denismasterherobrine.animatio.client.attach;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.jetbrains.annotations.Nullable;

/**
 * Something rendered at a bone or socket of an animated model: a held item, an armour piece, a cape, anything.
 * When submitted, the pose stack is positioned at the bone (model space × bone transform × socket offset).
 *
 * @param <T> the animated object type (entity, block entity, ...)
 */
public interface BoneAttachment<T> {
    /**
     * Captures any state needed to submit this attachment for the current frame.
     * Returning {@code null} skips submission.
     */
    @Nullable Object extract(T owner, float partialTick);

    /**
     * Submits the previously extracted attachment geometry.
     */
    void submit(Object state, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay);

    /**
     * Convenience wrapper for custom attachments that submit inline from an extracted owner snapshot.
     */
    static <T> BoneAttachment<T> of(Immediate<T> immediate) {
        return new BoneAttachment<>() {
            private record Snapshot<T>(T owner, float partialTick) {
            }

            @Override
            public Object extract(T owner, float partialTick) {
                return new Snapshot<>(owner, partialTick);
            }

            @Override
            @SuppressWarnings("unchecked")
            public void submit(Object state, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay) {
                Snapshot<T> s = (Snapshot<T>) state;
                immediate.render(s.owner(), poseStack, collector, light, overlay, s.partialTick());
            }
        };
    }

    @FunctionalInterface
    interface Immediate<T> {
        void render(T owner, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay, float partialTick);
    }
}
