package dev.denismasterherobrine.animatio.anim.ik;

import java.util.Arrays;

/**
 * Resolved configuration of an inverse-kinematics bone chain on a skeleton.
 * <p>
 * {@code bones} lists bone indices ordered from the root joint to the end effector:
 * {@code [root, mid, end]} for {@link Kind#TWO_BONE}, or 2+ bones for {@link Kind#FABRIK}.
 */
public record IkChainConfig(
        String name,
        Kind kind,
        int[] bones,
        float defaultWeight,
        int maxIterations,
        float tolerance,
        boolean hasDefaultPole,
        float poleX,
        float poleY,
        float poleZ,
        // Precomputed parameter keys so ControllerImpl never allocates Strings per frame
        String paramX,
        String paramY,
        String paramZ,
        String paramWeight,
        String paramPoleX,
        String paramPoleY,
        String paramPoleZ
) {
    public enum Kind {
        TWO_BONE,
        FABRIK
    }

    public static final int DEFAULT_MAX_ITERATIONS = 10;
    public static final float DEFAULT_TOLERANCE = 1e-3f;

    public IkChainConfig(String name, Kind kind, int[] bones, float defaultWeight, int maxIterations,
                         float tolerance, boolean hasDefaultPole, float poleX, float poleY, float poleZ) {
        this(
                name,
                kind,
                bones.clone(),
                Math.max(0f, Math.min(1f, defaultWeight)),
                Math.max(1, maxIterations),
                Math.max(1e-5f, tolerance),
                hasDefaultPole,
                poleX, poleY, poleZ,
                "ik:" + name + ":x",
                "ik:" + name + ":y",
                "ik:" + name + ":z",
                "ik:" + name + ":w",
                "ik:" + name + ":px",
                "ik:" + name + ":py",
                "ik:" + name + ":pz"
        );
        if (name == null || name.isBlank()) throw new IllegalArgumentException("IK chain name must not be blank");
        if (kind == Kind.TWO_BONE && this.bones.length != 3) {
            throw new IllegalArgumentException("TWO_BONE IK chain '" + name + "' requires 3 bones, got " + this.bones.length);
        }
        if (kind == Kind.FABRIK && this.bones.length < 2) {
            throw new IllegalArgumentException("FABRIK IK chain '" + name + "' requires at least 2 bones");
        }
    }

    public static IkChainConfig twoBone(String name, int root, int mid, int end, float defaultWeight,
                                        boolean hasPole, float px, float py, float pz) {
        return new IkChainConfig(name, Kind.TWO_BONE, new int[]{root, mid, end}, defaultWeight, 1,
                DEFAULT_TOLERANCE, hasPole, px, py, pz);
    }

    public static IkChainConfig fabrik(String name, int[] bones, float defaultWeight, int maxIterations,
                                       float tolerance, boolean hasPole, float px, float py, float pz) {
        return new IkChainConfig(name, Kind.FABRIK, bones, defaultWeight, maxIterations, tolerance,
                hasPole, px, py, pz);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof IkChainConfig other
                && name.equals(other.name)
                && kind == other.kind
                && Arrays.equals(bones, other.bones)
                && Float.compare(defaultWeight, other.defaultWeight) == 0
                && maxIterations == other.maxIterations
                && Float.compare(tolerance, other.tolerance) == 0
                && hasDefaultPole == other.hasDefaultPole
                && Float.compare(poleX, other.poleX) == 0
                && Float.compare(poleY, other.poleY) == 0
                && Float.compare(poleZ, other.poleZ) == 0;
    }

    @Override
    public int hashCode() {
        int h = name.hashCode();
        h = 31 * h + kind.hashCode();
        h = 31 * h + Arrays.hashCode(bones);
        return h;
    }
}
