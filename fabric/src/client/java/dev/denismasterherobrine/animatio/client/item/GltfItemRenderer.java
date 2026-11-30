package dev.denismasterherobrine.animatio.client.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerImpl;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.api.playable.Playable;
import dev.denismasterherobrine.animatio.client.model.ClientModelManager;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.client.render.ModelLights;
import dev.denismasterherobrine.animatio.client.render.ModelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3fc;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Renders an item with a glTF model via MC 26.3 {@link SpecialModelRenderer}.
 */
public class GltfItemRenderer implements SpecialModelRenderer<GltfItemRenderer.Prepared> {
    public record Prepared(GltfModel model, AnimatedInstance instance, Matrix4f root) {
    }

    private final Identifier modelId;
    private final ItemAnimations.State shared = new ItemAnimations.State();
    private final @Nullable Playable ambient;
    private boolean fitToBlock = true;
    private boolean sharedState;

    /** @param ambient played (looping if the clip loops) when a stack is first rendered, or {@code null} */
    public GltfItemRenderer(Identifier model, @Nullable Playable ambient) {
        this.modelId = model;
        this.ambient = ambient;
    }

    /** Scale the model to fit a one-block cube (default on). */
    public GltfItemRenderer fitToBlock(boolean fit) {
        this.fitToBlock = fit;
        return this;
    }

    /** One animation state for all stacks of the item instead of one per stack. */
    public GltfItemRenderer sharedState(boolean shared) {
        this.sharedState = shared;
        return this;
    }

    /** The animation controller of one stack (client side). */
    public AnimationController controller(ItemStack stack) {
        return sharedState ? shared.controller() : ItemAnimations.state(stack).controller();
    }

    /** The controller shared by every stack when {@link #sharedState(boolean)} is on. */
    public AnimationController controller() {
        return shared.controller();
    }

    @Override
    public @Nullable Prepared extractArgument(ItemStack stack) {
        GltfModel model = ClientModelManager.INSTANCE.get(modelId);
        if (model == null) return null;
        ItemAnimations.State state = sharedState ? shared : ItemAnimations.state(stack);
        ControllerImpl controller = state.controller;
        if (state.boundModel != model) {
            state.boundModel = model;
            controller.bind(ClientModelManager.INSTANCE.animationSet(modelId));
        }
        double now = ItemAnimations.now();
        controller.update(now);
        if (!state.ambientStarted && ambient != null) {
            state.ambientStarted = true;
            controller.play(ambient);
        }
        AnimatedInstance instance = state.instance;
        instance.prepare(controller, model, now, 0);

        Matrix4f root = new Matrix4f().translate(0.5f, 0f, 0.5f);
        if (fitToBlock) {
            float[] c = model.cullCylinder();
            float size = Math.max(c[1] - Math.min(0f, c[0]), c[2] * 2f);
            if (size > 1f) root.scale(1f / size);
        }
        root.mul(model.rootTransform());
        return new Prepared(model, instance, root);
    }

    @Override
    public void submit(@Nullable Prepared prepared, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay,
                       boolean hasFoil, int outlineColor) {
        if (prepared == null) return;
        poseStack.pushPose();
        poseStack.mulPose(prepared.root());
        ModelRenderer.submit(prepared.model(), prepared.instance(), poseStack, collector,
                ModelLights.light(prepared.model(), prepared.instance(), light), overlay, 0xFFFFFFFF,
                ModelRenderer.Context.OTHER);
        poseStack.popPose();
    }

    @Override
    public void getExtents(Consumer<Vector3fc> output) {
        GltfModel model = ClientModelManager.INSTANCE.get(modelId);
        if (model == null) return;
        float[] b = model.bounds();
        output.accept(new org.joml.Vector3f(b[0], b[1], b[2]));
        output.accept(new org.joml.Vector3f(b[3], b[4], b[5]));
    }

    /** Unbaked item model entry registered under {@code animatio:gltf} in item model definitions. */
    public record Unbaked(Identifier model, Optional<String> ambient, boolean loop, boolean fitToBlock, boolean sharedState)
            implements SpecialModelRenderer.Unbaked<Prepared> {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Identifier.CODEC.fieldOf("model").forGetter(Unbaked::model),
                Codec.STRING.optionalFieldOf("ambient").forGetter(Unbaked::ambient),
                Codec.BOOL.optionalFieldOf("loop", true).forGetter(Unbaked::loop),
                Codec.BOOL.optionalFieldOf("fit_to_block", true).forGetter(Unbaked::fitToBlock),
                Codec.BOOL.optionalFieldOf("shared_state", false).forGetter(Unbaked::sharedState)
        ).apply(i, Unbaked::new));

        @Override
        public SpecialModelRenderer<Prepared> bake(BakingContext context) {
            Playable playable = ambient.map(name -> loop ? AnimationRef.of(name).looping() : AnimationRef.of(name)).orElse(null);
            return new GltfItemRenderer(model, playable).fitToBlock(fitToBlock).sharedState(sharedState);
        }

        @Override
        public MapCodec<? extends SpecialModelRenderer.Unbaked<Prepared>> type() {
            return MAP_CODEC;
        }
    }
}
