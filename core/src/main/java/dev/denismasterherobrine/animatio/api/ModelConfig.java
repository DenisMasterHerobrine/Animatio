package dev.denismasterherobrine.animatio.api;

import dev.denismasterherobrine.animatio.anim.ik.IkChainConfig;
import dev.denismasterherobrine.animatio.api.event.AnimationEvent;
import dev.denismasterherobrine.animatio.api.event.EventMarker;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.api.playable.BlendSpace;
import dev.denismasterherobrine.animatio.api.playable.Playable;
import dev.denismasterherobrine.animatio.api.playback.TransitionConfig;
import dev.denismasterherobrine.animatio.api.playback.TransitionTable;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Model settings made in code. They are merged over the model's JSON definition (code wins) every time the
 * model is (re)loaded, on both sides. Register with {@link AnimatioApi#configureModel} during mod construction
 * from common code, so the server and the client agree.
 */
public final class ModelConfig {
    private @Nullable LookSettings look;
    public record SocketConfig(String bone, Matrix4fc offset) {
    }

    public record IkSettings(IkChainConfig.Kind kind, List<String> bones, float weight, int maxIterations,
                             float tolerance, boolean hasPole, float poleX, float poleY, float poleZ) {
    }

    final Map<String, Boolean> loops = new HashMap<>();
    final Map<String, Float> speeds = new HashMap<>();
    final Map<String, List<EventMarker>> events = new HashMap<>();
    final Map<String, BlendSpace> blendSpaces = new LinkedHashMap<>();
    final TransitionTable transitions = new TransitionTable();
    final Map<String, SocketConfig> sockets = new LinkedHashMap<>();
    final Map<String, IkSettings> ikChains = new LinkedHashMap<>();

    /** Whether a plain {@code play(clip)} loops. */
    public ModelConfig loop(String clip, boolean loop) {
        loops.put(clip, loop);
        return this;
    }

    public ModelConfig speed(String clip, float speed) {
        if (!(speed > 0f)) throw new IllegalArgumentException("Speed must be > 0");
        speeds.put(clip, speed);
        return this;
    }

    /** Add a keyframe event to a clip of this model. */
    public ModelConfig event(String clip, float time, AnimationEvent event) {
        events.computeIfAbsent(clip, k -> new ArrayList<>()).add(new EventMarker(time, event));
        return this;
    }

    /** Make a blend space playable by name, e.g. {@code play(AnimationRef.of("locomotion"))}. */
    public ModelConfig blendSpace(BlendSpace space) {
        blendSpaces.put(space.name(), space);
        return this;
    }

    public ModelConfig transition(Playable from, Playable to, TransitionConfig transition) {
        transitions.set(from, to, transition);
        return this;
    }

    public ModelConfig defaultTransition(TransitionConfig transition) {
        transitions.setDefault(transition);
        return this;
    }

    /** Name an attachment point: a bone plus a local offset. */
    public ModelConfig socket(String name, String bone, @Nullable Matrix4fc offset) {
        sockets.put(name, new SocketConfig(bone, offset == null ? new Matrix4f() : new Matrix4f(offset)));
        return this;
    }

    /**
     * Turn {@code bone} toward where the entity looks (head yaw relative to the body, and pitch), clamped to the given
     * limits in degrees, after animations are applied. Client side, from the entity's head rotation.
     */
    public ModelConfig look(String bone, float maxYawDegrees, float maxPitchDegrees) {
        this.look = new LookSettings(bone, maxYawDegrees, maxPitchDegrees, 1f);
        return this;
    }

    public record LookSettings(String bone, float maxYaw, float maxPitch, float weight) {
    }

    /** Define an analytical two-bone IK chain ({@code root -> mid -> end}). */
    public ModelConfig ikTwoBone(String name, String rootBone, String midBone, String endBone) {
        return ikTwoBone(name, rootBone, midBone, endBone, null, 1f);
    }

    /** Define an analytical two-bone IK chain with optional model-space default pole vector and blend weight. */
    public ModelConfig ikTwoBone(String name, String rootBone, String midBone, String endBone,
                                 @Nullable Vector3fc defaultPole, float weight) {
        ikChains.put(name, new IkSettings(
                IkChainConfig.Kind.TWO_BONE,
                List.of(rootBone, midBone, endBone),
                weight,
                1,
                IkChainConfig.DEFAULT_TOLERANCE,
                defaultPole != null,
                defaultPole != null ? defaultPole.x() : 0f,
                defaultPole != null ? defaultPole.y() : 0f,
                defaultPole != null ? defaultPole.z() : 0f));
        return this;
    }

    /** Define a FABRIK IK chain for 2 or more bones ordered from root to end effector. */
    public ModelConfig ikFabrik(String name, List<String> bones) {
        return ikFabrik(name, bones, IkChainConfig.DEFAULT_MAX_ITERATIONS, IkChainConfig.DEFAULT_TOLERANCE, 1f);
    }

    /** Define a FABRIK IK chain with solver iteration budget, convergence tolerance and default blend weight. */
    public ModelConfig ikFabrik(String name, List<String> bones, int maxIterations, float tolerance, float weight) {
        ikChains.put(name, new IkSettings(
                IkChainConfig.Kind.FABRIK,
                List.copyOf(bones),
                weight,
                maxIterations,
                tolerance,
                false, 0f, 0f, 0f));
        return this;
    }

    public @Nullable LookSettings look() {
        return look;
    }

    public Map<String, Boolean> loops() {
        return loops;
    }

    public Map<String, Float> speeds() {
        return speeds;
    }

    public Map<String, List<EventMarker>> events() {
        return events;
    }

    public Map<String, BlendSpace> blendSpaces() {
        return blendSpaces;
    }

    public TransitionTable transitions() {
        return transitions;
    }

    public Map<String, SocketConfig> sockets() {
        return sockets;
    }

    public Map<String, IkSettings> ikChains() {
        return ikChains;
    }
}
