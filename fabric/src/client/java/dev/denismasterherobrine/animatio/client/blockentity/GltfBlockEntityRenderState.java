package dev.denismasterherobrine.animatio.client.blockentity;

import dev.denismasterherobrine.animatio.client.attach.AttachmentPoint;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;

/** Render state for {@link GltfBlockEntityRenderer}. */
public class GltfBlockEntityRenderState extends BlockEntityRenderState {
    public @Nullable ControllerHolder holder;
    public @Nullable GltfModel model;
    public @Nullable AnimatedInstance instance;
    public final Matrix4f root = new Matrix4f();
    public int lit;
    public final List<AttachmentPoint.Extracted> attachments = AttachmentPoint.newExtractedList();
}
