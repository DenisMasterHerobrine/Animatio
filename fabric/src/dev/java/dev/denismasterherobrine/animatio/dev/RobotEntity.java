package dev.denismasterherobrine.animatio.dev;

import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.api.playback.PlayOptions;
import dev.denismasterherobrine.animatio.api.playback.TransitionConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Debug NPC driven by {@code robot.glb} with locomotion, parallel clips, and {@link ControllableIkMob} live IK controls.
 */
public class RobotEntity extends ControllableIkMob {
    /** Benchmarks: {@code -Danimatio.dev.heavyRobots=true} switches every robot to the 59-bone variant. */
    private static final Identifier MODEL = Boolean.getBoolean("animatio.dev.heavyRobots")
            ? Identifier.fromNamespaceAndPath(AnimatioDev.MODID, "robot_heavy")
            : AnimatioDev.ROBOT_MODEL;

    @Override
    public Identifier animatioModel() {
        return MODEL;
    }

    @Override
    protected boolean hasReachChains() {
        return true;
    }

    public static final AnimationRef LOCOMOTION = AnimationRef.of("locomotion");
    public static final AnimationRef BLINK = AnimationRef.of("blink");
    public static final AnimationRef WAVE = AnimationRef.of("wave");
    public static final AnimationRef FALL = AnimationRef.of("fall");
    public static final AnimationRef GET_UP = AnimationRef.of("get_up");
    public static final AnimationRef HURT = AnimationRef.of("hurt");
    public static final AnimationRef DEATH = AnimationRef.of("death");

    private boolean started;
    private int fallTrack = -1;

    public RobotEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25);
    }

    @Override
    protected void tickServerAnimation(AnimationController controller) {
        if (!started) {
            started = true;
            controller.play(LOCOMOTION, PlayOptions.defaults().fadeIn(TransitionConfig.NONE));
        }
        if (tickCount % 30 == 0 && !controller.isPlaying(BLINK)) {
            controller.play(BLINK);
        }
        if (!onGround() && fallDistance > 2f && fallTrack < 0) {
            fallTrack = controller.play(FALL.thenHoldLastFrame(), PlayOptions.defaults().priority(3));
        } else if (onGround() && fallTrack >= 0) {
            controller.stop(fallTrack);
            controller.play(GET_UP, PlayOptions.defaults().priority(3));
            fallTrack = -1;
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!level().isClientSide()) {
            animationController().play(WAVE, PlayOptions.defaults().priority(5));
            return InteractionResult.SUCCESS_SERVER;
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void actuallyHurt(ServerLevel level, DamageSource source, float amount) {
        super.actuallyHurt(level, source, amount);
        if (!isDeadOrDying()) animationController().play(HURT, PlayOptions.defaults().priority(6));
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide()) {
            AnimationController controller = animationController();
            controller.stopAll(TransitionConfig.of(0.15f));
            controller.play(DEATH.thenHoldLastFrame(), PlayOptions.defaults().priority(10).fadeIn(TransitionConfig.of(0.15f)));
        }
    }
}
