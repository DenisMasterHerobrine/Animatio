package dev.denismasterherobrine.animatio.common;

import com.mojang.serialization.Codec;
import dev.denismasterherobrine.animatio.Animatio;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;

/** Item data components. */
public final class AnimatioComponents {
    /**
     * Identity of one item stack's animation state (random, assigned on first use): it travels with the stack, so
     * every client finds the same per-stack controller, even after the stack moves between inventories.
     */
    public static final DataComponentType<Long> ANIMATION_ID = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(Animatio.MODID, "animation_id"),
            DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());

    private AnimatioComponents() {
    }

    public static void register() {
        // Class initialization registers data components.
    }
}
