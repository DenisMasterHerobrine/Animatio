package dev.denismasterherobrine.animatio.gametest;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerCommand;
import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.AnimationListener;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.client.AnimatioClientApi;
import dev.denismasterherobrine.animatio.client.AnimatioClientConfig;
import dev.denismasterherobrine.animatio.client.render.gl.FeedbackSkinner;
import dev.denismasterherobrine.animatio.client.render.gl.IrisCompat;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import dev.denismasterherobrine.animatio.data.ServerModelRepository;
import dev.denismasterherobrine.animatio.dev.AnimatioDev;
import dev.denismasterherobrine.animatio.dev.RobotEntity;
import dev.denismasterherobrine.animatio.event.CustomAnimationEvent;
import dev.denismasterherobrine.animatio.net.ControllerSyncPayload;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Full end-to-end client + integrated server autotests across OpenGL, Vulkan, and Iris shaderpacks.
 */
@SuppressWarnings("UnstableApiUsage")
public final class AnimatioClientGameTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("AnimatioGameTest");
    private static final AnimationRef JUMP = AnimationRef.of("jump");
    private static final AnimationRef FALL = AnimationRef.of("fall");

    @Override
    public void runTest(ClientGameTestContext context) {
        String mode = System.getProperty("animatio.test.mode", "auto");
        String backend = context.computeOnClient(mc -> RenderSystem.getDevice().getDeviceInfo().backendName());
        boolean irisPresent = IrisCompat.isPresent();
        boolean irisPack = IrisCompat.isShaderPackInUse();
        LOGGER.info("[Stage7Test] backend={}, mode={}, irisPresent={}, irisPack={}", backend, mode, irisPresent, irisPack);

        String tagPrefix = ("stage7_" + backend + "_" + mode).toLowerCase().replaceAll("[^a-z0-9_]", "_");

        try (TestSingleplayerContext sp = context.worldBuilder()
                .setUseConsistentSettings(true)
                .create()) {
            context.runOnClient(mc -> {
                mc.options.pauseOnLostFocus = false;
            });

            // 1. Server model repository, runtime binding, morph/IK parameters, sequences & network codecs
            verifyServerIntegration(sp);

            // 2. Scene 1: Robots + Statue + Attachments + Morphs + Husk override (CPU / Vulkan / Iris TF + shadows)
            sp.getServer().runCommand("time set 3000");
            sp.getServer().runCommand("tp @a 0.5 -60 0.5 0 12");
            sp.getServer().runCommand("setblock 3 -60 10 animatio_dev:robot_statue[facing=north]");
            sp.getServer().runCommand("summon animatio_dev:robot -1.5 -60 5 {NoAI:1b,Rotation:[180f,0f]}");
            sp.getServer().runCommand("summon animatio_dev:robot 0.5 -60 5 {NoAI:1b,Rotation:[180f,0f]}");
            sp.getServer().runCommand("summon animatio_dev:robot 2.5 -60 5 {NoAI:1b,Rotation:[180f,0f]}");
            sp.getServer().runCommand("summon minecraft:husk -3.2 -60 5.5 {NoAI:1b,Rotation:[190f,0f],"
                    + "ArmorItems:[{},{},{},{id:\"minecraft:iron_helmet\",count:1}],HandItems:[{id:\"minecraft:iron_axe\",count:1},{}]}");

            context.waitTicks(10);
            sp.getServer().runCommand("item replace entity @e[type=animatio_dev:robot,limit=3,sort=nearest] armor.head with minecraft:golden_helmet");
            sp.getServer().runCommand("item replace entity @e[type=animatio_dev:robot,limit=3,sort=nearest] weapon.mainhand with minecraft:diamond_sword");
            sp.getServer().runCommand("animatio morph @e[type=animatio_dev:robot,limit=3,sort=nearest] antenna 1");
            sp.getServer().runCommand("animatio morph @e[type=animatio_dev:robot,limit=3,sort=nearest] chest 1");
            sp.getServer().runCommand("animatio play @e[type=animatio_dev:robot,limit=1,sort=furthest] wave");

            context.waitTicks(25);
            context.takeScreenshot(tagPrefix + "_showcase");

            if ("iris".equals(mode)) {
                if (!IrisCompat.isShaderPackInUse()) {
                    throw new AssertionError("Expected Iris shader pack AnimatioTest to be active!");
                }
                if (!FeedbackSkinner.isActive()) {
                    throw new AssertionError("Expected FeedbackSkinner to be active under Iris!");
                }
            }

            // 3. Scene 2: Analytical Two-Bone IK showcase driven via /animatio ik
            sp.getServer().runCommand("kill @e[type=animatio_dev:robot]");
            sp.getServer().runCommand("kill @e[type=minecraft:husk]");
            sp.getServer().runCommand("summon animatio_dev:robot 0.5 -60 4.0 {NoAI:1b,Silent:1b,Rotation:[180f,0f]}");
            sp.getServer().runCommand("tp @a 0.5 -60 0.5 0 8");
            context.waitTicks(8);

            // Capture baseline right-hand bone transform on client before IK
            Vector3f handBefore = context.computeOnClient(mc -> {
                var e = mc.level.getEntitiesOfClass(RobotEntity.class, mc.player.getBoundingBox().inflate(16)).getFirst();
                Matrix4f m = new Matrix4f();
                AnimatioApi.controller(e).boneTransform("hand_r", m);
                return m.getTranslation(new Vector3f());
            });

            sp.getServer().runCommand("animatio ik @e[type=animatio_dev:robot,limit=1,sort=nearest] reach_r -0.75 1.75 0.55");
            sp.getServer().runCommand("animatio ik @e[type=animatio_dev:robot,limit=1,sort=nearest] reach_l 0.55 1.85 0.45");
            context.waitTicks(12);

            Vector3f handAfter = context.computeOnClient(mc -> {
                var e = mc.level.getEntitiesOfClass(RobotEntity.class, mc.player.getBoundingBox().inflate(16)).getFirst();
                Matrix4f m = new Matrix4f();
                AnimatioApi.controller(e).boneTransform("hand_r", m);
                return m.getTranslation(new Vector3f());
            });
            if (handBefore.distance(handAfter) < 0.25f) {
                throw new AssertionError("IK target did not move client right hand! before=" + handBefore + ", after=" + handAfter);
            }
            context.takeScreenshot(tagPrefix + "_ik");

            // 3b. Verify /animatio_dev testall + live walking IK Robot & Monke IK (/animatio_dev ik & monke)
            sp.getServer().runCommand("execute as @e[type=animatio_dev:robot] run tp @s 0 -200 0");
            sp.getServer().runCommand("execute positioned 0.5 -60 0.5 run animatio_dev testall");
            sp.getServer().runCommand("animatio_dev ik aim arm_r pos 0.5 -58.5 3.5");
            sp.getServer().runCommand("animatio_dev ik walk -3.0 -60 6.5 1.2");
            sp.getServer().runCommand("animatio_dev monke aim both pos 0.5 -58.0 3.2");
            sp.getServer().runCommand("animatio_dev monke walk 2.5 -60 6.0 1.2");
            context.waitTicks(20);
            context.takeScreenshot(tagPrefix + "_ik_walk");

            // 4. Scene 3: Player model override + eye_camera check
            sp.getServer().runCommand("tp @a 0.5 -60 0.5 0 0");
            sp.getServer().runCommand("animatio model @a animatio_dev:robot");
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            context.waitTicks(12);
            context.takeScreenshot(tagPrefix + "_player");

            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            sp.getServer().runCommand("animatio model @a reset");
            sp.getServer().runCommand("animatio camera @a @e[type=animatio_dev:robot,limit=1,sort=nearest] eye_camera");
            context.waitTicks(8);
            if (!Boolean.TRUE.equals(context.computeOnClient(mc -> AnimatioClientApi.isCameraViewActive()))) {
                throw new AssertionError("Expected CinematicCamera to be active!");
            }
            context.takeScreenshot(tagPrefix + "_camera");
            sp.getServer().runCommand("animatio camera @a stop");

            // Optional Iris toggle sanity check (off -> Vulkan-like vanilla OpenGL CPU path -> back on)
            if ("iris".equals(mode)) {
                context.runOnClient(mc -> AnimatioClientConfig.setForceFeedbackSkinning(false));
            }

            LOGGER.info("[Stage7Test] PASSED backend={}, mode={}, handMoved={}, irisTfActive={}",
                    backend, mode, handBefore.distance(handAfter), FeedbackSkinner.isActive());
        }
    }

    private static void verifyServerIntegration(TestSingleplayerContext sp) {
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();

            // 1. Model repository & robot.anim.json validation
            var set = Objects.requireNonNull(ServerModelRepository.get(AnimatioDev.ROBOT_MODEL), "robot model loaded");
            var walk = set.clip("walk");
            if (walk == null || !walk.loop() || walk.markers().size() != 2) {
                throw new AssertionError("walk clip invalid");
            }
            if (!(Objects.requireNonNull(set.clip("wave")).markers().getFirst().event() instanceof CustomAnimationEvent)) {
                throw new AssertionError("wave custom event missing");
            }
            var pair = set.transitions().findPair("fall", "get_up");
            if (pair == null || Math.abs(pair.duration() - 0.35f) > 1e-6f) {
                throw new AssertionError("fall -> get_up transition missing");
            }
            if (set.socket("right_hand") == null || set.socket("eye_camera") == null) {
                throw new AssertionError("expected sockets missing");
            }
            if (set.ikChains().size() < 2) {
                throw new AssertionError("expected IK chains arm_r/arm_l from robot.anim.json");
            }

            // 2. Runtime model binding on vanilla Pig + morph/IK + network codec round-trip
            Pig pig = Objects.requireNonNull(EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND));
            pig.snapTo(10, -60, 10, 0, 0);
            level.addFreshEntity(pig);

            AnimatioApi.setModel(pig, AnimatioDev.ROBOT_MODEL);
            ControllerHolder holder = AnimatioApi.holder(pig);
            holder.refreshBinding();
            if (!AnimatioDev.ROBOT_MODEL.equals(holder.model()) || holder.controller().animationSet() == null) {
                throw new AssertionError("Pig failed runtime model bind");
            }
            if (holder.controller().animationSet().skeleton().findMorph("antenna").length != 1) {
                throw new AssertionError("antenna morph slot missing");
            }

            AnimationController ctl = AnimatioApi.controller(pig);
            ctl.setMorphWeight("chest", 0.5f);
            ctl.setIkTarget("arm_r", 0.4f, 1.4f, 0.5f);
            if (ctl.getParameter("morph:chest") != 0.5f || ctl.getParameter("ik:arm_r:x") != 0.4f) {
                throw new AssertionError("Synced morph/IK parameter storage mismatch");
            }

            List<String> events = new ArrayList<>();
            ctl.addListener(new AnimationListener() {
                @Override
                public void onStart(AnimationController c, int id, String key) {
                    events.add(key);
                }
            });
            ctl.play(JUMP.thenWaitSecs(0.2f).thenPlay(FALL));
            List<ControllerCommand> snapshot = holder.controller().snapshot();
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            ControllerSyncPayload payload = ControllerSyncPayload.forEntity(pig.getId(), holder.now(), snapshot);
            ControllerSyncPayload.STREAM_CODEC.encode(buf, payload);
            ControllerSyncPayload decoded = ControllerSyncPayload.STREAM_CODEC.decode(buf);
            if (!decoded.equals(payload)) {
                throw new AssertionError("ControllerSyncPayload round-trip mismatch");
            }

            AnimatioApi.setModel(pig, null);
            holder.refreshBinding();
            if (holder.model() != null) throw new AssertionError("Pig runtime model failed to clear");
            pig.discard();
        });
    }
}
