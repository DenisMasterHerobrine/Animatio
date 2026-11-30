package dev.denismasterherobrine.animatio.client.render.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skinning shader pipelines built on MC 26.3 {@code renderpearl} ({@link RenderPipeline}, GLSL 330,
 * cross-compiled for OpenGL and Vulkan).
 */
public final class GpuShaders {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    public static final Identifier DEFAULT = Identifier.fromNamespaceAndPath("animatio", "skinned");
    public static final Identifier DISSOLVE = Identifier.fromNamespaceAndPath("animatio", "dissolve");

    /** Vertex layout shared by GPU-skinned pipelines. */
    public static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .addAttribute("UV2", GpuFormat.RG16_SINT)
            .addAttribute("Normal", GpuFormat.RGBA8_SNORM)
            .addAttribute("Joints", GpuFormat.RGBA16_UINT)
            .addAttribute("Weights", GpuFormat.RGBA32_FLOAT)
            .build();

    public static final BindGroupLayout BONES_LAYOUT = BindGroupLayout.builder()
            .withUniform("AnimatioBones", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
            .build();

    public static final BindGroupLayout MATERIAL_LAYOUT = BindGroupLayout.builder()
            .withUniform("AnimatioMaterial", UniformType.UNIFORM_BUFFER)
            .build();

    public static final RenderPipeline SKINNED_PIPELINE = baseBuilder("pipeline/skinned", "core/skinned", "core/skinned").build();
    public static final RenderPipeline DISSOLVE_PIPELINE = baseBuilder("pipeline/dissolve", "core/skinned", "core/dissolve")
            .withBindGroupLayout(MATERIAL_LAYOUT)
            .build();

    private static final Map<Identifier, RenderPipeline> PIPELINES = new ConcurrentHashMap<>();
    private static final Map<Identifier, CompiledRenderPipeline> COMPILED = new ConcurrentHashMap<>();
    private static final Set<Identifier> WARNED = ConcurrentHashMap.newKeySet();

    static {
        PIPELINES.put(DEFAULT, SKINNED_PIPELINE);
        PIPELINES.put(DISSOLVE, DISSOLVE_PIPELINE);
    }

    private GpuShaders() {
    }

    private static RenderPipeline.Builder baseBuilder(String name, String vertex, String fragment) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("animatio", name))
                .withVertexShader(Identifier.fromNamespaceAndPath("animatio", vertex))
                .withFragmentShader(Identifier.fromNamespaceAndPath("animatio", fragment))
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.LIGHTING)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER1)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                .withBindGroupLayout(BONES_LAYOUT);
    }

    /** Register a custom skinning shader pipeline. Call during client initialization. */
    public static void register(Identifier id, RenderPipeline pipeline) {
        PIPELINES.put(id, pipeline);
    }

    public static void register(Identifier fragmentShader) {
        register(fragmentShader, baseBuilder("pipeline/" + fragmentShader.getNamespace() + "/" + fragmentShader.getPath(),
                "animatio:core/skinned", fragmentShader.withPrefix("core/").toString()).build());
    }

    private static RenderPipeline.Builder baseBuilder(String name, String vertex, Identifier fragment) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("animatio", name))
                .withVertexShader(Identifier.fromNamespaceAndPath("animatio", "core/skinned"))
                .withFragmentShader(fragment)
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.LIGHTING)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER1)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                .withBindGroupLayout(BONES_LAYOUT);
    }

    /** Compile all registered skinning pipelines for the current {@link GpuDevice} (render thread). */
    public static void compileAll() {
        invalidateAll();
        GpuDevice device = RenderSystem.getDevice();
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        Map<Identifier, ShaderSource.CachedIncludeSource> includes = ShaderManager.listAllIncludes(rm);
        try (ShaderSource source = new ShaderSource() {
            @Override
            public String getShader(Identifier id, ShaderType type) {
                String ext = type == ShaderType.VERTEX ? ".vsh" : ".fsh";
                Identifier full = id.withPath("shaders/" + id.getPath() + ext);
                try (InputStream in = rm.open(full)) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new RuntimeException("Missing shader " + full, e);
                }
            }

            @Override
            public CachedIncludeSource getInclude(Identifier id) {
                return includes.get(id);
            }

            @Override
            public void close() {
            }
        }) {
            for (Map.Entry<Identifier, RenderPipeline> entry : PIPELINES.entrySet()) {
                try {
                    CompiledRenderPipeline compiled = device.compilePipeline(entry.getValue(), source, Util.backgroundExecutor())
                            .join().finishCompile();
                    COMPILED.put(entry.getKey(), compiled);
                } catch (Exception e) {
                    LOGGER.error("Failed to compile skinning pipeline {}", entry.getKey(), e);
                }
            }
        }
    }

    public static void invalidateAll() {
        for (CompiledRenderPipeline compiled : COMPILED.values()) {
            compiled.close();
        }
        COMPILED.clear();
        WARNED.clear();
    }

    public static @Nullable CompiledRenderPipeline compiled(@Nullable Identifier id) {
        if (id == null) return COMPILED.get(DEFAULT);
        CompiledRenderPipeline c = COMPILED.get(id);
        if (c != null) return c;
        if (WARNED.add(id)) LOGGER.warn("Skinning pipeline {} is not compiled; falling back to default", id);
        return COMPILED.get(DEFAULT);
    }

    public static boolean isDefaultCompiled() {
        return COMPILED.containsKey(DEFAULT);
    }
}
