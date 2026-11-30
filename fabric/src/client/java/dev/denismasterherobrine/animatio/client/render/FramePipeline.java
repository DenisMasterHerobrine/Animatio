package dev.denismasterherobrine.animatio.client.render;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.state.level.CameraRenderState;

/**
 * Per-frame orchestration via Fabric's 26.3 level render events:
 * <ol>
 *     <li>{@code START_MAIN}: start background pose evaluation while terrain prepares;</li>
 *     <li>{@code AFTER_OPAQUE_TERRAIN}: join pose evaluation before entities/features execute;</li>
 *     <li>{@code END_MAIN}: safety join after main level rendering.</li>
 * </ol>
 */
public final class FramePipeline {
    private FramePipeline() {
    }

    public static void register() {
        LevelRenderEvents.START_MAIN.register(ctx -> {
            ClientClock.beginFrame(ctx.levelState().worldPartialTicks);
            CameraRenderState cam = ctx.levelState().cameraRenderState;
            if (cam.initialized && cam.cullFrustum != null && cam.pos != null) {
                PoseScheduler.startFrame(cam.cullFrustum, cam.pos, ctx.levelState().worldPartialTicks);
            }
        });
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(ctx -> PoseScheduler.awaitPending());
        LevelRenderEvents.END_MAIN.register(ctx -> PoseScheduler.awaitPending());
    }

    /** Free state (world unload). Render thread. */
    public static void release() {
        PoseScheduler.clear();
    }
}
