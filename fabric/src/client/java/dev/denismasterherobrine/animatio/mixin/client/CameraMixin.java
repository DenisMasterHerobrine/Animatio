package dev.denismasterherobrine.animatio.mixin.client;

import dev.denismasterherobrine.animatio.client.camera.CinematicCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets a glTF camera drive the view, including roll and perspective FOV ({@link CinematicCamera}).
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    @Final
    private static Vector3fc FORWARDS;
    @Shadow
    @Final
    private static Vector3fc UP;
    @Shadow
    @Final
    private static Vector3fc LEFT;

    @Shadow
    private boolean detached;
    @Shadow
    private float xRot;
    @Shadow
    private float yRot;
    @Shadow
    @Final
    private Quaternionf rotation;
    @Shadow
    @Final
    private Vector3f forwards;
    @Shadow
    @Final
    private Vector3f up;
    @Shadow
    @Final
    private Vector3f left;
    @Shadow
    private int matrixPropertiesDirty;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    public abstract float getCameraEntityPartialTicks(DeltaTracker deltaTracker);

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void animatio$cinematicCamera(DeltaTracker deltaTracker, CallbackInfo ci) {
        double[] pose = CinematicCamera.pose(getCameraEntityPartialTicks(deltaTracker));
        if (pose == null) return;
        this.detached = true;
        this.yRot = (float) pose[3];
        this.xRot = (float) pose[4];
        float roll = (float) pose[5];
        this.rotation.rotationYXZ(
                (float) Math.PI - this.yRot * Mth.DEG_TO_RAD,
                -this.xRot * Mth.DEG_TO_RAD,
                -roll * Mth.DEG_TO_RAD);
        FORWARDS.rotate(this.rotation, this.forwards);
        UP.rotate(this.rotation, this.up);
        LEFT.rotate(this.rotation, this.left);
        this.matrixPropertiesDirty |= 3;
        setPosition(new Vec3(pose[0], pose[1], pose[2]));
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void animatio$cinematicFov(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (!CinematicCamera.isActive()) return;
        float customFov = CinematicCamera.fov();
        if (!Float.isNaN(customFov)) cir.setReturnValue(customFov);
    }
}
