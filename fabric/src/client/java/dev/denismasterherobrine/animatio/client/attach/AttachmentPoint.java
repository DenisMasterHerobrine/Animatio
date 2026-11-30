package dev.denismasterherobrine.animatio.client.attach;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerImpl;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.List;

/**
 * An attachment bound to a bone or socket, with an extra local offset.
 */
public record AttachmentPoint<T>(String boneOrSocket, Matrix4fc offset, BoneAttachment<? super T> attachment) {
    private static final Matrix4f BONE = new Matrix4f();
    private static final Matrix4f OFFSET = new Matrix4f();

    /** Frame snapshot of an attachment that returned non-null from {@link BoneAttachment#extract}. */
    public record Extracted(String boneOrSocket, Matrix4fc offset, BoneAttachment<?> attachment, Object state) {
    }

    /** Extracts all attachments for {@code owner} into {@code out}. Render thread only. */
    public static <T> void extractAll(List<AttachmentPoint<T>> points, T owner, float partialTick, List<Extracted> out) {
        out.clear();
        for (AttachmentPoint<T> point : points) {
            Object state = point.attachment().extract(owner, partialTick);
            if (state != null) {
                out.add(new Extracted(point.boneOrSocket(), point.offset(), point.attachment(), state));
            }
        }
    }

    /** Submits every extracted attachment whose bone exists in the controller's evaluated pose. Render thread only. */
    public static void submitAll(List<Extracted> extracted, ControllerImpl controller, PoseStack poseStack,
                                 SubmitNodeCollector collector, int light, int overlay) {
        if (extracted.isEmpty()) return;
        for (Extracted item : extracted) {
            if (!controller.boneTransform(item.boneOrSocket(), BONE)) continue;
            poseStack.pushPose();
            poseStack.mulPose(BONE);
            poseStack.mulPose(OFFSET.set(item.offset()));
            item.attachment().submit(item.state(), poseStack, collector, light, overlay);
            poseStack.popPose();
        }
    }

    public static <T> List<Extracted> newExtractedList() {
        return new ArrayList<>();
    }
}
