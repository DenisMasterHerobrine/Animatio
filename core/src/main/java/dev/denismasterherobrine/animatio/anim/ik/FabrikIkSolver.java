package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;

/**
 * FABRIK (Forward And Backward Reaching Inverse Kinematics) solver for chains of 2 or more bones.
 */
public final class FabrikIkSolver {
    private FabrikIkSolver() {
    }

    /**
     * Solve {@code chain} in model space so its final joint approaches {@code (tx, ty, tz)}.
     * Mutates {@code pose.r} and keeps {@code globals} updated for the modified subtree.
     */
    public static boolean solve(Skeleton sk, Pose pose, float[] globals, IkChainConfig chain,
                                float tx, float ty, float tz, float weight,
                                boolean hasPole, float px, float py, float pz,
                                IkSolver.Scratch scratch) {
        if (weight <= 1e-4f) return false;
        int[] bones = chain.bones();
        int k = bones.length;
        if (k < 2) return false;
        int n = sk.size();
        for (int i = 0; i < k; i++) {
            if (bones[i] < 0 || bones[i] >= n) return false;
        }

        scratch.ensureChainCapacity(k);
        float[] pts = scratch.points;
        float[] len = scratch.lengths;

        // Extract current joint positions and rest segment lengths
        for (int i = 0; i < k; i++) {
            int o = bones[i] * 16;
            pts[i * 3] = globals[o + 12];
            pts[i * 3 + 1] = globals[o + 13];
            pts[i * 3 + 2] = globals[o + 14];
        }
        float totalLen = 0f;
        for (int i = 0; i < k - 1; i++) {
            float dx = pts[(i + 1) * 3] - pts[i * 3];
            float dy = pts[(i + 1) * 3 + 1] - pts[i * 3 + 1];
            float dz = pts[(i + 1) * 3 + 2] - pts[i * 3 + 2];
            float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (l < IkSolver.EPS) return false;
            len[i] = l;
            totalLen += l;
        }

        float rootX = pts[0], rootY = pts[1], rootZ = pts[2];
        float toTx = tx - rootX, toTy = ty - rootY, toTz = tz - rootZ;
        float distToTarget = (float) Math.sqrt(toTx * toTx + toTy * toTy + toTz * toTz);

        int last = k - 1;
        if (distToTarget >= totalLen - IkSolver.EPS) {
            // Unreachable: extend straight from root toward target
            float inv = distToTarget < IkSolver.EPS ? 0f : 1f / distToTarget;
            float ux = inv == 0f ? 0f : toTx * inv;
            float uy = inv == 0f ? 1f : toTy * inv;
            float uz = inv == 0f ? 0f : toTz * inv;
            for (int i = 0; i < k - 1; i++) {
                pts[(i + 1) * 3] = pts[i * 3] + ux * len[i];
                pts[(i + 1) * 3 + 1] = pts[i * 3 + 1] + uy * len[i];
                pts[(i + 1) * 3 + 2] = pts[i * 3 + 2] + uz * len[i];
            }
        } else {
            // Apply subtle initial pole nudge on intermediate joints when nearly straight
            if (hasPole && k >= 3) {
                float poleStrength = 0.05f;
                for (int i = 1; i < k - 1; i++) {
                    int o = i * 3;
                    pts[o] += (px - pts[o]) * poleStrength;
                    pts[o + 1] += (py - pts[o + 1]) * poleStrength;
                    pts[o + 2] += (pz - pts[o + 2]) * poleStrength;
                }
            }

            float tolSq = chain.tolerance() * chain.tolerance();
            int maxIter = chain.maxIterations();
            for (int iter = 0; iter < maxIter; iter++) {
                float ex = pts[last * 3] - tx;
                float ey = pts[last * 3 + 1] - ty;
                float ez = pts[last * 3 + 2] - tz;
                if (ex * ex + ey * ey + ez * ez <= tolSq) break;

                // Forward reaching: pin tip at target, pull parents toward children
                pts[last * 3] = tx;
                pts[last * 3 + 1] = ty;
                pts[last * 3 + 2] = tz;
                for (int i = k - 2; i >= 0; i--) {
                    placeAtDistance(pts, i, i + 1, len[i]);
                }

                // Backward reaching: pin root back at origin, push children along segments
                pts[0] = rootX;
                pts[1] = rootY;
                pts[2] = rootZ;
                for (int i = 0; i < k - 1; i++) {
                    placeAtDistance(pts, i + 1, i, len[i]);
                }
            }
        }

        int rotatable = k - 1;
        boolean partial = weight < 0.9999f;
        if (partial) IkSolver.saveLocalRotations(pose, bones, rotatable, scratch);

        // Convert solved joint positions into hierarchical local bone rotations
        for (int i = 0; i < rotatable; i++) {
            int bi = bones[i];
            int bNext = bones[i + 1];
            int oi = bi * 16, oNext = bNext * 16;

            float ax = globals[oi + 12], ay = globals[oi + 13], az = globals[oi + 14];
            float cx = globals[oNext + 12], cy = globals[oNext + 13], cz = globals[oNext + 14];
            float txNext = pts[(i + 1) * 3], tyNext = pts[(i + 1) * 3 + 1], tzNext = pts[(i + 1) * 3 + 2];

            IkSolver.fromToQuat(
                    cx - ax, cy - ay, cz - az,
                    txNext - ax, tyNext - ay, tzNext - az,
                    hasPole ? px - ax : 0f, hasPole ? py - ay : 1f, hasPole ? pz - az : 0f,
                    scratch.qScratch, 0);
            IkSolver.applyModelSpaceDelta(sk, pose, globals, bi, scratch.qScratch, 0, scratch);
        }

        if (partial) IkSolver.blendLocalRotations(sk, pose, globals, bones, rotatable, weight, scratch);
        return true;
    }

    private static void placeAtDistance(float[] pts, int moveIdx, int anchorIdx, float dist) {
        int mo = moveIdx * 3, ao = anchorIdx * 3;
        float dx = pts[mo] - pts[ao];
        float dy = pts[mo + 1] - pts[ao + 1];
        float dz = pts[mo + 2] - pts[ao + 2];
        float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < IkSolver.EPS) {
            pts[mo] = pts[ao];
            pts[mo + 1] = pts[ao + 1] + dist;
            pts[mo + 2] = pts[ao + 2];
        } else {
            float scale = dist / l;
            pts[mo] = pts[ao] + dx * scale;
            pts[mo + 1] = pts[ao + 1] + dy * scale;
            pts[mo + 2] = pts[ao + 2] + dz * scale;
        }
    }
}
