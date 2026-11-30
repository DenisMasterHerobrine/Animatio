package dev.denismasterherobrine.animatio.mixin.client;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.denismasterherobrine.animatio.client.camera.CinematicCamera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hides first-person hands while looking through a cinematic camera. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void animatio$hideHandDuringCutscene(CameraRenderState camera, PlayerRenderState player, GpuTextureView target, CallbackInfo ci) {
        if (CinematicCamera.isActive()) ci.cancel();
    }
}
