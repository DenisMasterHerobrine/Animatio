package dev.denismasterherobrine.animatio.client.render.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.gltf.MeshData;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;

/**
 * Backend-agnostic GPU geometry of a model via {@code renderpearl} {@link GpuBuffer}s:
 * interleaved vertex buffer, int index buffer, optional morph delta texel buffer, and lazy tangent/mid-UV frame buffer.
 * Works identically on OpenGL and Vulkan.
 */
public final class GpuModelData implements AutoCloseable {
    private static final int STRIDE = GpuShaders.FORMAT.getVertexSize();

    private final GpuBuffer vertexBuffer;
    private final GpuBuffer indexBuffer;
    private final int[] firstIndex;
    private final int[] indexCount;
    private final int[] firstVertex;
    private final int[] morphBase;
    private final int[] morphTargets;
    private final int[] morphVertices;
    private final int[] morphWeightOffset;
    private final @Nullable GpuBuffer morphBuffer;
    private final List<GltfModel.Part> parts;
    private @Nullable GpuBuffer framesBuffer;
    private boolean closed;

    private GpuModelData(List<GltfModel.Part> parts, GpuBuffer vertexBuffer, GpuBuffer indexBuffer,
                         int[] firstIndex, int[] indexCount, int[] firstVertex,
                         int[] morphBase, int[] morphTargets, int[] morphVertices, int[] morphWeightOffset,
                         @Nullable GpuBuffer morphBuffer) {
        this.parts = parts;
        this.vertexBuffer = vertexBuffer;
        this.indexBuffer = indexBuffer;
        this.firstIndex = firstIndex;
        this.indexCount = indexCount;
        this.firstVertex = firstVertex;
        this.morphBase = morphBase;
        this.morphTargets = morphTargets;
        this.morphVertices = morphVertices;
        this.morphWeightOffset = morphWeightOffset;
        this.morphBuffer = morphBuffer;
    }

    /** The model's GPU data, created on first use (render thread). */
    public static @Nullable GpuModelData get(GltfModel model) {
        if (model.gpuData() instanceof GpuModelData data) return data.closed ? null : data;
        GpuModelData data = create(model);
        model.setGpuData(data);
        return data;
    }

    /** Free a model's GPU buffers (render thread). */
    public static void release(GltfModel model) {
        if (model.gpuData() instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
        model.setGpuData(null);
    }

    private static GpuModelData create(GltfModel model) {
        RenderSystem.assertOnRenderThread();
        List<GltfModel.Part> parts = model.parts();
        int vertices = 0, indices = 0;
        long morphTexels = 0;
        for (GltfModel.Part p : parts) {
            MeshData m = p.mesh();
            vertices += m.vertexCount();
            indices += m.indices().length;
            morphTexels += (long) m.morphTargetCount() * m.vertexCount() * 2;
        }
        ByteBuffer vb = MemoryUtil.memAlloc(Math.max(1, vertices) * STRIDE).order(ByteOrder.nativeOrder());
        IntBuffer ib = MemoryUtil.memAllocInt(Math.max(1, indices));
        FloatBuffer mb = morphTexels > 0 ? MemoryUtil.memAllocFloat((int) Math.min(Integer.MAX_VALUE / 4, morphTexels * 4)) : null;
        int n = parts.size();
        int[] first = new int[n], count = new int[n], firstVertex = new int[n];
        int[] morphBase = new int[n], morphTargets = new int[n], morphVertices = new int[n], morphWeightOffset = new int[n];
        try {
            int baseVertex = 0, index = 0, texel = 0;
            for (int pi = 0; pi < n; pi++) {
                MeshData m = parts.get(pi).mesh();
                float[] pos = m.positions(), nrm = m.normals(), uv = m.uvs(), w = m.weights();
                int[] j = m.joints();
                int[] colors = m.packedColors();
                for (int v = 0; v < m.vertexCount(); v++) {
                    // Position (RGB32_FLOAT)
                    vb.putFloat(pos[v * 3]).putFloat(pos[v * 3 + 1]).putFloat(pos[v * 3 + 2]);
                    // Color (RGBA8_UNORM: R, G, B, A bytes)
                    if (colors != null) {
                        int c = colors[v];
                        vb.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
                    } else {
                        vb.put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF);
                    }
                    // UV0 (RG32_FLOAT)
                    vb.putFloat(uv[v * 2]).putFloat(uv[v * 2 + 1]);
                    // UV1 (RG16_SINT) -> NO_OVERLAY
                    vb.putShort((short) 0).putShort((short) 10);
                    // UV2 (RG16_SINT) -> FULL_BRIGHT
                    vb.putShort((short) 240).putShort((short) 240);
                    // Normal (RGBA8_SNORM)
                    vb.put(normalByte(nrm[v * 3])).put(normalByte(nrm[v * 3 + 1])).put(normalByte(nrm[v * 3 + 2])).put((byte) 0);
                    // Joints (RGBA16_UINT)
                    for (int k = 0; k < 4; k++) vb.putShort((short) j[v * 4 + k]);
                    // Weights (RGBA32_FLOAT)
                    for (int k = 0; k < 4; k++) vb.putFloat(w[v * 4 + k]);
                }
                first[pi] = index;
                count[pi] = m.indices().length;
                firstVertex[pi] = baseVertex;
                for (int idx : m.indices()) ib.put(idx);
                index += m.indices().length;
                baseVertex += m.vertexCount();

                int targets = m.morphTargetCount();
                if (targets > 0 && mb != null) {
                    morphBase[pi] = texel;
                    morphTargets[pi] = targets;
                    morphVertices[pi] = m.vertexCount();
                    morphWeightOffset[pi] = m.morphWeightOffset();
                    float[] dp = m.morphPositions(), dn = m.morphNormals();
                    int total = targets * m.vertexCount();
                    for (int e = 0; e < total; e++) {
                        mb.put(dp[e * 3]).put(dp[e * 3 + 1]).put(dp[e * 3 + 2]).put(0f);
                        if (dn != null) mb.put(dn[e * 3]).put(dn[e * 3 + 1]).put(dn[e * 3 + 2]).put(0f);
                        else mb.put(0f).put(0f).put(0f).put(0f);
                    }
                    texel += total * 2;
                } else {
                    morphBase[pi] = -1;
                }
            }
            vb.flip();
            ib.flip();
            if (vertices == 0) {
                vb.limit(STRIDE);
            }
            if (indices == 0) {
                ib.limit(1);
                ib.put(0, 0);
            }

            ByteBuffer ibBytes = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(ib), ib.remaining() * Integer.BYTES);
            GpuDevice device = RenderSystem.getDevice();
            GpuBuffer vertexBuf = device.createBuffer(() -> "animatio_vb_" + model.id(), GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, vb);
            GpuBuffer indexBuf = device.createBuffer(() -> "animatio_ib_" + model.id(), GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, ibBytes);

            GpuBuffer morphBuf = null;
            if (mb != null) {
                mb.flip();
                ByteBuffer mbBytes = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(mb), mb.remaining() * Float.BYTES);
                morphBuf = device.createBuffer(() -> "animatio_morph_" + model.id(),
                        GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, mbBytes);
            }
            return new GpuModelData(parts, vertexBuf, indexBuf, first, count, firstVertex,
                    morphBase, morphTargets, morphVertices, morphWeightOffset, morphBuf);
        } finally {
            MemoryUtil.memFree(vb);
            MemoryUtil.memFree(ib);
            if (mb != null) MemoryUtil.memFree(mb);
        }
    }

    public GpuBuffer vertexBuffer() {
        return vertexBuffer;
    }

    public GpuBuffer indexBuffer() {
        return indexBuffer;
    }

    public @Nullable GpuBuffer morphBuffer() {
        return morphBuffer;
    }

    public int[] firstIndex() {
        return firstIndex;
    }

    public int[] indexCount() {
        return indexCount;
    }

    public int[] firstVertex() {
        return firstVertex;
    }

    public int[] morphBase() {
        return morphBase;
    }

    public int[] morphTargets() {
        return morphTargets;
    }

    public int[] morphVertices() {
        return morphVertices;
    }

    public int[] morphWeightOffset() {
        return morphWeightOffset;
    }

    public boolean hasMorphs(int part) {
        return morphBase[part] >= 0;
    }

    /** Lazily computes per-vertex tangents and mid texture coordinates ({@link SurfaceFrames}) into a texel buffer. */
    public @Nullable GpuBuffer framesBuffer() {
        if (framesBuffer != null || closed) return framesBuffer;
        int vertices = 0;
        for (GltfModel.Part p : parts) vertices += p.mesh().vertexCount();
        FloatBuffer fb = MemoryUtil.memAllocFloat(Math.max(1, vertices) * SurfaceFrames.FLOATS_PER_VERTEX);
        try {
            for (GltfModel.Part p : parts) fb.put(SurfaceFrames.compute(p.mesh(), p.quads()));
            if (vertices == 0) fb.put(new float[SurfaceFrames.FLOATS_PER_VERTEX]);
            fb.flip();
            ByteBuffer fbBytes = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(fb), fb.remaining() * Float.BYTES);
            framesBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "animatio_frames", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, fbBytes);
        } finally {
            MemoryUtil.memFree(fb);
        }
        return framesBuffer;
    }

    private static byte normalByte(float v) {
        return (byte) Math.round(Math.max(-1f, Math.min(1f, v)) * 127f);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        vertexBuffer.close();
        indexBuffer.close();
        if (morphBuffer != null) morphBuffer.close();
        if (framesBuffer != null) framesBuffer.close();
    }
}
