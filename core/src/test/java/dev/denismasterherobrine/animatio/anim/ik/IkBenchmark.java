package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.math.Mat4;
import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

/**
 * Throughput benchmark for Two-Bone Analytical & FABRIK IK solvers.
 * Run with {@code ./gradlew :core:test -PincludeBenchmarks --tests "*IkBenchmark*" -i}.
 */
@Tag("benchmark")
class IkBenchmark {
    @Test
    void throughput() {
        int n = 8;
        String[] names = new String[n];
        int[] parents = new int[n];
        float[] t = new float[n * 3], r = new float[n * 4], s = new float[n * 3];
        Arrays.fill(s, 1f);
        for (int i = 0; i < n; i++) {
            names[i] = "b" + i;
            parents[i] = i - 1;
            t[i * 3 + 1] = i == 0 ? 0f : 0.5f;
            r[i * 4 + 3] = 1f;
        }
        Skeleton sk = new Skeleton(names, parents, t, r, s);
        Pose pose = new Pose(sk);
        float[] globals = new float[n * 16];
        IkChainConfig twoBone = IkChainConfig.twoBone("arm", 0, 1, 2, 1f, true, 0f, 0f, -1f);
        IkChainConfig fabrik = IkChainConfig.fabrik("chain6", new int[]{0, 1, 2, 3, 4, 5}, 1f, 10, 1e-3f, false, 0f, 0f, 0f);
        IkSolver.Scratch scratch = new IkSolver.Scratch();

        int iters = 50_000;
        for (int round = 0; round < 5; round++) {
            long a = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                pose.setRest(sk);
                Mat4.computeGlobals(sk, pose, globals);
                TwoBoneIkSolver.solve(sk, pose, globals, twoBone, 0.4f, 0.7f, 0.2f, 1f, true, 0f, 0.3f, -1f, scratch);
            }
            long twoNs = System.nanoTime() - a;

            long b = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                pose.setRest(sk);
                Mat4.computeGlobals(sk, pose, globals);
                FabrikIkSolver.solve(sk, pose, globals, fabrik, 1.1f, 1.5f, 0.4f, 1f, false, 0f, 0f, 0f, scratch);
            }
            long fabNs = System.nanoTime() - b;
            System.out.printf("round %d: two-bone %.2f us/solve | fabrik6 %.2f us/solve%n",
                    round, twoNs / (iters * 1000.0), fabNs / (iters * 1000.0));
        }
    }
}
