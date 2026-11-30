package dev.denismasterherobrine.animatio.client.attach;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Built-in {@link BoneAttachment}s for vanilla features on Minecraft 26.3.
 * <p>
 * Orientation: attachments assume the bone's local axes match model space in the rest pose (+Y up, +Z forward).
 * Bones exported with another orientation (Blender bones point +Y along the bone) can be corrected with a socket
 * rotation in the model's JSON definition, or with the offset argument of {@code withAttachment}.
 * <p>
 * Vanilla model parts live in a space that is ours rotated 180 degrees about X (+Y down, +Z backward); vanilla-model
 * attachments apply that rotation first.
 */
public final class Attachments {
    private static @Nullable ArmorModelSet<HumanoidModel<HumanoidRenderState>> armorModels;
    private static @Nullable ModelPart capePart;
    private static @Nullable BlockModelResolver blockModelResolver;
    private static @Nullable EquipmentAssetManager equipmentAssets;

    private Attachments() {
    }

    public static void setResolvers(BlockModelResolver blocks, EquipmentAssetManager equipment) {
        blockModelResolver = blocks;
        equipmentAssets = equipment;
    }

    /** Turn the pose stack from glTF model space into vanilla model-part space. */
    private static void toVanillaModelSpace(PoseStack ps) {
        ps.rotateDegrees(Axis.XP, 180f);
    }

    /** The item in the main or off hand, held like vanilla's (blade pointing forward), for a bone at the hand. */
    public static <T extends LivingEntity> BoneAttachment<T> heldItem(HumanoidArm arm) {
        record HeldState(ItemStackRenderState item, boolean left) {
        }
        return new BoneAttachment<>() {
            @Override
            public @Nullable Object extract(T entity, float partialTick) {
                boolean left = arm == HumanoidArm.LEFT;
                ItemStack stack = arm == entity.getMainArm() ? entity.getMainHandItem() : entity.getOffhandItem();
                if (stack.isEmpty()) return null;
                ItemStackRenderState state = new ItemStackRenderState();
                Minecraft.getInstance().getItemModelResolver().updateForLiving(
                        state, stack,
                        left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                        entity);
                if (state.isEmpty()) return null;
                return new HeldState(state, left);
            }

            @Override
            public void submit(Object state, PoseStack ps, SubmitNodeCollector collector, int light, int overlay) {
                HeldState s = (HeldState) state;
                toVanillaModelSpace(ps);
                ps.translate((s.left ? 1f : -1f) / 16f, 0f, -0.125f);
                ps.rotateDegrees(Axis.XP, -90f);
                ps.rotateDegrees(Axis.YP, 180f);
                s.item.submit(ps, collector, light, OverlayTexture.NO_OVERLAY, 0);
            }
        };
    }

    /** Any item, with a display context (e.g. {@code HEAD} for a pumpkin on the head bone). */
    public static <T> BoneAttachment<T> item(Function<T, ItemStack> stackFn, ItemDisplayContext context) {
        return new BoneAttachment<>() {
            @Override
            public @Nullable Object extract(T owner, float partialTick) {
                ItemStack stack = stackFn.apply(owner);
                if (stack == null || stack.isEmpty()) return null;
                ItemStackRenderState state = new ItemStackRenderState();
                var resolver = Minecraft.getInstance().getItemModelResolver();
                if (owner instanceof LivingEntity living) {
                    resolver.updateForLiving(state, stack, context, living);
                } else {
                    resolver.updateForNonLiving(state, stack, context, owner instanceof Entity e ? e : null);
                }
                return state.isEmpty() ? null : state;
            }

            @Override
            public void submit(Object state, PoseStack ps, SubmitNodeCollector collector, int light, int overlay) {
                ((ItemStackRenderState) state).submit(ps, collector, light, OverlayTexture.NO_OVERLAY, 0);
            }
        };
    }

    /** The item in an equipment slot (for example a non-armour block worn on the head). */
    public static <T extends LivingEntity> BoneAttachment<T> equipped(EquipmentSlot slot, ItemDisplayContext context) {
        return item(e -> e.getItemBySlot(slot), context);
    }

    /** A block, rendered with its model at the bone (centred on X/Z, standing on the bone). */
    public static <T> BoneAttachment<T> block(Function<T, BlockState> stateFn) {
        return new BoneAttachment<>() {
            @Override
            public @Nullable Object extract(T owner, float partialTick) {
                BlockState s = stateFn.apply(owner);
                if (s == null || s.isAir() || blockModelResolver == null) return null;
                BlockModelRenderState state = new BlockModelRenderState();
                blockModelResolver.update(state, s, BlockDisplayContext.create());
                return state.isEmpty() ? null : state;
            }

            @Override
            public void submit(Object state, PoseStack ps, SubmitNodeCollector collector, int light, int overlay) {
                ps.translate(-0.5f, 0f, -0.5f);
                ((BlockModelRenderState) state).submit(ps, collector, light, OverlayTexture.NO_OVERLAY, 0);
            }
        };
    }

    /** Pieces of the vanilla armour model, each placed with its pivot at the bone. */
    public enum ArmorPiece {
        HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG
    }

    /**
     * Render the armour equipped in {@code slot} (dyed layers) as one piece of the vanilla armour model.
     */
    public static <T extends LivingEntity> BoneAttachment<T> armor(EquipmentSlot slot, ArmorPiece piece) {
        record LayerDraw(Identifier texture, int color) {
        }
        record ArmorState(ArmorModelSet<HumanoidModel<HumanoidRenderState>> models, EquipmentSlot slot, ArmorPiece piece,
                          List<LayerDraw> layers) {
        }
        return new BoneAttachment<>() {
            @Override
            public @Nullable Object extract(T entity, float partialTick) {
                if (equipmentAssets == null) return null;
                ItemStack stack = entity.getItemBySlot(slot);
                Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
                if (equippable == null || equippable.slot() != slot) return null;
                Optional<ResourceKey<EquipmentAsset>> assetId = equippable.assetId();
                if (assetId.isEmpty()) return null;

                EquipmentClientInfo.LayerType layerType = slot == EquipmentSlot.LEGS
                        ? EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS
                        : EquipmentClientInfo.LayerType.HUMANOID;
                EquipmentClientInfo info = equipmentAssets.get(assetId.get());
                List<EquipmentClientInfo.Layer> clientLayers = info.getLayers(layerType);
                if (clientLayers.isEmpty()) return null;

                List<LayerDraw> draws = new ArrayList<>(clientLayers.size());
                for (EquipmentClientInfo.Layer layer : clientLayers) {
                    int color = -1;
                    if (layer.dyeable().isPresent()) {
                        int fallback = layer.dyeable().get().colorWhenUndyed().orElse(-1);
                        color = DyedItemColor.getOrDefault(stack, fallback);
                        if (color == 0) continue;
                    }
                    draws.add(new LayerDraw(layer.getTextureLocation(layerType), color));
                }
                if (draws.isEmpty()) return null;
                return new ArmorState(armorModels(), slot, piece, draws);
            }

            @Override
            public void submit(Object state, PoseStack ps, SubmitNodeCollector collector, int light, int overlay) {
                ArmorState s = (ArmorState) state;
                toVanillaModelSpace(ps);
                HumanoidModel<HumanoidRenderState> model = s.models().get(s.slot());
                ModelPart part = switch (s.piece()) {
                    case HEAD -> model.head;
                    case BODY -> model.body;
                    case RIGHT_ARM -> model.rightArm;
                    case LEFT_ARM -> model.leftArm;
                    case RIGHT_LEG -> model.rightLeg;
                    case LEFT_LEG -> model.leftLeg;
                };
                resetPart(part);
                if (s.piece() == ArmorPiece.HEAD) resetPart(model.hat);
                for (LayerDraw draw : s.layers()) {
                    var rt = RenderTypes.armorCutoutNoCull(draw.texture());
                    collector.submitModelPart(part, ps, rt, light, OverlayTexture.NO_OVERLAY, null, draw.color(), 0);
                    if (s.piece() == ArmorPiece.HEAD) {
                        collector.submitModelPart(model.hat, ps, rt, light, OverlayTexture.NO_OVERLAY, null, draw.color(), 0);
                    }
                }
            }
        };
    }

    private static void resetPart(ModelPart part) {
        part.x = 0f;
        part.y = 0f;
        part.z = 0f;
        part.xRot = 0f;
        part.yRot = 0f;
        part.zRot = 0f;
        part.visible = true;
    }

    private static ArmorModelSet<HumanoidModel<HumanoidRenderState>> armorModels() {
        if (armorModels == null) {
            armorModels = ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, Minecraft.getInstance().getEntityModels(), HumanoidModel::new);
        }
        return armorModels;
    }

    /**
     * A cape using the vanilla cape texture layout (64x32), hanging from the bone and swinging back with movement.
     */
    public static <T extends LivingEntity> BoneAttachment<T> cape(Function<T, @Nullable Identifier> texture) {
        record CapeState(Identifier texture, float swing) {
        }
        return new BoneAttachment<>() {
            @Override
            public @Nullable Object extract(T entity, float partialTick) {
                Identifier tex = texture.apply(entity);
                if (tex == null) return null;
                double dx = entity.getX() - entity.xo, dz = entity.getZ() - entity.zo;
                float bodyYaw = (float) Math.toRadians(entity.yBodyRot);
                double forward = -dx * Math.sin(bodyYaw) + dz * Math.cos(bodyYaw);
                float swing = (float) Math.max(0, Math.min(60, forward * 20 * 25)) + 6f;
                return new CapeState(tex, swing);
            }

            @Override
            public void submit(Object state, PoseStack ps, SubmitNodeCollector collector, int light, int overlay) {
                CapeState s = (CapeState) state;
                ps.translate(0f, 0f, -0.15f);
                ps.rotateDegrees(Axis.XP, s.swing());
                toVanillaModelSpace(ps);
                collector.submitModelPart(capePart(), ps, RenderTypes.entitySolid(s.texture()), light, overlay, null);
            }
        };
    }

    private static ModelPart capePart() {
        if (capePart == null) {
            MeshDefinition mesh = new MeshDefinition();
            mesh.getRoot().addOrReplaceChild("cape", CubeListBuilder.create().texOffs(0, 0).addBox(-5f, 0f, -1f, 10f, 16f, 1f), PartPose.ZERO);
            capePart = LayerDefinition.create(mesh, 64, 32).bakeRoot().getChild("cape");
        }
        return capePart;
    }
}
