package dev.denismasterherobrine.animatio.client.player;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.client.entity.GltfEntityRenderState;
import dev.denismasterherobrine.animatio.client.entity.GltfEntityRenderer;
import dev.denismasterherobrine.animatio.client.model.ClientModelManager;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

/**
 * Draws a player with a glTF model via {@link AvatarRenderer}, keeping first-person arms and name tags working.
 */
public class GltfPlayerRenderer extends AvatarRenderer<AbstractClientPlayer> {
    public static final RenderStateDataKey<GltfEntityRenderState> GLTF_STATE = RenderStateDataKey.create(() -> "animatio:player_state");
    private final GltfEntityRenderer<AbstractClientPlayer> body;

    public GltfPlayerRenderer(EntityRendererProvider.Context context, boolean slim) {
        super(context, slim);
        this.body = new GltfEntityRenderer<>(context);
        this.body.deathFlip(true);
    }

    /** The glTF part of this renderer: add attachments here. */
    public GltfEntityRenderer<AbstractClientPlayer> body() {
        return body;
    }

    private static boolean hasModel(AbstractClientPlayer player) {
        ControllerHolder holder = AnimatioApi.holder(player);
        holder.refreshBinding();
        return ClientModelManager.INSTANCE.get(holder.model()) != null;
    }

    @Override
    public void extractRenderState(AbstractClientPlayer player, AvatarRenderState state, float partialTick) {
        super.extractRenderState(player, state, partialTick);
        if (!hasModel(player)) {
            state.setData(GLTF_STATE, null);
            return;
        }
        GltfEntityRenderState gltfState = state.getData(GLTF_STATE);
        if (gltfState == null) {
            gltfState = new GltfEntityRenderState();
            state.setData(GLTF_STATE, gltfState);
        }
        gltfState.lightCoords = state.lightCoords;
        gltfState.outlineColor = state.outlineColor;
        if (body.extractModelState(player, gltfState, partialTick)) {
            state.shadowRadius = gltfState.shadowRadius;
        }
    }

    @Override
    public void submit(AvatarRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        GltfEntityRenderState gltfState = state.getData(GLTF_STATE);
        if (gltfState == null || gltfState.model == null) {
            super.submit(state, poseStack, collector, camera);
            return;
        }
        GltfEntityRenderer.submitModelState(gltfState, poseStack, collector);
        submitNameDisplay(state, poseStack, collector, camera);
    }

    /** No vanilla crouch offset: the model's crouch clip lowers it. */
    @Override
    public Vec3 getRenderOffset(AvatarRenderState state) {
        GltfEntityRenderState gltfState = state.getData(GLTF_STATE);
        return gltfState != null && gltfState.model != null ? Vec3.ZERO : super.getRenderOffset(state);
    }

    @Override
    public boolean shouldRender(AbstractClientPlayer player, Frustum frustum, double camX, double camY, double camZ, float partialTick) {
        return hasModel(player)
                ? body.shouldRender(player, frustum, camX, camY, camZ, partialTick)
                : super.shouldRender(player, frustum, camX, camY, camZ, partialTick);
    }
}
