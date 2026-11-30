package dev.denismasterherobrine.animatio.client;

import dev.denismasterherobrine.animatio.Animatio;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerImpl;
import dev.denismasterherobrine.animatio.client.model.ClientModelManager;
import dev.denismasterherobrine.animatio.client.override.EntityOverrides;
import dev.denismasterherobrine.animatio.client.render.ClientClock;
import dev.denismasterherobrine.animatio.client.render.FramePipeline;
import dev.denismasterherobrine.animatio.client.render.PoseScheduler;
import dev.denismasterherobrine.animatio.client.render.gl.FeedbackSkinner;
import dev.denismasterherobrine.animatio.client.render.gpu.GpuShaders;
import dev.denismasterherobrine.animatio.common.ClientBridge;
import dev.denismasterherobrine.animatio.common.ControllerTicker;
import dev.denismasterherobrine.animatio.net.AnimatioNetwork;
import dev.denismasterherobrine.animatio.net.CameraViewPayload;
import dev.denismasterherobrine.animatio.net.ControllerSyncPayload;
import dev.denismasterherobrine.animatio.net.EntityModelPayload;
import dev.denismasterherobrine.animatio.net.ItemAnimationPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.FeatureRendererRegistry;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

/**
 * Client entry point.
 */
public final class AnimatioClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientBridge.Holder.set(new ClientBridgeImpl());
        AnimatioClientConfig.load();
        FeatureRendererRegistry.register(FeedbackSkinner.FEATURE_TYPE, FeedbackSkinner.Feature::new);

        var clientResources = ResourceLoader.get(PackType.CLIENT_RESOURCES);
        clientResources.registerReloadListener(
                Identifier.fromNamespaceAndPath(Animatio.MODID, "client_models"),
                ClientModelManager.INSTANCE);
        clientResources.registerReloadListener(
                Identifier.fromNamespaceAndPath(Animatio.MODID, "entity_overrides"),
                EntityOverrides.INSTANCE);
        clientResources.registerReloadListener(
                Identifier.fromNamespaceAndPath(Animatio.MODID, "gpu_shaders"),
                (ResourceManagerReloadListener) rm -> GpuShaders.invalidateAll());

        ClientPlayNetworking.registerGlobalReceiver(ControllerSyncPayload.TYPE, (payload, ctx) ->
                AnimatioNetwork.applyControllerSync(ctx.player().level(), payload));
        ClientPlayNetworking.registerGlobalReceiver(EntityModelPayload.TYPE, (payload, ctx) ->
                AnimatioNetwork.applyEntityModel(ctx.player().level(), payload));
        ClientPlayNetworking.registerGlobalReceiver(CameraViewPayload.TYPE, (payload, ctx) -> {
            ClientBridge bridge = ClientBridge.Holder.get();
            if (bridge != null) bridge.cameraView(ctx.player().level().getEntity(payload.entityId()), payload.camera());
        });
        ClientPlayNetworking.registerGlobalReceiver(ItemAnimationPayload.TYPE, (payload, ctx) -> {
            ClientBridge bridge = ClientBridge.Holder.get();
            if (bridge != null) bridge.handleItemCommand(payload.id(), payload.time(), payload.command());
        });

        ClientTickEvents.START_CLIENT_TICK.register(mc -> ClientClock.beginTick());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> ControllerTicker.tickClient());

        FramePipeline.register();

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            FramePipeline.release();
            ControllerTicker.clearClient();
            dev.denismasterherobrine.animatio.client.item.ItemAnimations.clear();
            dev.denismasterherobrine.animatio.client.camera.CinematicCamera.stop();
        });

        // render-thread controller calls wait for background pose evaluation first
        ControllerImpl.setConcurrencyGuard(PoseScheduler::awaitPending);
    }
}
