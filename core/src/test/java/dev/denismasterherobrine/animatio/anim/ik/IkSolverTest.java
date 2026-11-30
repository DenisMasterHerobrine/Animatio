package dev.denismasterherobrine.animatio.anim.ik;

import dev.denismasterherobrine.animatio.anim.math.Mat4;
import dev.denismasterherobrine.animatio.anim.model.AnimationSet;
import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import dev.denismasterherobrine.animatio.anim.model.Socket;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerImpl;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IkSolverTest {
    private static Skeleton linearChain(int count, float segLen) {
        String[] names = new String[count];
        int[] parents = new int[count];
        float[] restT = new float[count * 3];
        float[] restR = new float[count * 4];
        float[] restS = new float[count * 3];
        Arrays.fill(restS, 1f);
        for (int i = 0; i < count; i++) {
            names[i] = "b" + i;
            parents[i] = i - 1;
            restT[i * 3 + 1] = i == 0 ? 0f : segLen;
            restR[i * 4 + 3] = 1f;
        }
        return new Skeleton(names, parents, restT, restR, restS);
    }

    private static Pose restPose(Skeleton sk) {
        Pose pose = new Pose(sk);
        pose.setRest(sk);
        return pose;
    }

    private static Vector3f pos(float[] globals, int bone) {
        int o = bone * 16;
        return new Vector3f(globals[o + 12], globals[o + 13], globals[o + 14]);
    }

    @Test
    void twoBoneReachesTargetsAndPreservesLengths() {
        Skeleton sk = linearChain(3, 1.0f);
        Pose pose = new Pose(sk);
        float[] globals = new float[sk.size() * 16];
        Mat4.computeGlobals(sk, pose, globals);

        IkChainConfig chain = IkChainConfig.twoBone("arm", 0, 1, 2, 1f, true, 0f, 0f, -1f);
        IkSolver.Scratch scratch = new IkSolver.Scratch();

        Vector3f[] targets = {
                new Vector3f(1.2f, 0.8f, 0.0f),
                new Vector3f(0.0f, 1.4f, 0.9f),
                new Vector3f(-0.9f, -0.5f, 0.7f),
                new Vector3f(0.4f, 0.4f, 0.4f)
        };
        for (Vector3f t : targets) {
            pose.setRest(sk);
            Mat4.computeGlobals(sk, pose, globals);
            assertTrue(TwoBoneIkSolver.solve(sk, pose, globals, chain, t.x, t.y, t.z, 1f, true, 0f, 0f, -1f, scratch));

            Vector3f a = pos(globals, 0);
            Vector3f b = pos(globals, 1);
            Vector3f c = pos(globals, 2);
            assertEquals(1.0f, a.distance(b), 1e-3f, "L1 length changed");
            assertEquals(1.0f, b.distance(c), 1e-3f, "L2 length changed");
            assertEquals(0.0f, c.distance(t), 1e-3f, "End effector missed target " + t);
        }
    }

    @Test
    void twoBoneHonorsPoleDirection() {
        Skeleton sk = linearChain(3, 1.0f);
        Pose pose = restPose(sk);
        float[] globals = new float[sk.size() * 16];
        Mat4.computeGlobals(sk, pose, globals);
        IkChainConfig chain = IkChainConfig.twoBone("arm", 0, 1, 2, 1f, false, 0f, 0f, 0f);
        IkSolver.Scratch scratch = new IkSolver.Scratch();

        // Target directly at (0, 1.2, 0) while pole points -Z -> mid bends toward -Z
        TwoBoneIkSolver.solve(sk, pose, globals, chain, 0f, 1.2f, 0f, 1f, true, 0f, 0.6f, -2f, scratch);
        Vector3f midNegZ = pos(globals, 1);
        assertTrue(midNegZ.z < -0.5f, "Expected mid Z < -0.5, got " + midNegZ);

        // Reset and pole points +Z -> mid bends toward +Z
        pose.setRest(sk);
        Mat4.computeGlobals(sk, pose, globals);
        TwoBoneIkSolver.solve(sk, pose, globals, chain, 0f, 1.2f, 0f, 1f, true, 0f, 0.6f, 2f, scratch);
        Vector3f midPosZ = pos(globals, 1);
        assertTrue(midPosZ.z > 0.5f, "Expected mid Z > 0.5, got " + midPosZ);
    }

    @Test
    void twoBoneClampsUnreachableTargetSmoothly() {
        Skeleton sk = linearChain(3, 1.0f);
        Pose pose = restPose(sk);
        float[] globals = new float[sk.size() * 16];
        Mat4.computeGlobals(sk, pose, globals);
        IkChainConfig chain = IkChainConfig.twoBone("arm", 0, 1, 2, 1f, false, 0f, 0f, 0f);
        IkSolver.Scratch scratch = new IkSolver.Scratch();

        TwoBoneIkSolver.solve(sk, pose, globals, chain, 5f, 0f, 0f, 1f, false, 0f, 0f, 0f, scratch);
        Vector3f c = pos(globals, 2);
        assertEquals(2.0f, c.x, 1e-2f);
        assertEquals(0.0f, c.y, 0.05f);
        assertEquals(0.0f, c.z, 0.05f);
    }

    @Test
    void fabrikConvergesOnMultiBoneChainAndPreservesSegments() {
        int n = 6;
        float seg = 0.6f;
        Skeleton sk = linearChain(n, seg);
        Pose pose = restPose(sk);
        float[] globals = new float[n * 16];
        Mat4.computeGlobals(sk, pose, globals);

        int[] bones = {0, 1, 2, 3, 4, 5};
        IkChainConfig chain = IkChainConfig.fabrik("tentacle", bones, 1f, 20, 1e-3f, false, 0f, 0f, 0f);
        IkSolver.Scratch scratch = new IkSolver.Scratch();

        Vector3f target = new Vector3f(1.5f, 1.1f, -0.8f);
        assertTrue(FabrikIkSolver.solve(sk, pose, globals, chain, target.x, target.y, target.z, 1f,
                false, 0f, 0f, 0f, scratch));

        Vector3f root = pos(globals, 0);
        assertEquals(0f, root.length(), 1e-4f, "Root must stay pinned");

        for (int i = 0; i < n - 1; i++) {
            float d = pos(globals, i).distance(pos(globals, i + 1));
            assertEquals(seg, d, 1e-3f, "Segment " + i + " length drifted");
        }
        Vector3f tip = pos(globals, n - 1);
        assertEquals(0f, tip.distance(target), 0.01f, "FABRIK tip missed reachable target: tip=" + tip);
    }

    @Test
    void controllerEvaluatesIkAndBlendsWeight() {
        Skeleton sk = linearChain(4, 1.0f);
        IkChainConfig arm = IkChainConfig.fabrik("tail", new int[]{0, 1, 2, 3}, 1f, 16, 1e-3f, true, 0f, 0f, 1f);
        AnimationSet set = AnimationSet.builder("ik_test", sk)
                .socket(new Socket("tip_socket", 3, new float[]{
                        1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1
                }))
                .ikChain(arm)
                .build();

        ControllerImpl ctl = new ControllerImpl(ControllerImpl.Side.CLIENT);
        ctl.bind(set);
        ctl.update(0.0);

        // Rest tip is at (0, 3, 0)
        ctl.evaluate();
        Matrix4f m = new Matrix4f();
        Vector3f restPos = new Vector3f();
        assertTrue(ctl.boneTransform("tip_socket", m));
        m.getTranslation(restPos);
        assertEquals(3.0f, restPos.y, 1e-4f);

        // Set IK target at (1.5, 1.5, 0)
        ctl.setIkTarget("tail", 1.5f, 1.5f, 0f);
        ctl.evaluate();
        Vector3f ikPos = new Vector3f();
        assertTrue(ctl.boneTransform("tip_socket", m));
        m.getTranslation(ikPos);
        assertEquals(0f, ikPos.distance(new Vector3f(1.5f, 1.5f, 0f)), 0.02f);

        // Half weight sits strictly between rest and full IK
        ctl.setIkWeight("tail", 0.5f);
        ctl.evaluate();
        Vector3f halfPos = new Vector3f();
        ctl.boneTransform("b3", m);
        m.getTranslation(halfPos);
        assertTrue(halfPos.x > 0.2f && halfPos.x < 1.3f, "Expected half-weighted intermediate X, got " + halfPos);

        // Clear IK returns exactly to rest pose
        ctl.clearIkTarget("tail");
        ctl.evaluate();
        ctl.boneTransform("b3", m);
        m.getTranslation(restPos);
        assertEquals(0f, restPos.x, 1e-4f);
        assertEquals(3.0f, restPos.y, 1e-4f);
    }
}
