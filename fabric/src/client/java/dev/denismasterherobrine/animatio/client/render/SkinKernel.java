package dev.denismasterherobrine.animatio.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.denismasterherobrine.animatio.gltf.MeshData;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/**
 * CPU skinning primitives. Pure functions on caller-provided arrays and memory, safe to run on any thread.
 * <p>
 * The kernels walk a mesh's {@linkplain MeshData#spans() spans}: runs of vertices bound rigidly to one joint are
 * transformed with that joint's matrix held in locals, so box models and props pay one matrix load per run; only
 * blended vertices read weights.
 */
public final class SkinKernel {
    /** Bytes per vertex of {@code DefaultVertexFormat.NEW_ENTITY}. */
    public static final int ENTITY_VERTEX_SIZE = 36;
    /** The raw writer assumes little-endian memory, like every platform Minecraft ships for. */
    public static final boolean RAW_WRITES = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    private SkinKernel() {
    }

    public static void finals(float[] pose, int poseOffset, float[] palette, int entries, float[] out, float[] normalScale) {
        SkinMath.finals(pose, poseOffset, palette, entries, out, normalScale);
    }

    public static boolean morph(MeshData mesh, @Nullable float[] weights, float[] outP, float[] outN) {
        return SkinMath.morph(mesh, weights, outP, outN);
    }

    public static void skin(MeshData mesh, float[] m, float[] normalScale, float[] outP, float[] outN, int offset) {
        SkinMath.skin(mesh, m, normalScale, outP, outN, offset);
    }

    public static void skin(MeshData mesh, float[] pos, float[] nrm, boolean exactNormals, float[] m, float[] normalScale,
                            float[] outP, float[] outN, int offset) {
        SkinMath.skin(mesh, pos, nrm, exactNormals, m, normalScale, outP, outN, offset);
    }

    /** Write a mesh's quads from skinned vertices at {@code offset} through a vertex consumer. */
    public static void emitQuads(int[] quads, MeshData mesh, float[] p, float[] n, int offset, VertexConsumer vc,
                                 int color, int overlay, int light) {
        float[] uv = mesh.uvs();
        int[] colors = mesh.packedColors();
        for (int q = 0; q < quads.length; q++) {
            int v = quads[q];
            int o = offset + v * 3;
            int col = colors == null ? color : MaterialResolver.multiply(color, colors[v]);
            vc.addVertex(p[o], p[o + 1], p[o + 2], col, uv[v * 2], uv[v * 2 + 1], overlay, light, n[o], n[o + 1], n[o + 2]);
        }
    }

    /**
     * Write a mesh's quads in the {@code NEW_ENTITY} layout directly to memory at {@code address}
     * ({@code quads.length × 36} bytes). Little-endian only (see {@link #RAW_WRITES}).
     */
    public static void emitQuadsRaw(int[] quads, MeshData mesh, float[] p, float[] n, int offset, long address,
                                    int argb, int overlay, int light) {
        float[] uv = mesh.uvs();
        int[] colors = mesh.packedColors();
        int abgr = toAbgr(argb);
        long a = address;
        for (int q = 0; q < quads.length; q++, a += ENTITY_VERTEX_SIZE) {
            int v = quads[q];
            int o = offset + v * 3;
            MemoryUtil.memPutFloat(a, p[o]);
            MemoryUtil.memPutFloat(a + 4, p[o + 1]);
            MemoryUtil.memPutFloat(a + 8, p[o + 2]);
            MemoryUtil.memPutInt(a + 12, colors == null ? abgr : toAbgr(MaterialResolver.multiply(argb, colors[v])));
            MemoryUtil.memPutFloat(a + 16, uv[v * 2]);
            MemoryUtil.memPutFloat(a + 20, uv[v * 2 + 1]);
            MemoryUtil.memPutInt(a + 24, overlay);
            MemoryUtil.memPutInt(a + 28, light);
            MemoryUtil.memPutInt(a + 32, (normalByte(n[o]) & 0xFF) | (normalByte(n[o + 1]) & 0xFF) << 8 | (normalByte(n[o + 2]) & 0xFF) << 16);
        }
    }

    private static int toAbgr(int argb) {
        return argb & 0xFF00FF00 | (argb >> 16) & 0xFF | (argb & 0xFF) << 16;
    }

    private static byte normalByte(float f) {
        return (byte) ((int) (Math.max(-1f, Math.min(1f, f)) * 127f) & 255);
    }
}
