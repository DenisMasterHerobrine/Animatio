package dev.denismasterherobrine.animatio.mixin.client;

import dev.denismasterherobrine.animatio.client.attach.Attachments;
import dev.denismasterherobrine.animatio.client.override.EntityOverrides;
import dev.denismasterherobrine.animatio.common.AnimatioAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.palette.PalettedTextureManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Swaps in glTF renderers for players with a model, entities with a runtime model, and entity types overridden by
 * resource packs, on both extraction ({@code getRenderer(Entity)}) and submission ({@code getRenderer(EntityRenderState)}).
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    @Shadow
    private Map<EntityType<?>, EntityRenderer<?, ?>> renderers;
    @Shadow
    @Final
    private BlockModelResolver blockModelResolver;
    @Shadow
    @Final
    private ItemModelResolver itemModelResolver;
    @Shadow
    @Final
    private MapRenderer mapRenderer;
    @Shadow
    @Final
    private AtlasManager atlasManager;
    @Shadow
    @Final
    private Font font;
    @Shadow
    @Final
    private Supplier<EntityModelSet> entityModels;
    @Shadow
    @Final
    private EquipmentAssetManager equipmentAssets;
    @Shadow
    @Final
    private PlayerSkinRenderCache playerSkinRenderCache;
    @Shadow
    @Final
    private PalettedTextureManager palettedTextures;

    @Inject(method = "getRenderer(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
            at = @At("HEAD"), cancellable = true)
    private <T extends Entity> void animatio$overrideRenderer(T entity, CallbackInfoReturnable<EntityRenderer<? super T, ?>> cir) {
        if (EntityOverrides.INSTANCE.isEmpty() && !(entity instanceof AbstractClientPlayer)
                && !entity.hasAttached(AnimatioAttachments.ENTITY_MODEL)) {
            return;
        }
        EntityRenderer<? super T, ?> renderer = (EntityRenderer<? super T, ?>) EntityOverrides.INSTANCE.renderer(
                entity,
                this::animatio$createContext,
                renderers.get(entity.getType()));
        if (renderer != null) cir.setReturnValue(renderer);
    }

    @Inject(method = "getRenderer(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
            at = @At("HEAD"), cancellable = true)
    private <S extends EntityRenderState> void animatio$overrideRendererForState(S state,
                                                                               CallbackInfoReturnable<EntityRenderer<?, ? super S>> cir) {
        @SuppressWarnings("unchecked")
        EntityRenderer<?, ? super S> renderer = (EntityRenderer<?, ? super S>) EntityOverrides.INSTANCE.rendererForState(state);
        if (renderer != null) cir.setReturnValue(renderer);
    }

    private EntityRendererProvider.Context animatio$createContext() {
        Attachments.setResolvers(blockModelResolver, equipmentAssets);
        return new EntityRendererProvider.Context(
                (EntityRenderDispatcher) (Object) this,
                blockModelResolver,
                itemModelResolver,
                mapRenderer,
                Minecraft.getInstance().getResourceManager(),
                entityModels.get(),
                equipmentAssets,
                atlasManager,
                font,
                playerSkinRenderCache,
                palettedTextures);
    }
}
