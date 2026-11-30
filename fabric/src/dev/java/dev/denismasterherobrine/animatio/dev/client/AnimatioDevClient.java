package dev.denismasterherobrine.animatio.dev.client;

import dev.denismasterherobrine.animatio.api.material.MaterialOverride;
import dev.denismasterherobrine.animatio.client.attach.Attachments;
import dev.denismasterherobrine.animatio.client.blockentity.GltfBlockEntityRenderer;
import dev.denismasterherobrine.animatio.client.entity.GltfEntityRenderer;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.client.render.gpu.GpuShaders;
import dev.denismasterherobrine.animatio.dev.AnimatioDev;
import dev.denismasterherobrine.animatio.dev.MonkeEntity;
import dev.denismasterherobrine.animatio.dev.RobotEntity;
import dev.denismasterherobrine.animatio.dev.RobotStatueBlockEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;

public final class AnimatioDevClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(AnimatioDev.ROBOT, ctx -> new GltfEntityRenderer<RobotEntity>(ctx) {
                    @Override
                    protected void beforeRender(RobotEntity robot, AnimatedInstance instance, float partialTick) {
                        // Custom shader demo: dissolve the body while the death clip plays
                        if (robot.deathTime > 0) {
                            float progress = Math.min(1f, (robot.deathTime + partialTick) / 20f);
                            instance.setOverride("body", MaterialOverride.none().withShader(GpuShaders.DISSOLVE)
                                    .withParams(progress * progress, 0.3f, 0.9f, 1f));
                        }
                    }
                }
                .deathFlip(false)
                .withAttachment("right_hand", Attachments.heldItem(HumanoidArm.RIGHT))
                .withAttachment("left_hand", Attachments.heldItem(HumanoidArm.LEFT))
                .withAttachment("head", Attachments.armor(EquipmentSlot.HEAD, Attachments.ArmorPiece.HEAD)));

        EntityRendererRegistry.register(AnimatioDev.MONKE, ctx -> new GltfEntityRenderer<MonkeEntity>(ctx)
                .deathFlip(false)
                .withAttachment("right_hand", Attachments.heldItem(HumanoidArm.RIGHT))
                .withAttachment("left_hand", Attachments.heldItem(HumanoidArm.LEFT)));

        BlockEntityRendererRegistry.register(AnimatioDev.STATUE_BE, GltfBlockEntityRenderer<RobotStatueBlockEntity>::new);
    }
}
