package dev.denismasterherobrine.animatio.client.entity;

import dev.denismasterherobrine.animatio.client.attach.AttachmentPoint;
import dev.denismasterherobrine.animatio.client.model.GltfModel;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;

/** Render state for {@link GltfEntityRenderer} and {@link dev.denismasterherobrine.animatio.client.player.GltfPlayerRenderer}. */
public class GltfEntityRenderState extends EntityRenderState {
    public @Nullable ControllerHolder holder;
    public @Nullable GltfModel model;
    public @Nullable AnimatedInstance instance;
    public final Matrix4f root = new Matrix4f();
    public int tint = 0xFFFFFFFF;
    public int overlay;
    public int lit;
    public boolean renderModel;
    public final List<AttachmentPoint.Extracted> attachments = AttachmentPoint.newExtractedList();
}
