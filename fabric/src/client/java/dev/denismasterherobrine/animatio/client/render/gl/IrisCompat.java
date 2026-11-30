package dev.denismasterherobrine.animatio.client.render.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Locale;

/**
 * Detects Iris shader packs through Iris' public API (without a compile-time dependency) and verifies whether
 * the active {@code renderpearl} backend is OpenGL.
 */
public final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    private static final Object API;
    private static final MethodHandle IN_USE;
    private static final MethodHandle SHADOW_PASS;
    private static final Object CAPTURED;
    private static final MethodHandle ENTITY_ID, BLOCK_ENTITY_ID, ITEM_ID;

    static {
        Object api = null;
        MethodHandle inUse = null, shadow = null;
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            api = lookup.findStatic(c, "getInstance", MethodType.methodType(c)).invoke();
            inUse = lookup.findVirtual(c, "isShaderPackInUse", MethodType.methodType(boolean.class));
            shadow = lookup.findVirtual(c, "isRenderingShadowPass", MethodType.methodType(boolean.class));
            LOGGER.info("Iris API found: OpenGL transform-feedback skinning will be used when a shader pack is active");
        } catch (ClassNotFoundException e) {
            // Iris not installed
        } catch (Throwable t) {
            LOGGER.warn("Iris is installed but its API could not be used; assuming no shader pack", t);
            api = null;
        }
        API = api;
        IN_USE = inUse;
        SHADOW_PASS = shadow;

        Object captured = null;
        MethodHandle entity = null, blockEntity = null, item = null;
        if (api != null) {
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
                captured = c.getField("INSTANCE").get(null);
                MethodType getter = MethodType.methodType(int.class);
                entity = lookup.findVirtual(c, "getCurrentRenderedEntity", getter);
                blockEntity = lookup.findVirtual(c, "getCurrentRenderedBlockEntity", getter);
                item = lookup.findVirtual(c, "getCurrentRenderedItem", getter);
            } catch (Throwable t) {
                LOGGER.warn("Iris' render state could not be read; TF-skinned models report entity id 0 to shader packs", t);
                captured = null;
            }
        }
        CAPTURED = captured;
        ENTITY_ID = entity;
        BLOCK_ENTITY_ID = blockEntity;
        ITEM_ID = item;
    }

    private IrisCompat() {
    }

    public static boolean isPresent() {
        return API != null;
    }

    public static boolean isOpenGlBackend() {
        String backend = RenderSystem.getDevice().getDeviceInfo().backendName();
        return backend != null && backend.toLowerCase(Locale.ROOT).contains("opengl");
    }

    public static boolean isShaderPackInUse() {
        if (API == null) return false;
        try {
            return (boolean) IN_USE.invoke(API);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isRenderingShadowPass() {
        if (API == null) return false;
        try {
            return (boolean) SHADOW_PASS.invoke(API);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Reads Iris' current entity, block entity, and item IDs into {@code out[0..2]}. Zeros without Iris.
     */
    public static void currentRenderIds(int[] out) {
        if (CAPTURED == null) {
            out[0] = out[1] = out[2] = 0;
            return;
        }
        try {
            out[0] = (int) ENTITY_ID.invoke(CAPTURED);
            out[1] = (int) BLOCK_ENTITY_ID.invoke(CAPTURED);
            out[2] = (int) ITEM_ID.invoke(CAPTURED);
        } catch (Throwable t) {
            out[0] = out[1] = out[2] = 0;
        }
    }
}
