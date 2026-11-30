package dev.denismasterherobrine.animatio.client;

import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.material.MaterialOverride;
import dev.denismasterherobrine.animatio.client.camera.CinematicCamera;
import dev.denismasterherobrine.animatio.client.model.ClientModelManager;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.client.render.ModelLights;
import dev.denismasterherobrine.animatio.client.render.gpu.GpuShaders;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-only API: material overrides, custom shaders, model access and bone positions.
 */
public final class AnimatioClientApi {
    private AnimatioClientApi() {
    }

    /** Override one material (by glTF material name) of a client-side entity or block entity. {@code null} clears it. */
    public static void setMaterialOverride(AttachmentTarget owner, String material, @Nullable MaterialOverride override) {
        AnimatedInstance.of(AnimatioApi.holder(owner)).setOverride(material, override);
    }

    /** Override every material that has no material-specific override. {@code null} clears it. */
    public static void setMaterialOverride(AttachmentTarget owner, @Nullable MaterialOverride override) {
        AnimatedInstance.of(AnimatioApi.holder(owner)).setOverrideAll(override);
    }

    public static void clearMaterialOverrides(AttachmentTarget owner) {
        AnimatedInstance.of(AnimatioApi.holder(owner)).clearOverrides();
    }

    /**
     * Register a custom skinning shader ({@code assets/<ns>/shaders/core/<path>.fsh}).
     */
    public static void registerShader(Identifier shader) {
        GpuShaders.register(shader);
    }

    /** True when GPU transform-feedback skinning is currently active. */
    public static boolean isGpuSkinningActive() {
        return dev.denismasterherobrine.animatio.client.render.gl.FeedbackSkinner.isActive();
    }

    /** A loaded model, or {@code null}. */
    public static @Nullable GltfModel model(Identifier id) {
        return ClientModelManager.INSTANCE.get(id);
    }

    /** World position of a bone or socket as of the last rendered frame. */
    public static boolean bonePosition(AttachmentTarget owner, String boneOrSocket, Vector3f out) {
        ControllerHolder holder = AnimatioApi.holder(owner);
        AnimatedInstance instance = AnimatedInstance.getIfPresent(holder);
        return instance != null && instance.bonePosition(holder, boneOrSocket, out, new Matrix4f());
    }

    /**
     * Convert a world-space position into the owner's last rendered model space and apply it as an IK target.
     *
     * @return {@code false} if the owner has no recorded world transform yet (e.g. not rendered on this client)
     */
    public static boolean setIkTargetWorld(AttachmentTarget owner, String chain, float worldX, float worldY, float worldZ) {
        ControllerHolder holder = AnimatioApi.holder(owner);
        AnimatedInstance instance = AnimatedInstance.getIfPresent(holder);
        if (instance == null || !instance.hasWorldTransform()) return false;
        Vector3f local = new Matrix4f(instance.modelToWorld()).invert().transformPosition(new Vector3f(worldX, worldY, worldZ));
        holder.controller().setIkTarget(chain, local.x, local.y, local.z);
        return true;
    }

    // ------------------------------------------------------------------ items

    /** The client-side animation controller of one item stack (its own state, see {@code GltfItemRenderer}). */
    public static AnimationController itemController(net.minecraft.world.item.ItemStack stack) {
        return dev.denismasterherobrine.animatio.client.item.ItemAnimations.state(stack).controller();
    }

    // ------------------------------------------------------------------ players

    private static final Map<UUID, Identifier> LOCAL_PLAYER_MODELS = new ConcurrentHashMap<>();

    /**
     * Show a player with a model on this client only (cosmetics, previews), or {@code null} to undo. A model set by
     * the server ({@code AnimatioApi.setModel}) takes precedence.
     */
    public static void setPlayerModel(UUID player, @Nullable Identifier model) {
        if (model == null) LOCAL_PLAYER_MODELS.remove(player);
        else LOCAL_PLAYER_MODELS.put(player, model);
    }

    public static @Nullable Identifier localPlayerModel(UUID player) {
        return LOCAL_PLAYER_MODELS.isEmpty() ? null : LOCAL_PLAYER_MODELS.get(player);
    }

    // ------------------------------------------------------------------ cameras and lights

    /**
     * Look through a glTF camera of an animated object (the camera node's name; any bone or socket works too) until
     * {@link #stopCameraView()}. Perspective cameras also set the field of view.
     */
    public static void startCameraView(AttachmentTarget owner, String camera) {
        CinematicCamera.start(owner, camera);
    }

    public static void stopCameraView() {
        CinematicCamera.stop();
    }

    public static boolean isCameraViewActive() {
        return CinematicCamera.isActive();
    }

    /**
     * The model's {@code KHR_lights_punctual} lights in world space as of the last rendered frame, e.g. to feed a
     * dynamic-lights mod. Each light also brightens its own model (see {@link ModelLights#level}).
     */
    public static List<ModelLights.WorldLight> lights(AttachmentTarget owner) {
        ControllerHolder holder = AnimatioApi.holder(owner);
        AnimatedInstance instance = AnimatedInstance.getIfPresent(holder);
        GltfModel model = instance != null ? instance.model() : null;
        if (model == null) return List.of();
        List<ModelLights.WorldLight> out = new ArrayList<>();
        ModelLights.forEach(model, instance, holder.controller(), out::add);
        return out;
    }
}
