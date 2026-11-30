package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;

/**
 * Analytical two-bone IK solver ({@code root -> mid -> end}) with optional pole vector and blend weight.
 */
public final class TwoBoneIkSolver {
    private TwoBoneIkSolver() {
    }

    /**
     * Solve {@code chain} so {@code end} reaches {@code (tx, ty, tz)} in model space.
     * Mutates {@code pose.r} and keeps {@code globals} up to date for the modified subtree.
     */
    public static boolean solve(Skeleton sk, Pose pose, float[] globals, IkChainConfig chain,
                                float tx, float ty, float tz, float weight,
                                boolean hasPole, float px, float py, float pz,
                                IkSolver.Scratch scratch) {
        if (weight <= 1e-4f) return false;
        int[] bones = chain.bones();
        if (bones.length != 3) return false;
        int b0 = bones[0], b1 = bones[1], b2 = bones[2];
        int n = sk.size();
        if (b0 < 0 || b0 >= n || b1 < 0 || b1 >= n || b2 < 0 || b2 >= n) return false;

        int o0 = b0 * 16, o1 = b1 * 16, o2 = b2 * 16;
        float ax = globals[o0 + 12], ay = globals[o0 + 13], az = globals[o0 + 14];
        float bx = globals[o1 + 12], by = globals[o1 + 13], bz = globals[o1 + 14];
        float cx = globals[o2 + 12], cy = globals[o2 + 13], cz = globals[o2 + 14];

        float abx = bx - ax, aby = by - ay, abz = bz - az;
        float bcx = cx - bx, bcy = cy - by, bcz = cz - bz;
        float l1 = (float) Math.sqrt(abx * abx + aby * aby + abz * abz);
        float l2 = (float) Math.sqrt(bcx * bcx + bcy * bcy + bcz * bcz);
        if (l1 < IkSolver.EPS || l2 < IkSolver.EPS) return false;

        // Target vector from root
        float ddx = tx - ax, ddy = ty - ay, ddz = tz - az;
        float d = (float) Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
        float tdx, tdy, tdz;
        if (d < IkSolver.EPS) {
            tdx = abx / l1;
            tdy = aby / l1;
            tdz = abz / l1;
        } else {
            tdx = ddx / d;
            tdy = ddy / d;
            tdz = ddz / d;
        }

        float minD = Math.abs(l1 - l2) + 1e-4f;
        float maxD = Math.max(minD, l1 + l2 - 1e-4f);
        float clampedD = Math.max(minD, Math.min(maxD, d));

        float cosAlpha = (l1 * l1 + clampedD * clampedD - l2 * l2) / (2f * l1 * clampedD);
        cosAlpha = Math.max(-1f, Math.min(1f, cosAlpha));
        float sinAlpha = (float) Math.sqrt(Math.max(0f, 1f - cosAlpha * cosAlpha));

        // Bend direction perpendicular to target ray, preferring explicit pole if provided
        float bendX = 0f, bendY = 0f, bendZ = 0f;
        float bendLen2 = 0f;
        if (hasPole) {
            float pvx = px - ax, pvy = py - ay, pvz = pz - az;
            float proj = pvx * tdx + pvy * tdy + pvz * tdz;
            bendX = pvx - tdx * proj;
            bendY = pvy - tdy * proj;
            bendZ = pvz - tdz * proj;
            bendLen2 = bendX * bendX + bendY * bendY + bendZ * bendZ;
        }
        if (bendLen2 < IkSolver.EPS_SQ) {
            // Preserve the current animated bend plane
            float proj = abx * tdx + aby * tdy + abz * tdz;
            bendX = abx - tdx * proj;
            bendY = aby - tdy * proj;
            bendZ = abz - tdz * proj;
            bendLen2 = bendX * bendX + bendY * bendY + bendZ * bendZ;
        }
        if (bendLen2 < IkSolver.EPS_SQ) {
            // Completely straight & collinear: pick a stable orthogonal direction
            float rx = Math.abs(tdy) < 0.9f ? 0f : 1f;
            float ry = Math.abs(tdy) < 0.9f ? 1f : 0f;
            bendX = tdy * 0f - tdz * ry;
            bendY = tdz * rx - tdx * 0f;
            bendZ = tdx * ry - tdy * rx;
            bendLen2 = bendX * bendX + bendY * bendY + bendZ * bendZ;
        }
        float invBend = 1f / (float) Math.sqrt(bendLen2);
        bendX *= invBend;
        bendY *= invBend;
        bendZ *= invBend;

        // Desired mid (B') and clamped target (effectiveT, guaranteed distance L2 from B')
        float targetBx = ax + tdx * (l1 * cosAlpha) + bendX * (l1 * sinAlpha);
        float targetBy = ay + tdy * (l1 * cosAlpha) + bendY * (l1 * sinAlpha);
        float targetBz = az + tdz * (l1 * cosAlpha) + bendZ * (l1 * sinAlpha);

        float effTx = ax + tdx * clampedD;
        float effTy = ay + tdy * clampedD;
        float effTz = az + tdz * clampedD;

        boolean partial = weight < 0.9999f;
        if (partial) IkSolver.saveLocalRotations(pose, bones, 2, scratch);

        // 1. Rotate root bone so (B - A) aligns with (B' - A)
        IkSolver.fromToQuat(
                abx, aby, abz,
                targetBx - ax, targetBy - ay, targetBz - az,
                bendX, bendY, bendZ,
                scratch.qScratch, 0);
        IkSolver.applyModelSpaceDelta(sk, pose, globals, b0, scratch.qScratch, 0, scratch);

        // 2. Re-read B and C after root rotation and rotate mid bone so (C - B) aligns with (effectiveT - B)
        float newBx = globals[o1 + 12], newBy = globals[o1 + 13], newBz = globals[o1 + 14];
        float newCx = globals[o2 + 12], newCy = globals[o2 + 13], newCz = globals[o2 + 14];
        IkSolver.fromToQuat(
                newCx - newBx, newCy - newBy, newCz - newBz,
                effTx - newBx, effTy - newBy, effTz - newBz,
                bendX, bendY, bendZ,
                scratch.qScratch, 0);
        IkSolver.applyModelSpaceDelta(sk, pose, globals, b1, scratch.qScratch, 0, scratch);

        if (partial) IkSolver.blendLocalRotations(sk, pose, globals, bones, 2, weight, scratch);
        return true;
    }
}
