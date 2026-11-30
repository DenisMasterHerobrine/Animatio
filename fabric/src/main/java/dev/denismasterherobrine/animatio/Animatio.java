package dev.denismasterherobrine.animatio;

import com.mojang.logging.LogUtils;
import dev.denismasterherobrine.animatio.common.AnimatioAttachments;
import dev.denismasterherobrine.animatio.common.AnimatioCommand;
import dev.denismasterherobrine.animatio.common.AnimatioComponents;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import dev.denismasterherobrine.animatio.common.ControllerTicker;
import dev.denismasterherobrine.animatio.common.EntityModels;
import dev.denismasterherobrine.animatio.common.SyncManager;
import dev.denismasterherobrine.animatio.data.ServerModelRepository;
import dev.denismasterherobrine.animatio.net.AnimatioNetwork;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;

/**
 * Animatio: glTF animation engine. Public API: {@link dev.denismasterherobrine.animatio.api.AnimatioApi}.
 */
public class Animatio implements ModInitializer {
    public static final String MODID = "animatio";
    public static final Logger LOGGER = LogUtils.getLogger();

    @Override
    public void onInitialize() {
        AnimatioAttachments.register();
        AnimatioComponents.register();
        AnimatioNetwork.register();

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ControllerTicker.tickServer();
            SyncManager.flush();
        });

        EntityTrackingEvents.START_TRACKING.register((trackedEntity, player) -> onStartTracking(player, trackedEntity));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> selfModel(handler.player));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> selfModel(newPlayer));

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SyncManager.clear();
            ControllerTicker.clearServer();
            ServerModelRepository.clear();
        });

        // models live in mod files, not data packs, but /reload is the natural moment to pick up edits in dev
        ResourceLoader.get(PackType.SERVER_DATA).registerReloadListener(
                Identifier.fromNamespaceAndPath(MODID, "server_models"),
                (ResourceManagerReloadListener) manager -> ServerModelRepository.clear());

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                AnimatioCommand.register(dispatcher));
    }

    private static void onStartTracking(ServerPlayer player, Entity target) {
        EntityModels.sendTo(player, target);
        ControllerHolder holder = AnimatioAttachments.getControllerIfPresent(target);
        if (holder != null) {
            SyncManager.sendSnapshot(holder, player);
        }
    }

    /** A player's own client learns its runtime model when it (re)enters a level. */
    private static void selfModel(ServerPlayer player) {
        EntityModels.sendTo(player, player);
    }

    public static void onChunkSent(ServerPlayer player, LevelChunk chunk) {
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            ControllerHolder holder = AnimatioAttachments.getControllerIfPresent(be);
            if (holder != null) {
                SyncManager.sendSnapshot(holder, player);
            }
        }
    }
}
