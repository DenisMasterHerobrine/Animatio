package dev.denismasterherobrine.animatio.client.render.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import dev.denismasterherobrine.animatio.api.material.MaterialOverride;
import dev.denismasterherobrine.animatio.client.AnimatioClientConfig;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.client.render.MaterialResolver;
import dev.denismasterherobrine.animatio.client.render.ModelRenderer;
import dev.denismasterherobrine.animatio.client.render.RenderStats;
import dev.denismasterherobrine.animatio.client.render.gpu.GpuModelData;
import dev.denismasterherobrine.animatio.client.render.gpu.GpuShaders;
import dev.denismasterherobrine.animatio.data.ModelDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.FabricOrderedSubmitNodeCollector;
import net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhases;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * OpenGL-only GPU transform-feedback skinning for Iris shader packs (Minecraft 26.3).
 * <p>
 * Skins static glTF vertices from {@link GpuModelData#vertexBuffer()} into a scratch {@link GpuBuffer}
 * formatted for the active {@link RenderPipeline}'s entity vertex layout (vanilla {@link DefaultVertexFormat#ENTITY}
 * or Iris's extended 56-byte format with {@code iris_Entity}, {@code mc_midTexCoord}, {@code at_tangent}),
 * then draws through {@link RenderPass} with {@link RenderPipelines#ENTITY_CUTOUT} / {@code ENTITY_SOLID} /
 * {@code ENTITY_CUTOUT_CULL} so Iris's shadow and G-buffer programs run normally.
 * <p>
 * Translucent parts and emissive overlay layers are left to {@link dev.denismasterherobrine.animatio.client.render.CpuSkinner}.
 * Only active when {@link IrisCompat#isOpenGlBackend()} is true and a shader pack is active (or TF is forced).
 */
public final class FeedbackSkinner {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    public static final FeatureRendererType<Submit> FEATURE_TYPE = FeatureRendererType.create("animatio_iris_tf");
    private static final int BONES_UNIT = 10, MORPH_WEIGHTS_UNIT = 12, MORPHS_UNIT = 13, FRAMES_UNIT = 14;
    private static final int SOURCE_STRIDE = GpuShaders.FORMAT.getVertexSize();

    public record Submit(
            GltfModel model,
            GpuModelData gpu,
            int partIndex,
            RenderPipeline pipeline,
            Identifier texture,
            Matrix4f pose,
            float[] palette,
            int entries,
            float[] morphWeights,
            int color,
            int overlay,
            int light,
            int id0, int id1, int id2
    ) implements SubmitNode {
        @Override
        public FeatureRendererType<? extends SubmitNode> featureType() {
            return FEATURE_TYPE;
        }
    }

    private FeedbackSkinner() {
    }

    /** True when OpenGL + TF can be used right now (world rendering, GPU skinning enabled, pack in use or forced). */
    public static boolean isActive() {
        return AnimatioClientConfig.gpuSkinning()
                && IrisCompat.isOpenGlBackend()
                && (AnimatioClientConfig.forceFeedbackSkinning() || IrisCompat.isShaderPackInUse());
    }

    /** Whether TF draws a part's base layer (translucent materials stay on CPU for vanilla quad sorting). */
    public static boolean drawsBase(GltfModel.Part part, int color) {
        ModelDefinition.RenderTypeKind kind = part.kind();
        if (kind == ModelDefinition.RenderTypeKind.TRANSLUCENT) return false;
        return kind == ModelDefinition.RenderTypeKind.EMISSIVE || (color >>> 24) == 255;
    }

    /**
     * Enqueues all eligible opaque/cutout parts of {@code model} for TF skinning on OpenGL.
     *
     * @return {@code true} if at least one part was handled by TF (emissive overlays &amp; translucent parts stay on CPU)
     */
    public static boolean trySubmit(GltfModel model, AnimatedInstance instance, PoseStack poseStack,
                                    SubmitNodeCollector collector, int light, int overlay, int tint,
                                    ModelRenderer.Context context) {
        if (context == ModelRenderer.Context.OTHER || !isActive()) return false;
        if (!(collector instanceof FabricOrderedSubmitNodeCollector ordered)) return false;
        GpuModelData gpu = GpuModelData.get(model);
        if (gpu == null) return false;

        float[] palette = instance.palette();
        int entries = model.paletteSize();
        if (palette.length < entries * 16) return false;

        float[] paletteCopy = palette.clone();
        float[] morphs = instance.morphWeights();
        float[] morphsCopy = morphs.length > 0 ? morphs.clone() : morphs;
        Matrix4f poseMat = new Matrix4f(poseStack.last().pose());

        int[] renderIds = new int[3];
        IrisCompat.currentRenderIds(renderIds);

        boolean any = false;
        List<GltfModel.Part> parts = model.parts();
        Identifier skin = instance.skinTexture();
        for (int i = 0, n = parts.size(); i < n; i++) {
            GltfModel.Part part = parts.get(i);
            MaterialOverride override = instance.override(part.materialName());
            if (override.hidden() || part.kind() == ModelDefinition.RenderTypeKind.INVISIBLE) continue;
            int color = MaterialResolver.color(part, override, tint);
            if (!drawsBase(part, color)) continue;

            RenderPipeline pipeline = pipelineFor(part);
            Identifier tex = MaterialResolver.texture(part, override, skin);
            int partLight = MaterialResolver.light(part, override, light);
            ordered.submitCustom(SubmitRenderPhases.SOLID, new Submit(
                    model, gpu, i, pipeline, tex, poseMat, paletteCopy, entries, morphsCopy,
                    color, overlay, partLight, renderIds[0], renderIds[1], renderIds[2]));
            any = true;
        }
        return any;
    }

    private static RenderPipeline pipelineFor(GltfModel.Part part) {
        return switch (part.kind()) {
            case EMISSIVE -> RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE;
            case SOLID -> part.doubleSided() ? RenderPipelines.ENTITY_CUTOUT : RenderPipelines.ENTITY_SOLID;
            default -> part.doubleSided() ? RenderPipelines.ENTITY_CUTOUT : RenderPipelines.ENTITY_CUTOUT_CULL;
        };
    }

    // ------------------------------------------------------------------ GL state & layouts

    private static int state = -1; // -1 = uninitialized, 0 = failed/disabled, 1 = ready
    private static final Map<VertexFormat, Layout> LAYOUTS = new IdentityHashMap<>();
    private static final Map<GpuModelData, InputBinding> INPUT_VAOS = new WeakHashMap<>();
    private static int bonesTbo, bonesTex, weightsTbo, weightsTex, morphProxyTex, framesProxyTex;
    private static long bonesCapacity, weightsCapacity;
    private static FloatBuffer upload = MemoryUtil.memAllocFloat(2048);

    private record PreparedDraw(
            Submit submit,
            long outByteOffset,
            int vertices,
            GpuBufferSlice dynamicTransforms
    ) {
    }

    private record InputBinding(int vao) {
    }

    private static final class Layout {
        final int stride;
        final int program;
        final boolean frames, renderIds;
        final int locTint, locOverlay, locLight, locPalette, locMorphWeightsAt, locMorphBase, locMorphTargets,
                locMorphVertices, locMorphFirst, locMorphWeightOffset, locRenderIds;

        Layout(int stride, int program, boolean frames, boolean renderIds) {
            this.stride = stride;
            this.program = program;
            this.frames = frames;
            this.renderIds = renderIds;
            locTint = GL20.glGetUniformLocation(program, "Tint");
            locOverlay = GL20.glGetUniformLocation(program, "Overlay");
            locLight = GL20.glGetUniformLocation(program, "Light");
            locPalette = GL20.glGetUniformLocation(program, "Palette");
            locMorphWeightsAt = GL20.glGetUniformLocation(program, "MorphWeightsAt");
            locMorphBase = GL20.glGetUniformLocation(program, "MorphBase");
            locMorphTargets = GL20.glGetUniformLocation(program, "MorphTargets");
            locMorphVertices = GL20.glGetUniformLocation(program, "MorphVertices");
            locMorphFirst = GL20.glGetUniformLocation(program, "MorphFirstVertex");
            locMorphWeightOffset = GL20.glGetUniformLocation(program, "MorphWeightOffset");
            locRenderIds = GL20.glGetUniformLocation(program, "RenderIds");
        }
    }

    private static boolean ensureInit() {
        if (state >= 0) return state > 0;
        state = 0;
        try {
            bonesTbo = GL15.glGenBuffers();
            weightsTbo = GL15.glGenBuffers();
            bonesTex = GL11.glGenTextures();
            weightsTex = GL11.glGenTextures();
            morphProxyTex = GL11.glGenTextures();
            framesProxyTex = GL11.glGenTextures();
            bonesCapacity = weightsCapacity = 1 << 16;
            for (int[] pair : new int[][]{{bonesTex, bonesTbo}, {weightsTex, weightsTbo}}) {
                GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, pair[1]);
                GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, 1 << 16, GL15.GL_STREAM_DRAW);
                GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, pair[0]);
                GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, pair[1]);
                GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0);
            }
            GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0);
            state = 1;
            LOGGER.info("Animatio OpenGL transform-feedback skinner initialized");
        } catch (Throwable t) {
            LOGGER.error("Could not initialize Animatio OpenGL transform-feedback skinner", t);
            state = 0;
        }
        return state > 0;
    }

    private static @Nullable Layout layout(VertexFormat format) {
        Layout cached = LAYOUTS.get(format);
        if (cached != null || LAYOUTS.containsKey(format)) return cached;
        Layout created = compileLayout(format);
        LAYOUTS.put(format, created);
        return created;
    }

    private static @Nullable Layout compileLayout(VertexFormat format) {
        List<String> varyings = new ArrayList<>();
        boolean frames = false, renderIds = false, hasPos = false;
        for (VertexFormatElement el : format.getElements()) {
            switch (el.name()) {
                case "Position" -> {
                    varyings.add("tf_Position");
                    hasPos = true;
                }
                case "Color" -> varyings.add("tf_Color");
                case "UV0" -> varyings.add("tf_UV0");
                case "UV1" -> varyings.add("tf_Overlay");
                case "UV2" -> varyings.add("tf_Light");
                case "Normal" -> varyings.add("tf_Normal");
                case "iris_Entity" -> {
                    if (el.format() == GpuFormat.RGBA16_UINT) {
                        varyings.add("tf_Entity");
                        renderIds = true;
                    } else {
                        LOGGER.warn("Unsupported iris_Entity format {}; skipping TF", el.format());
                        return null;
                    }
                }
                case "mc_midTexCoord" -> {
                    varyings.add("tf_MidTexCoord");
                    frames = true;
                }
                case "at_tangent" -> {
                    varyings.add("tf_Tangent");
                    frames = true;
                }
                default -> {
                    LOGGER.warn("Unsupported vertex element '{}' ({}) in target format; skipping TF", el.name(), el.format());
                    return null;
                }
            }
        }
        if (!hasPos) return null;
        int prog = link(varyings.toArray(String[]::new));
        if (prog == 0) return null;
        return new Layout(format.getVertexSize(), prog, frames, renderIds);
    }

    private static int inputVao(GpuModelData gpu) {
        InputBinding existing = INPUT_VAOS.get(gpu);
        if (existing != null) return existing.vao;
        int vbo = ((GlBuffer) gpu.vertexBuffer()).handle();
        int vao = GL30.glGenVertexArrays();
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        // Matches GpuShaders.FORMAT: Position(0@0), Color(1@12), UV0(2@16), UV1(24), UV2(28), Normal(3@32), Joints(4@36), Weights(5@44)
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, SOURCE_STRIDE, 0);
        GL20.glEnableVertexAttribArray(1);
        GL20.glVertexAttribPointer(1, 4, GL11.GL_UNSIGNED_BYTE, true, SOURCE_STRIDE, 12);
        GL20.glEnableVertexAttribArray(2);
        GL20.glVertexAttribPointer(2, 2, GL11.GL_FLOAT, false, SOURCE_STRIDE, 16);
        GL20.glEnableVertexAttribArray(3);
        GL20.glVertexAttribPointer(3, 3, GL11.GL_BYTE, true, SOURCE_STRIDE, 32);
        GL20.glEnableVertexAttribArray(4);
        GL30.glVertexAttribIPointer(4, 4, GL11.GL_UNSIGNED_SHORT, SOURCE_STRIDE, 36);
        GL20.glEnableVertexAttribArray(5);
        GL20.glVertexAttribPointer(5, 4, GL11.GL_FLOAT, false, SOURCE_STRIDE, 44);
        GL30.glBindVertexArray(0);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        INPUT_VAOS.put(gpu, new InputBinding(vao));
        return vao;
    }

    public static final class Feature implements FeatureRenderer<Submit> {
        private @Nullable GpuBuffer outputGpuBuffer;
        private long outputCapacity;
        private final List<PreparedDraw> prepared = new ArrayList<>();

        @Override
        public void prepareGroup(FeatureFrameContext context, List<Submit> submits, boolean translucent) {
            prepared.clear();
            if (submits.isEmpty() || !ensureInit()) return;
            long t0 = RenderStats.ENABLED ? System.nanoTime() : 0L;
            try {
                // Determine required output bytes across the whole group first so we never reallocate mid-group.
                long totalBytes = 0;
                Layout[] layouts = new Layout[submits.size()];
                for (int i = 0; i < submits.size(); i++) {
                    Submit s = submits.get(i);
                    VertexFormat fmt = s.pipeline().getVertexFormatBinding(0);
                    Layout layout = layout(fmt);
                    layouts[i] = layout;
                    if (layout != null) {
                        int verts = s.model().parts().get(s.partIndex()).mesh().vertexCount();
                        totalBytes += (long) verts * layout.stride;
                    }
                }
                if (totalBytes <= 0) return;
                if (outputGpuBuffer == null || outputCapacity < totalBytes) {
                    if (outputGpuBuffer != null) outputGpuBuffer.close();
                    outputCapacity = Math.max(totalBytes, Math.max(outputCapacity * 2, 1L << 20));
                    outputGpuBuffer = RenderSystem.getDevice().createBuffer(
                            () -> "animatio_tf_out",
                            GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                            outputCapacity);
                }

                int outHandle = ((GlBuffer) outputGpuBuffer).handle();
                Matrix4f rsMv = RenderSystem.getModelViewMatrixCopy();
                long byteOffset = 0;
                float[] lastPalette = null;
                float[] lastMorph = null;
                long bonesTexel = 0, weightsAt = 0;

                for (int i = 0; i < submits.size(); i++) {
                    Layout layout = layouts[i];
                    if (layout == null) continue;
                    Submit s = submits.get(i);
                    int verts = s.model().parts().get(s.partIndex()).mesh().vertexCount();
                    if (verts == 0) continue;

                    if (s.palette() != lastPalette) {
                        bonesTexel = uploadBones(s.palette(), s.entries());
                        lastPalette = s.palette();
                    }
                    if (s.morphWeights() != lastMorph && s.morphWeights().length > 0) {
                        weightsAt = uploadWeights(s.morphWeights());
                        lastMorph = s.morphWeights();
                    }

                    skinPart(layout, s, verts, outHandle, byteOffset, bonesTexel, weightsAt);
                    Matrix4f mv = new Matrix4f(rsMv).mul(s.pose());
                    GpuBufferSlice slice = RenderSystem.getDynamicUniforms().writeTransform(
                            mv, new Vector4f(1f, 1f, 1f, 1f), new Vector3f(), new Matrix4f());
                    prepared.add(new PreparedDraw(s, byteOffset, verts, slice));
                    byteOffset += (long) verts * layout.stride;
                }
            } finally {
                if (RenderStats.ENABLED) RenderStats.gpuFlushNanos += System.nanoTime() - t0;
            }
        }

        @Override
        public void executeGroup(FeatureFrameContext context, OitStage oitStage, RenderPass pass, int stage,
                                 List<Submit> submits, boolean translucent) {
            if (oitStage != null || prepared.isEmpty() || outputGpuBuffer == null) return;
            GpuTextureView overlayView = Minecraft.getInstance().gameRenderer.overlayTexture().getTextureView();
            GpuSampler clampNearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);

            for (PreparedDraw d : prepared) {
                Submit s = d.submit();
                AbstractTexture tex = context.textureManager().getTexture(s.texture());
                CompiledRenderPipeline compiled = RenderSystem.getCompiledPipeline(s.pipeline());
                pass.setPipeline(compiled);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", d.dynamicTransforms());
                pass.setUniform("Sampler0", tex.getTextureView(), tex.getSampler());
                pass.setUniform("Sampler1", overlayView, clampNearest);
                pass.setUniform("Sampler2", context.lightmap(), clampNearest);
                pass.setVertexBuffer(0, outputGpuBuffer.slice(d.outByteOffset(), (long) d.vertices() * layout(s.pipeline().getVertexFormatBinding(0)).stride));
                pass.setIndexBuffer(s.gpu().indexBuffer(), IndexType.INT);
                pass.drawIndexed(s.gpu().indexCount()[s.partIndex()], 1, s.gpu().firstIndex()[s.partIndex()], 0, 0);
            }
        }

        @Override
        public void close() {
            if (outputGpuBuffer != null) {
                outputGpuBuffer.close();
                outputGpuBuffer = null;
            }
        }
    }

    private static void skinPart(Layout layout, Submit s, int vertices, int outHandle, long outOffset,
                                 long bonesTexel, long weightsAt) {
        GpuModelData gpu = s.gpu();
        int part = s.partIndex();
        GlStateManager._glUseProgram(layout.program);
        int argb = s.color();
        GL20.glUniform4f(layout.locTint, ((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f,
                (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
        GL20.glUniform1i(layout.locOverlay, s.overlay());
        GL20.glUniform1i(layout.locLight, s.light());
        GL20.glUniform1i(layout.locPalette, (int) (bonesTexel / 3));
        GL20.glUniform1i(layout.locMorphWeightsAt, (int) weightsAt);

        if (gpu.hasMorphs(part) && s.morphWeights().length > 0 && gpu.morphBuffer() != null) {
            GL20.glUniform1i(layout.locMorphBase, gpu.morphBase()[part]);
            GL20.glUniform1i(layout.locMorphTargets, gpu.morphTargets()[part]);
            GL20.glUniform1i(layout.locMorphVertices, gpu.morphVertices()[part]);
            GL20.glUniform1i(layout.locMorphFirst, gpu.firstVertex()[part]);
            GL20.glUniform1i(layout.locMorphWeightOffset, gpu.morphWeightOffset()[part]);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + MORPHS_UNIT);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, morphProxyTex);
            GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, ((GlBuffer) gpu.morphBuffer()).handle());
        } else {
            GL20.glUniform1i(layout.locMorphTargets, 0);
        }
        if (layout.frames) {
            GpuBuffer framesBuf = gpu.framesBuffer();
            if (framesBuf != null) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + FRAMES_UNIT);
                GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, framesProxyTex);
                GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, ((GlBuffer) framesBuf).handle());
            }
        }
        if (layout.renderIds) {
            GL20.glUniform3i(layout.locRenderIds, s.id0(), s.id1(), s.id2());
        }
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + BONES_UNIT);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, bonesTex);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + MORPH_WEIGHTS_UNIT);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, weightsTex);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);

        GL30.glBindVertexArray(inputVao(gpu));
        GL30.glBindBufferRange(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, outHandle, outOffset, (long) vertices * layout.stride);
        GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
        GL30.glBeginTransformFeedback(GL11.GL_POINTS);
        GL11.glDrawArrays(GL11.GL_POINTS, gpu.firstVertex()[part], vertices);
        GL30.glEndTransformFeedback();
        GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
        GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
        GL30.glBindVertexArray(0);
        GlStateManager._glUseProgram(0);
    }

    private static long uploadBones(float[] palette, int entries) {
        int floats = entries * 12;
        if (upload.capacity() < floats) {
            MemoryUtil.memFree(upload);
            upload = MemoryUtil.memAllocFloat(Math.max(floats, upload.capacity() * 2));
        }
        upload.clear();
        for (int i = 0, m = 0; i < entries; i++, m += 16) {
            upload.put(palette[m]).put(palette[m + 4]).put(palette[m + 8]).put(palette[m + 12]);
            upload.put(palette[m + 1]).put(palette[m + 5]).put(palette[m + 9]).put(palette[m + 13]);
            upload.put(palette[m + 2]).put(palette[m + 6]).put(palette[m + 10]).put(palette[m + 14]);
        }
        upload.flip();
        long bytes = (long) floats * 4;
        if (bonesCapacity < bytes) {
            bonesCapacity = Math.max(bonesCapacity * 2, bytes);
        }
        GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, bonesTbo);
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, upload, GL15.GL_STREAM_DRAW);
        GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0);
        return 0;
    }

    private static long uploadWeights(float[] weights) {
        int floats = (weights.length + 3) & ~3;
        if (upload.capacity() < floats) {
            MemoryUtil.memFree(upload);
            upload = MemoryUtil.memAllocFloat(Math.max(floats, upload.capacity() * 2));
        }
        upload.clear();
        upload.put(weights);
        while (upload.position() < floats) upload.put(0f);
        upload.flip();
        GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, weightsTbo);
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, upload, GL15.GL_STREAM_DRAW);
        GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0);
        return 0;
    }

    private static int link(String[] varyings) {
        int vs = GL20.glCreateShader(GL20.GL_VERTEX_SHADER);
        GL20.glShaderSource(vs, SOURCE);
        GL20.glCompileShader(vs);
        if (GL20.glGetShaderi(vs, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            LOGGER.error("Animatio transform-feedback shader failed to compile: {}", GL20.glGetShaderInfoLog(vs));
            GL20.glDeleteShader(vs);
            return 0;
        }
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, vs);
        GL20.glBindAttribLocation(p, 0, "Position");
        GL20.glBindAttribLocation(p, 1, "Color");
        GL20.glBindAttribLocation(p, 2, "UV0");
        GL20.glBindAttribLocation(p, 3, "Normal");
        GL20.glBindAttribLocation(p, 4, "Joints");
        GL20.glBindAttribLocation(p, 5, "Weights");
        GL30.glTransformFeedbackVaryings(p, varyings, GL30.GL_INTERLEAVED_ATTRIBS);
        GL20.glLinkProgram(p);
        GL20.glDetachShader(p, vs);
        GL20.glDeleteShader(vs);
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            LOGGER.error("Animatio transform-feedback program failed to link: {}", GL20.glGetProgramInfoLog(p));
            GL20.glDeleteProgram(p);
            return 0;
        }
        GlStateManager._glUseProgram(p);
        setSampler(p, "Bones", BONES_UNIT);
        setSampler(p, "MorphWeights", MORPH_WEIGHTS_UNIT);
        setSampler(p, "Morphs", MORPHS_UNIT);
        setSampler(p, "Frames", FRAMES_UNIT);
        GlStateManager._glUseProgram(0);
        return p;
    }

    private static void setSampler(int program, String name, int unit) {
        int location = GL20.glGetUniformLocation(program, name);
        if (location >= 0) GL20.glUniform1i(location, unit);
    }

    private static final String SOURCE = """
            #version 150

            in vec3 Position;
            in vec4 Color;
            in vec2 UV0;
            in vec3 Normal;
            in ivec4 Joints;
            in vec4 Weights;

            uniform samplerBuffer Bones;
            uniform samplerBuffer MorphWeights;
            uniform samplerBuffer Morphs;
            uniform samplerBuffer Frames;
            uniform vec4 Tint;
            uniform int Overlay;
            uniform int Light;
            uniform int Palette;
            uniform int MorphWeightsAt;
            uniform int MorphBase;
            uniform int MorphTargets;
            uniform int MorphVertices;
            uniform int MorphFirstVertex;
            uniform int MorphWeightOffset;
            uniform ivec3 RenderIds;

            out vec3 tf_Position;
            flat out uint tf_Color;
            out vec2 tf_UV0;
            flat out uint tf_Overlay;
            flat out uint tf_Light;
            flat out uint tf_Normal;
            flat out uvec2 tf_Entity;
            out vec2 tf_MidTexCoord;
            flat out uint tf_Tangent;

            mat4 bone(int index) {
                int b = (Palette + index) * 3;
                return transpose(mat4(texelFetch(Bones, b), texelFetch(Bones, b + 1), texelFetch(Bones, b + 2), vec4(0.0, 0.0, 0.0, 1.0)));
            }

            uint unorm8(float v) {
                return uint(clamp(v, 0.0, 1.0) * 255.0 + 0.5);
            }

            uint snorm8(float v) {
                return uint(int(clamp(v, -1.0, 1.0) * 127.0)) & 255u;
            }

            void main() {
                vec3 position = Position;
                vec3 normal = Normal;
                if (MorphTargets > 0) {
                    int vertex = gl_VertexID - MorphFirstVertex;
                    int first = MorphWeightsAt + MorphWeightOffset;
                    for (int t = 0; t < MorphTargets; t++) {
                        int wi = first + t;
                        float w = texelFetch(MorphWeights, wi / 4)[wi % 4];
                        if (w == 0.0) continue;
                        int texel = MorphBase + (t * MorphVertices + vertex) * 2;
                        position += w * texelFetch(Morphs, texel).xyz;
                        normal += w * texelFetch(Morphs, texel + 1).xyz;
                    }
                }
                mat4 skin = bone(Joints.x) * Weights.x;
                if (Weights.y > 0.0) skin += bone(Joints.y) * Weights.y;
                if (Weights.z > 0.0) skin += bone(Joints.z) * Weights.z;
                if (Weights.w > 0.0) skin += bone(Joints.w) * Weights.w;
                mat3 m3 = mat3(skin);
                tf_Position = (skin * vec4(position, 1.0)).xyz;
                vec3 n = m3 * normal;
                float len = length(n);
                n = len > 1e-12 ? n / len : vec3(0.0, 1.0, 0.0);
                vec4 c = Color * Tint;
                tf_Color = unorm8(c.r) | (unorm8(c.g) << 8) | (unorm8(c.b) << 16) | (unorm8(c.a) << 24);
                tf_UV0 = UV0;
                tf_Overlay = uint(Overlay);
                tf_Light = uint(Light);
                tf_Normal = snorm8(n.x) | (snorm8(n.y) << 8) | (snorm8(n.z) << 16);

                tf_Entity = uvec2((uint(RenderIds.x) & 0xFFFFu) | ((uint(RenderIds.y) & 0xFFFFu) << 16), uint(RenderIds.z) & 0xFFFFu);
                vec4 frame = texelFetch(Frames, gl_VertexID * 2);
                tf_MidTexCoord = texelFetch(Frames, gl_VertexID * 2 + 1).xy;
                vec3 t = m3 * frame.xyz;
                t -= n * dot(n, t);
                float tl = length(t);
                if (tl > 1e-6) t /= tl;
                else t = normalize(abs(n.x) < 0.9 ? vec3(0.0, n.z, -n.y) : vec3(-n.z, 0.0, n.x));
                float handedness = determinant(m3) < 0.0 ? -frame.w : frame.w;
                tf_Tangent = snorm8(t.x) | (snorm8(t.y) << 8) | (snorm8(t.z) << 16) | (snorm8(handedness) << 24);
            }
            """;
}
