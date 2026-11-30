package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap;

import java.util.List;

/**
 * Evaluates every active {@link IkChainConfig} on a controller using parameter-driven targets.
 */
public final class IkApplier {
    private IkApplier() {
    }

    /**
     * Run IK chains whose {@code ik:<name>:x/y/z} parameters are present in {@code params}.
     * Expects {@code globals} to match {@code pose} on entry, and keeps {@code globals} updated on exit.
     */
    public static void solveAll(Skeleton sk, Pose pose, float[] globals, List<IkChainConfig> chains,
                                Object2FloatOpenHashMap<String> params, IkSolver.Scratch scratch) {
        if (chains.isEmpty() || params.isEmpty()) return;
        for (int i = 0; i < chains.size(); i++) {
            IkChainConfig chain = chains.get(i);
            if (!params.containsKey(chain.paramX())
                    || !params.containsKey(chain.paramY())
                    || !params.containsKey(chain.paramZ())) {
                continue;
            }
            float tx = params.getFloat(chain.paramX());
            float ty = params.getFloat(chain.paramY());
            float tz = params.getFloat(chain.paramZ());
            if (!Float.isFinite(tx) || !Float.isFinite(ty) || !Float.isFinite(tz)) continue;

            float weight = params.containsKey(chain.paramWeight())
                    ? Math.max(0f, Math.min(1f, params.getFloat(chain.paramWeight())))
                    : chain.defaultWeight();
            if (weight <= 1e-4f || !Float.isFinite(weight)) continue;

            boolean hasPole = chain.hasDefaultPole();
            float px = chain.poleX(), py = chain.poleY(), pz = chain.poleZ();
            if (params.containsKey(chain.paramPoleX())
                    && params.containsKey(chain.paramPoleY())
                    && params.containsKey(chain.paramPoleZ())) {
                float ppx = params.getFloat(chain.paramPoleX());
                float ppy = params.getFloat(chain.paramPoleY());
                float ppz = params.getFloat(chain.paramPoleZ());
                if (Float.isFinite(ppx) && Float.isFinite(ppy) && Float.isFinite(ppz)) {
                    hasPole = true;
                    px = ppx;
                    py = ppy;
                    pz = ppz;
                }
            }

            switch (chain.kind()) {
                case TWO_BONE -> TwoBoneIkSolver.solve(sk, pose, globals, chain, tx, ty, tz, weight,
                        hasPole, px, py, pz, scratch);
                case FABRIK -> FabrikIkSolver.solve(sk, pose, globals, chain, tx, ty, tz, weight,
                        hasPole, px, py, pz, scratch);
            }
        }
    }
}
