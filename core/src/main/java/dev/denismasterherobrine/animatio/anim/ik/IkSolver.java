package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.math.Mat4;
import dev.denismasterherobrine.animatio.anim.math.PoseMath;
import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;

import java.util.Arrays;

/**
 * Shared math and scratch state for allocation-free IK solving on {@link Pose} and model-space {@code globals}.
 */
public final class IkSolver {
    static final float EPS = 1e-5f;
    static final float EPS_SQ = 1e-10f;

    private IkSolver() {
    }

    /** Preallocated per-controller scratch arrays reused across frames without heap allocations. */
    public static final class Scratch {
        float[] points = new float[12 * 3];
        float[] lengths = new float[12];
        float[] origRot = new float[12 * 4];
        final float[] qScratch = new float[20];
        boolean[] dirty = new boolean[0];

        void ensureChainCapacity(int chainLen) {
            if (lengths.length < chainLen) {
                points = new float[chainLen * 3];
                lengths = new float[chainLen];
                origRot = new float[chainLen * 4];
            }
        }

        void ensureSkeletonCapacity(int nodeCount) {
            if (dirty.length < nodeCount) dirty = new boolean[nodeCount];
        }
    }

    /**
     * Minimal-arc unit quaternion rotating unit/non-unit direction {@code (ux, uy, uz)} onto
     * {@code (vx, vy, vz)}. Falls back cleanly on 180-degree flips using {@code hintX/Y/Z} if valid.
     */
    static void fromToQuat(float ux, float uy, float uz, float vx, float vy, float vz,
                           float hintX, float hintY, float hintZ, float[] out, int oo) {
        float ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        float vl = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (ul < EPS || vl < EPS) {
            out[oo] = 0f;
            out[oo + 1] = 0f;
            out[oo + 2] = 0f;
            out[oo + 3] = 1f;
            return;
        }
        ux /= ul;
        uy /= ul;
        uz /= ul;
        vx /= vl;
        vy /= vl;
        vz /= vl;

        float dot = ux * vx + uy * vy + uz * vz;
        if (dot > -0.9999f) {
            float cx = uy * vz - uz * vy;
            float cy = uz * vx - ux * vz;
            float cz = ux * vy - uy * vx;
            float qw = 1f + dot;
            float inv = 1f / (float) Math.sqrt(cx * cx + cy * cy + cz * cz + qw * qw);
            out[oo] = cx * inv;
            out[oo + 1] = cy * inv;
            out[oo + 2] = cz * inv;
            out[oo + 3] = qw * inv;
            return;
        }

        // Antiparallel: pick an orthogonal axis, preferring any supplied hint perpendicular to u
        float ax = uy * hintZ - uz * hintY;
        float ay = uz * hintX - ux * hintZ;
        float az = ux * hintY - uy * hintX;
        float al2 = ax * ax + ay * ay + az * az;
        if (al2 < EPS_SQ) {
            float rx = Math.abs(ux) < 0.9f ? 1f : 0f;
            float ry = Math.abs(ux) < 0.9f ? 0f : 1f;
            ax = uy * 0f - uz * ry;
            ay = uz * rx - ux * 0f;
            az = ux * ry - uy * rx;
            al2 = ax * ax + ay * ay + az * az;
        }
        float inv = 1f / (float) Math.sqrt(al2);
        out[oo] = ax * inv;
        out[oo + 1] = ay * inv;
        out[oo + 2] = az * inv;
        out[oo + 3] = 0f;
    }

    /**
     * Apply a model-space delta quaternion {@code qScratch[deltaOff..+3]} to {@code bone}'s local rotation
     * in {@code pose.r}, then refresh {@code globals} for {@code bone} and its descendants.
     */
    static void applyModelSpaceDelta(Skeleton sk, Pose pose, float[] globals, int bone,
                                     float[] qScratch, int deltaOff, Scratch scratch) {
        int parent = sk.parent(bone);
        int pOff = deltaOff + 4;
        if (parent >= 0) {
            Mat4.rotationOf(globals, parent * 16, qScratch, pOff);
        } else {
            qScratch[pOff] = 0f;
            qScratch[pOff + 1] = 0f;
            qScratch[pOff + 2] = 0f;
            qScratch[pOff + 3] = 1f;
        }
        int invOff = deltaOff + 8;
        qScratch[invOff] = -qScratch[pOff];
        qScratch[invOff + 1] = -qScratch[pOff + 1];
        qScratch[invOff + 2] = -qScratch[pOff + 2];
        qScratch[invOff + 3] = qScratch[pOff + 3];

        int tmpOff = deltaOff + 12;
        PoseMath.mulQuat(qScratch, deltaOff, qScratch, pOff, qScratch, tmpOff);
        PoseMath.mulQuat(qScratch, invOff, qScratch, tmpOff, qScratch, tmpOff);
        PoseMath.mulQuat(qScratch, tmpOff, pose.r, bone * 4, pose.r, bone * 4);
        PoseMath.normalizeQuat(pose.r, bone * 4);

        updateSubtreeGlobals(sk, pose, globals, bone, scratch);
    }

    /** Recompute {@code globals} for {@code rootBone} and all of its descendants in topological order. */
    static void updateSubtreeGlobals(Skeleton sk, Pose pose, float[] globals, int rootBone, Scratch scratch) {
        int n = sk.size();
        scratch.ensureSkeletonCapacity(n);
        boolean[] dirty = scratch.dirty;
        Arrays.fill(dirty, 0, n, false);
        dirty[rootBone] = true;

        int[] order = sk.order();
        int[] parents = sk.parents();
        float[] t = pose.t, r = pose.r, s = pose.s;
        for (int k = 0; k < order.length; k++) {
            int i = order[k];
            int p = parents[i];
            if (!dirty[i] && (p < 0 || !dirty[p])) continue;
            dirty[i] = true;
            int o = i * 16;
            Mat4.trs(globals, o,
                    t[i * 3], t[i * 3 + 1], t[i * 3 + 2],
                    r[i * 4], r[i * 4 + 1], r[i * 4 + 2], r[i * 4 + 3],
                    s[i * 3], s[i * 3 + 1], s[i * 3 + 2]);
            if (p >= 0) Mat4.mulAffine(globals, p * 16, globals, o, globals, o);
        }
    }

    /** Blend solved local rotations of {@code bones[0..count-1]} back toward {@code scratch.origRot}. */
    static void blendLocalRotations(Skeleton sk, Pose pose, float[] globals, int[] bones, int count,
                                    float weight, Scratch scratch) {
        if (weight >= 0.9999f) return;
        float[] orig = scratch.origRot;
        for (int i = 0; i < count; i++) {
            int bone = bones[i];
            PoseMath.nlerp(orig, i * 4, pose.r, bone * 4, weight, pose.r, bone * 4);
        }
        updateSubtreeGlobals(sk, pose, globals, bones[0], scratch);
    }

    /** Snapshot current local rotations of {@code bones[0..count-1]} into {@code scratch.origRot}. */
    static void saveLocalRotations(Pose pose, int[] bones, int count, Scratch scratch) {
        scratch.ensureChainCapacity(count);
        for (int i = 0; i < count; i++) {
            int bone = bones[i];
            int bo = bone * 4;
            int so = i * 4;
            scratch.origRot[so] = pose.r[bo];
            scratch.origRot[so + 1] = pose.r[bo + 1];
            scratch.origRot[so + 2] = pose.r[bo + 2];
            scratch.origRot[so + 3] = pose.r[bo + 3];
        }
    }
}
