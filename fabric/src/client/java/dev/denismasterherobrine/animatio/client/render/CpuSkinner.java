package dev.denismasterherobrine.animatio.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.denismasterherobrine.animatio.api.material.MaterialOverride;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.gltf.MeshData;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.LightCoordsUtil;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * CPU skinning into Minecraft 26.3's {@link SubmitNodeCollector} / {@link net.minecraft.client.renderer.feature.CustomFeatureRenderer}.
 * <p>
 * Render thread only (uses static scratch buffers for skinning inside {@code submitCustomGeometry}).
 */
public final class CpuSkinner {
    private static final Scratch SCRATCH = new Scratch();
    private static final float[] IDENTITY = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
    };

    private CpuSkinner() {
    }

    /** Decides which parts' base layer another path (e.g. OpenGL transform feedback) already draws. */
    @FunctionalInterface
    public interface DrawnElsewhere {
        boolean test(GltfModel.Part part, int color);
    }

    /** Per-thread working memory of the skinning kernels. */
    public static final class Scratch {
        public float[] finals = new float[16 * 64];
        public float[] normalScales = new float[64];
        public float[] positions = new float[0];
        public float[] normals = new float[0];
        public float[] morphP = new float[0];
        public float[] morphN = new float[0];

        public void ensure(int entries, int vertices) {
            if (finals.length < entries * 16) {
                finals = new float[entries * 16];
                normalScales = new float[entries];
            }
            if (positions.length < vertices * 3) {
                positions = new float[vertices * 3];
                normals = new float[vertices * 3];
            }
        }

        /** Skin one mesh (applying morph targets first) into {@link #positions} / {@link #normals}. */
        public void skin(MeshData mesh, @Nullable float[] morphWeights) {
            if (mesh.hasMorphs()) {
                int n = mesh.vertexCount() * 3;
                if (morphP.length < n) {
                    morphP = new float[n];
                    morphN = new float[n];
                }
                if (SkinKernel.morph(mesh, morphWeights, morphP, morphN)) {
                    SkinKernel.skin(mesh, morphP, morphN, true, finals, normalScales, positions, normals, 0);
                    return;
                }
            }
            SkinKernel.skin(mesh, finals, normalScales, positions, normals, 0);
        }
    }

    public static void submit(GltfModel model, AnimatedInstance instance, PoseStack poseStack, SubmitNodeCollector collector,
                              int light, int overlay, int tint) {
        submit(model, instance, poseStack, collector, light, overlay, tint, null);
    }

    /**
     * Submits all parts of {@code model} to {@code collector} using vanilla entity {@link RenderType}s,
     * which {@code CustomFeatureRenderer} batches by render type and works across OpenGL, Vulkan, and Iris.
     */
    public static void submit(GltfModel model, AnimatedInstance instance, PoseStack poseStack, SubmitNodeCollector collector,
                              int light, int overlay, int tint, @Nullable DrawnElsewhere drawnElsewhere) {
        long t0 = RenderStats.ENABLED ? System.nanoTime() : 0L;
        float[] palette = instance.palette();
        int entries = model.paletteSize();
        if (palette.length < entries * 16) return;
        float[] morphWeights = instance.morphWeights();

        // Palette copy is shared by the submitted callbacks if multiple parts submit cleanly in order;
        // copying keeps submissions safe across deferred feature execution if palette updates on the next entity.
        float[] paletteCopy = palette.clone();
        float[] morphCopy = morphWeights.length > 0 ? morphWeights.clone() : morphWeights;
        int maxVertices = model.maxVertices();

        List<GltfModel.Part> parts = model.parts();
        for (int i = 0, size = parts.size(); i < size; i++) {
            GltfModel.Part part = parts.get(i);
            MaterialOverride override = instance.override(part.materialName());
            int color = MaterialResolver.color(part, override, tint);
            RenderType type = MaterialResolver.renderType(part, override, color, instance.skinTexture());
            if (type == null) continue;
            boolean base = drawnElsewhere == null || !drawnElsewhere.test(part, color);
            if (!base && part.emissiveTexture() == null) continue;

            MeshData mesh = part.mesh();
            int partLight = MaterialResolver.light(part, override, light);
            if (base) {
                collector.submitCustomGeometry(poseStack, type, (pose, consumer) -> {
                    Scratch s = SCRATCH;
                    s.ensure(entries, maxVertices);
                    float[] poseMat = new float[16];
                    pose.pose().get(poseMat);
                    SkinKernel.finals(poseMat, 0, paletteCopy, entries, s.finals, s.normalScales);
                    s.skin(mesh, morphCopy);
                    SkinKernel.emitQuads(part.quads(), mesh, s.positions, s.normals, 0, consumer, color, overlay, partLight);
                });
            }
            if (part.emissiveTexture() != null) {
                collector.submitCustomGeometry(poseStack, RenderTypes.eyes(part.emissiveTexture()), (pose, consumer) -> {
                    Scratch s = SCRATCH;
                    s.ensure(entries, maxVertices);
                    float[] poseMat = new float[16];
                    pose.pose().get(poseMat);
                    SkinKernel.finals(poseMat, 0, paletteCopy, entries, s.finals, s.normalScales);
                    s.skin(mesh, morphCopy);
                    SkinKernel.emitQuads(part.quads(), mesh, s.positions, s.normals, 0, consumer, 0xFFFFFFFF, overlay, LightCoordsUtil.FULL_BRIGHT);
                });
            }
        }
        if (RenderStats.ENABLED) {
            RenderStats.cpuInstances++;
            RenderStats.cpuEmitNanos += System.nanoTime() - t0;
        }
    }

    /** Unused helper retained for callers with identity matrix arrays. */
    static float[] identityMatrix() {
        return IDENTITY;
    }
}
