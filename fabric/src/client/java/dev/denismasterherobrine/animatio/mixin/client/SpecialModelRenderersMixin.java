package dev.denismasterherobrine.animatio.mixin.client;

import com.mojang.serialization.MapCodec;
import dev.denismasterherobrine.animatio.client.item.GltfItemRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Registers the {@code animatio:gltf} special item renderer in Minecraft 26.3's item definition mapper. */
@Mixin(SpecialModelRenderers.class)
public abstract class SpecialModelRenderersMixin {
    @Shadow
    @Final
    private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends SpecialModelRenderer.Unbaked<?>>> ID_MAPPER;

    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void animatio$registerGltfItemRenderer(CallbackInfo ci) {
        ID_MAPPER.put(Identifier.fromNamespaceAndPath("animatio", "gltf"), GltfItemRenderer.Unbaked.MAP_CODEC);
    }
}
