package dev.denismasterherobrine.animatio.data;

import com.mojang.serialization.JsonOps;
import dev.denismasterherobrine.animatio.anim.ik.IkChainConfig;
import dev.denismasterherobrine.animatio.anim.model.AnimationSet;
import dev.denismasterherobrine.animatio.anim.model.Clip;
import dev.denismasterherobrine.animatio.anim.model.ClipInfo;
import dev.denismasterherobrine.animatio.anim.model.LookConfig;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import dev.denismasterherobrine.animatio.anim.model.Socket;
import dev.denismasterherobrine.animatio.api.playable.BlendSpace;
import dev.denismasterherobrine.animatio.api.event.EventMarker;
import dev.denismasterherobrine.animatio.api.ModelConfig;
import dev.denismasterherobrine.animatio.event.EventTypes;
import dev.denismasterherobrine.animatio.gltf.ModelData;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Combines a glTF model, its JSON definition and code configuration into an {@link AnimationSet}.
 */
public final class AnimationSetFactory {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");

    private AnimationSetFactory() {
    }

    public static AnimationSet build(Identifier id, ModelData model, @Nullable ModelDefinition def, @Nullable ModelConfig code) {
        ModelDefinition d = def != null ? def : ModelDefinition.EMPTY;
        Skeleton sk = model.skeleton();
        AnimationSet.Builder b = AnimationSet.builder(id.toString(), sk);

        for (Clip clip : model.clips()) {
            String name = clip.name();
            List<EventMarker> markers = new ArrayList<>();
            for (Clip.RawEvent raw : clip.rawEvents()) {
                EventTypes.MARKER_CODEC.parse(JsonOps.INSTANCE, raw.data())
                        .resultOrPartial(err -> LOGGER.warn("Model {}: bad event in glTF extras of '{}': {}", id, name, err))
                        .ifPresent(markers::add);
            }
            boolean loop = model.loopHints().getOrDefault(name, false);
            float speed = 1f;
            ModelDefinition.ClipDef cd = d.clips().get(name);
            if (cd != null) {
                loop = cd.loop().orElse(loop);
                speed = cd.speed().orElse(1f);
                markers.addAll(cd.events());
            }
            if (code != null) {
                loop = code.loops().getOrDefault(name, loop);
                speed = code.speeds().getOrDefault(name, speed);
                markers.addAll(code.events().getOrDefault(name, List.of()));
            }
            b.clip(new ClipInfo(clip, loop, speed, markers));
        }
        for (String name : d.clips().keySet()) {
            if (model.clip(name) == null) LOGGER.warn("Model {}: definition configures missing clip '{}'", id, name);
        }

        for (Map.Entry<String, ModelDefinition.BlendSpaceDef> e : d.blendSpaces().entrySet()) {
            try {
                BlendSpace space = e.getValue().toBlendSpace(e.getKey());
                checkClips(id, space, b);
                b.blendSpace(space);
            } catch (IllegalArgumentException ex) {
                LOGGER.warn("Model {}: invalid blend space '{}': {}", id, e.getKey(), ex.getMessage());
            }
        }
        if (code != null) {
            for (BlendSpace space : code.blendSpaces().values()) {
                checkClips(id, space, b);
                b.blendSpace(space);
            }
        }

        d.transitions().defaultTransition().ifPresent(b.transitions()::setDefault);
        for (ModelDefinition.PairDef pair : d.transitions().pairs()) b.transitions().set(pair.from(), pair.to(), pair.transition());
        if (code != null) b.transitions().putAll(code.transitions());

        for (Map.Entry<String, ModelDefinition.SocketDef> e : d.sockets().entrySet()) {
            ModelDefinition.SocketDef s = e.getValue();
            int bone = sk.find(s.bone());
            if (bone < 0) {
                LOGGER.warn("Model {}: socket '{}' refers to missing bone '{}'", id, e.getKey(), s.bone());
                continue;
            }
            Matrix4f m = new Matrix4f().translate(s.offset())
                    .rotateZYX((float) Math.toRadians(s.rotation().z), (float) Math.toRadians(s.rotation().y), (float) Math.toRadians(s.rotation().x))
                    .scale(s.scale());
            b.socket(new Socket(e.getKey(), bone, m.get(new float[16])));
        }
        if (code != null) {
            for (Map.Entry<String, ModelConfig.SocketConfig> e : code.sockets().entrySet()) {
                int bone = sk.find(e.getValue().bone());
                if (bone < 0) {
                    LOGGER.warn("Model {}: socket '{}' refers to missing bone '{}'", id, e.getKey(), e.getValue().bone());
                    continue;
                }
                b.socket(new Socket(e.getKey(), bone, e.getValue().offset().get(new float[16])));
            }
        }

        b.cameras(model.cameras());
        b.lights(model.lights());
        ModelConfig.LookSettings look = code != null ? code.look() : null;
        if (look == null && d.look().isPresent()) {
            ModelDefinition.LookDef l = d.look().get();
            look = new ModelConfig.LookSettings(l.bone(), l.maxYaw(), l.maxPitch(), l.weight());
        }
        if (look != null) {
            int bone = sk.find(look.bone());
            if (bone < 0) LOGGER.warn("Model {}: look bone '{}' does not exist", id, look.bone());
            else b.look(new LookConfig(bone, look.maxYaw(), look.maxPitch(), look.weight()));
        }

        for (Map.Entry<String, ModelDefinition.IkDef> e : d.ik().entrySet()) {
            ModelDefinition.IkDef defIk = e.getValue();
            IkChainConfig.Kind kind = defIk.type().orElse(
                    defIk.bones().size() == 3 ? IkChainConfig.Kind.TWO_BONE : IkChainConfig.Kind.FABRIK);
            boolean hasPole = defIk.pole().isPresent();
            Vector3f pole = defIk.pole().orElse(new Vector3f());
            addIkChain(id, sk, b, e.getKey(), kind, defIk.bones(), defIk.weight(), defIk.maxIterations(),
                    defIk.tolerance(), hasPole, pole.x, pole.y, pole.z);
        }
        if (code != null) {
            for (Map.Entry<String, ModelConfig.IkSettings> e : code.ikChains().entrySet()) {
                ModelConfig.IkSettings s = e.getValue();
                addIkChain(id, sk, b, e.getKey(), s.kind(), s.bones(), s.weight(), s.maxIterations(),
                        s.tolerance(), s.hasPole(), s.poleX(), s.poleY(), s.poleZ());
            }
        }
        return b.build();
    }

    private static void addIkChain(Identifier id, Skeleton sk, AnimationSet.Builder b, String name,
                                   IkChainConfig.Kind kind, List<String> boneNames, float weight,
                                   int maxIterations, float tolerance,
                                   boolean hasPole, float px, float py, float pz) {
        if (kind == IkChainConfig.Kind.TWO_BONE && boneNames.size() != 3) {
            LOGGER.warn("Model {}: TWO_BONE IK chain '{}' must have 3 bones (found {})", id, name, boneNames.size());
            return;
        }
        if (boneNames.size() < 2) {
            LOGGER.warn("Model {}: IK chain '{}' requires at least 2 bones", id, name);
            return;
        }
        int[] indices = new int[boneNames.size()];
        for (int i = 0; i < boneNames.size(); i++) {
            int idx = sk.find(boneNames.get(i));
            if (idx < 0) {
                LOGGER.warn("Model {}: IK chain '{}' refers to missing bone '{}'", id, name, boneNames.get(i));
                return;
            }
            indices[i] = idx;
        }
        b.ikChain(new IkChainConfig(name, kind, indices, weight, maxIterations, tolerance, hasPole, px, py, pz));
    }

    private static void checkClips(Identifier id, BlendSpace space, AnimationSet.Builder b) {
        for (int i = 0; i < space.size(); i++) {
            String clip = space.clip(i).name();
            if (b.getClip(clip) == null) LOGGER.warn("Model {}: blend space '{}' uses missing clip '{}'", id, space.name(), clip);
        }
    }
}
