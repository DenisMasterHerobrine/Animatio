package dev.denismasterherobrine.animatio.client.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.client.attach.AttachmentPoint;
import dev.denismasterherobrine.animatio.client.attach.BoneAttachment;
import dev.denismasterherobrine.animatio.client.model.ClientModelManager;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.client.render.ClientClock;
import dev.denismasterherobrine.animatio.client.render.ModelLights;
import dev.denismasterherobrine.animatio.client.render.ModelRenderer;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders a block entity with its glTF model and animation controller on Minecraft 26.3.
 */
public class GltfBlockEntityRenderer<T extends BlockEntity> implements BlockEntityRenderer<T, GltfBlockEntityRenderState> {
    private final @Nullable Identifier fixedModel;
    private final List<AttachmentPoint<T>> attachments = new ArrayList<>();

    public GltfBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this(context, null);
    }

    public GltfBlockEntityRenderer(BlockEntityRendererProvider.Context context, @Nullable Identifier model) {
        this.fixedModel = model;
    }

    public GltfBlockEntityRenderer<T> withAttachment(String boneOrSocket, BoneAttachment<? super T> attachment) {
        return withAttachment(boneOrSocket, new Matrix4f(), attachment);
    }

    public GltfBlockEntityRenderer<T> withAttachment(String boneOrSocket, Matrix4fc offset, BoneAttachment<? super T> attachment) {
        attachments.add(new AttachmentPoint<>(boneOrSocket, new Matrix4f(offset), attachment));
        return this;
    }

    @Override
    public GltfBlockEntityRenderState createRenderState() {
        return new GltfBlockEntityRenderState();
    }

    protected @Nullable GltfModel model(T blockEntity, ControllerHolder holder) {
        if (fixedModel != null) return ClientModelManager.INSTANCE.get(fixedModel);
        holder.refreshBinding();
        return ClientModelManager.INSTANCE.get(holder.model());
    }

    @Override
    public void extractRenderState(T blockEntity, GltfBlockEntityRenderState state, float partialTick, Vec3 cameraPos,
                                   @Nullable ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderState.extractBase(blockEntity, state, breakProgress);
        state.model = null;
        state.holder = null;
        state.instance = null;
        state.attachments.clear();
        if (blockEntity.getLevel() == null) return;

        ControllerHolder holder = AnimatioApi.holder(blockEntity);
        GltfModel model = model(blockEntity, holder);
        if (model == null) return;

        AnimatedInstance instance = AnimatedInstance.of(holder);
        BlockPos pos = blockEntity.getBlockPos();
        double distance = Math.sqrt(cameraPos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        instance.prepare(holder, model, ClientClock.time(blockEntity.getLevel(), partialTick), distance);

        computeRoot(blockEntity, model, state.root);
        instance.setWorldTransform(pos.getX(), pos.getY(), pos.getZ(), state.root);
        state.holder = holder;
        state.model = model;
        state.instance = instance;
        state.lit = ModelLights.light(model, instance, state.lightCoords);
        if (!attachments.isEmpty()) {
            AttachmentPoint.extractAll(attachments, blockEntity, partialTick, state.attachments);
        }
    }

    @Override
    public void submit(GltfBlockEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.model == null || state.instance == null || state.holder == null) return;
        poseStack.pushPose();
        poseStack.mulPose(state.root);
        ModelRenderer.submit(state.model, state.instance, poseStack, collector, state.lit, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF,
                ModelRenderer.Context.BLOCK_ENTITY);
        if (!state.attachments.isEmpty()) {
            AttachmentPoint.submitAll(state.attachments, state.holder.controller(), poseStack, collector, state.lit, OverlayTexture.NO_OVERLAY);
        }
        poseStack.popPose();
    }

    /** Block-relative transform: bottom centre, facing rotation, then the model's root transform. */
    protected void computeRoot(T blockEntity, GltfModel model, Matrix4f out) {
        out.identity().translate(0.5f, 0f, 0.5f);
        Direction facing = facing(blockEntity.getBlockState());
        if (facing != null) out.rotateY((float) Math.toRadians(-facing.toYRot()));
        out.mul(model.rootTransform());
    }

    private static @Nullable Direction facing(BlockState state) {
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        if (state.hasProperty(BlockStateProperties.FACING)) {
            Direction d = state.getValue(BlockStateProperties.FACING);
            return d.getAxis().isHorizontal() ? d : null;
        }
        return null;
    }
}
