package dev.denismasterherobrine.animatio.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.gl.FeedbackSkinner;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Routes model submission to the active rendering path:
 * <ol>
 *     <li>when on OpenGL with an Iris shader pack (or forced), GPU transform feedback via {@link FeedbackSkinner}
 *     (translucent &amp; emissive overlay layers stay on CPU);</li>
 *     <li>otherwise {@link CpuSkinner} into {@link SubmitNodeCollector} (works across OpenGL, Vulkan, and Iris).</li>
 * </ol>
 */
public final class ModelRenderer {
    /** Where the draw happens. */
    public enum Context { ENTITY, BLOCK_ENTITY, OTHER }

    private ModelRenderer() {
    }

    public static void submit(GltfModel model, AnimatedInstance instance, PoseStack poseStack, SubmitNodeCollector collector,
                              int light, int overlay, int tint, Context context) {
        if (FeedbackSkinner.trySubmit(model, instance, poseStack, collector, light, overlay, tint, context)) {
            CpuSkinner.submit(model, instance, poseStack, collector, light, overlay, tint, FeedbackSkinner::drawsBase);
            return;
        }
        CpuSkinner.submit(model, instance, poseStack, collector, light, overlay, tint, null);
    }
}
