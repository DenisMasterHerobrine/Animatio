package dev.denismasterherobrine.animatio.dev;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * Custom IK rig showcase mob ({@code monke.glb}): two-bone articulated arms and look-at head without baked clips.
 */
public class MonkeEntity extends ControllableIkMob {
    public MonkeEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    @Override
    public Identifier animatioModel() {
        return AnimatioDev.MONKE_MODEL;
    }

    @Override
    protected float modelRootOffsetY() {
        return 0.72f;
    }

    @Override
    protected float modelRootScale() {
        return 1.25f;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 25.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28);
    }
}
