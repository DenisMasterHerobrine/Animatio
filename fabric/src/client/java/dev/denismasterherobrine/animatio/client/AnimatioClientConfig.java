package dev.denismasterherobrine.animatio.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.denismasterherobrine.animatio.client.render.AnimatedInstance;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client settings ({@code config/animatio-client.json}).
 */
public final class AnimatioClientConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("animatio-client.json");

    private static volatile boolean gpuSkinning = true;
    private static volatile double lodDistanceScale = 1.0;
    private static volatile boolean parallelPoses = true;
    private static volatile boolean batchCpuPath = true;
    private static volatile int workerThreads = -1;
    private static volatile boolean forceFeedback = Boolean.getBoolean("animatio.forceFeedbackSkinning");

    private AnimatioClientConfig() {
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            save();
        } else {
            try {
                JsonObject obj = JsonParser.parseString(Files.readString(CONFIG_PATH)).getAsJsonObject();
                if (obj.has("gpuSkinning")) gpuSkinning = obj.get("gpuSkinning").getAsBoolean();
                if (obj.has("lodDistanceScale")) {
                    lodDistanceScale = Math.max(0.0, Math.min(16.0, obj.get("lodDistanceScale").getAsDouble()));
                }
                if (obj.has("parallelPoses")) parallelPoses = obj.get("parallelPoses").getAsBoolean();
                if (obj.has("batchCpuPath")) batchCpuPath = obj.get("batchCpuPath").getAsBoolean();
                if (obj.has("workerThreads")) {
                    workerThreads = Math.max(-1, Math.min(32, obj.get("workerThreads").getAsInt()));
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to read {}: {}; using defaults", CONFIG_PATH, e.getMessage());
            }
        }
        AnimatedInstance.lodDistanceScale = (float) lodDistanceScale;
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("gpuSkinning", gpuSkinning);
            obj.addProperty("lodDistanceScale", lodDistanceScale);
            obj.addProperty("parallelPoses", parallelPoses);
            obj.addProperty("batchCpuPath", batchCpuPath);
            obj.addProperty("workerThreads", workerThreads);
            Files.writeString(CONFIG_PATH, GSON.toJson(obj));
        } catch (Exception e) {
            LOGGER.warn("Failed to write {}: {}", CONFIG_PATH, e.getMessage());
        }
    }

    public static boolean gpuSkinning() {
        return gpuSkinning;
    }

    /** Runtime switch (not saved), e.g. for A/B comparisons in tests. */
    public static void setGpuSkinning(boolean enabled) {
        gpuSkinning = enabled;
    }

    public static boolean parallelPoses() {
        return parallelPoses;
    }

    public static void setParallelPoses(boolean enabled) {
        parallelPoses = enabled;
    }

    public static boolean batchCpuPath() {
        return batchCpuPath;
    }

    public static void setBatchCpuPath(boolean enabled) {
        batchCpuPath = enabled;
    }

    /**
     * Use transform-feedback GPU skinning (the shader-pack path) on OpenGL when a shader pack is active
     * (or when forced with {@code -Danimatio.forceFeedbackSkinning=true}).
     */
    public static boolean forceFeedbackSkinning() {
        return forceFeedback;
    }

    public static void setForceFeedbackSkinning(boolean force) {
        forceFeedback = force;
    }

    /** -1 = automatic. */
    public static int workerThreads() {
        return workerThreads;
    }
}
