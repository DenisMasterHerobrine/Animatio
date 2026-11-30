package dev.denismasterherobrine.animatio.dev;

import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.GltfAnimatable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.EnumSet;
import java.util.Locale;
import java.util.UUID;

/**
 * Base mob for dev entities that support {@code /animatio_dev} manual walking/patrolling/following and live world-space IK aiming.
 */
public abstract class ControllableIkMob extends PathfinderMob implements GltfAnimatable {
    public enum MoveMode { FREE, STAY, WALK_TO, PATROL, FOLLOW }
    public enum IkAimMode { NONE, WORLD_POINT, PLAYER }

    public enum IkArms {
        RIGHT("arm_r"),
        LEFT("arm_l"),
        BOTH("both"),
        REACH_R("reach_r"),
        REACH_L("reach_l");

        private final String id;

        IkArms(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static @Nullable IkArms parse(String value) {
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "arm_r", "right", "r" -> RIGHT;
                case "arm_l", "left", "l" -> LEFT;
                case "both", "all" -> BOTH;
                case "reach_r" -> REACH_R;
                case "reach_l" -> REACH_L;
                default -> null;
            };
        }
    }

    private boolean ikDemo;
    protected MoveMode moveMode = MoveMode.FREE;
    private double controlledSpeed = 1.0;
    private @Nullable Vec3 walkTarget;
    private @Nullable Vec3 patrolA;
    private @Nullable Vec3 patrolB;
    private boolean patrolToB = true;
    private @Nullable UUID followPlayerId;

    private IkAimMode ikAimMode = IkAimMode.NONE;
    private IkArms ikArms = IkArms.RIGHT;
    private @Nullable Vec3 ikWorldPoint;
    private @Nullable UUID ikTargetPlayerId;
    private final Matrix4f scratchInvRoot = new Matrix4f();
    private final Vector3f scratchModelPos = new Vector3f();

    protected ControllableIkMob(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    /** Model render offset Y (must match {@code render.offset[1]} in {@code *.anim.json}) for accurate world -> model IK projection. */
    protected float modelRootOffsetY() {
        return 0f;
    }

    /** Model render scale (must match {@code render.scale} in {@code *.anim.json}) for accurate world -> model IK projection. */
    protected float modelRootScale() {
        return 1f;
    }

    /** Whether this model defines optional {@code reach_r} / {@code reach_l} chains in addition to {@code arm_r} / {@code arm_l}. */
    protected boolean hasReachChains() {
        return false;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(5, new ConditionalGoal(new WaterAvoidingRandomStrollGoal(this, 1.0)));
        goalSelector.addGoal(6, new ConditionalGoal(new LookAtPlayerGoal(this, Player.class, 8f)));
        goalSelector.addGoal(7, new ConditionalGoal(new RandomLookAroundGoal(this)));
    }

    private final class ConditionalGoal extends Goal {
        private final Goal delegate;

        ConditionalGoal(Goal delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean canUse() {
            return moveMode == MoveMode.FREE && delegate.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return moveMode == MoveMode.FREE && delegate.canContinueToUse();
        }

        @Override
        public void start() {
            delegate.start();
        }

        @Override
        public void stop() {
            delegate.stop();
        }

        @Override
        public void tick() {
            delegate.tick();
        }

        @Override
        public EnumSet<Flag> getFlags() {
            return delegate.getFlags();
        }

        @Override
        public boolean isInterruptable() {
            return delegate.isInterruptable();
        }
    }

    public AnimationController animationController() {
        return AnimatioApi.controller(this);
    }

    public boolean isIkDemo() {
        return ikDemo;
    }

    public void setIkDemo(boolean ikDemo) {
        this.ikDemo = ikDemo;
    }

    public void setManualStay() {
        this.moveMode = MoveMode.STAY;
        this.walkTarget = null;
        this.patrolA = null;
        this.patrolB = null;
        this.followPlayerId = null;
        getNavigation().stop();
    }

    public void setFreeAi() {
        this.moveMode = MoveMode.FREE;
        this.walkTarget = null;
        this.patrolA = null;
        this.patrolB = null;
        this.followPlayerId = null;
    }

    public void walkTo(Vec3 target, double speed) {
        this.moveMode = MoveMode.WALK_TO;
        this.walkTarget = target;
        this.controlledSpeed = speed;
        getNavigation().moveTo(target.x, target.y, target.z, speed);
    }

    public void startPatrol(Vec3 a, Vec3 b, double speed) {
        this.moveMode = MoveMode.PATROL;
        this.patrolA = a;
        this.patrolB = b;
        this.patrolToB = true;
        this.controlledSpeed = speed;
        getNavigation().moveTo(b.x, b.y, b.z, speed);
    }

    public void followPlayer(UUID playerId, double speed) {
        this.moveMode = MoveMode.FOLLOW;
        this.followPlayerId = playerId;
        this.controlledSpeed = speed;
    }

    public void aimAtPlayer(IkArms arms, UUID playerId) {
        this.ikAimMode = IkAimMode.PLAYER;
        this.ikArms = arms;
        this.ikTargetPlayerId = playerId;
        clearUnusedArm(arms);
    }

    public void aimAtWorldPoint(IkArms arms, Vec3 point) {
        this.ikAimMode = IkAimMode.WORLD_POINT;
        this.ikArms = arms;
        this.ikWorldPoint = point;
        clearUnusedArm(arms);
    }

    public void setIkWeightAll(float weight) {
        AnimationController c = animationController();
        c.setIkWeight("arm_r", weight);
        c.setIkWeight("arm_l", weight);
        if (hasReachChains()) {
            c.setIkWeight("reach_r", weight);
            c.setIkWeight("reach_l", weight);
        }
    }

    public void clearIkAim() {
        this.ikAimMode = IkAimMode.NONE;
        this.ikWorldPoint = null;
        this.ikTargetPlayerId = null;
        AnimationController c = animationController();
        c.clearIkTarget("arm_r");
        c.clearIkTarget("arm_l");
        if (hasReachChains()) {
            c.clearIkTarget("reach_r");
            c.clearIkTarget("reach_l");
        }
    }

    private void clearUnusedArm(IkArms arms) {
        AnimationController c = animationController();
        if (arms != IkArms.RIGHT && arms != IkArms.BOTH) c.clearIkTarget("arm_r");
        if (arms != IkArms.LEFT && arms != IkArms.BOTH) c.clearIkTarget("arm_l");
        if (hasReachChains()) {
            if (arms != IkArms.REACH_R) c.clearIkTarget("reach_r");
            if (arms != IkArms.REACH_L) c.clearIkTarget("reach_l");
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() || isDeadOrDying()) return;
        AnimationController controller = animationController();
        tickServerAnimation(controller);
        if (level() instanceof ServerLevel serverLevel) {
            tickControlledMovement(serverLevel);
            tickLiveIk(serverLevel, controller);
        }
    }

    protected void tickServerAnimation(AnimationController controller) {
    }

    private void tickControlledMovement(ServerLevel serverLevel) {
        switch (moveMode) {
            case FREE -> {
            }
            case STAY -> {
                if (!getNavigation().isDone()) getNavigation().stop();
            }
            case WALK_TO -> {
                if (walkTarget == null) {
                    moveMode = MoveMode.STAY;
                    return;
                }
                if (position().distanceToSqr(walkTarget) <= 0.64) {
                    getNavigation().stop();
                    walkTarget = null;
                    moveMode = MoveMode.STAY;
                    return;
                }
                if (tickCount % 10 == 0 || getNavigation().isDone()) {
                    getNavigation().moveTo(walkTarget.x, walkTarget.y, walkTarget.z, controlledSpeed);
                }
                if (tickCount % 4 == 0) {
                    serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                            walkTarget.x, walkTarget.y + 0.2, walkTarget.z, 1, 0.05, 0.05, 0.05, 0.0);
                }
            }
            case PATROL -> {
                if (patrolA == null || patrolB == null) {
                    moveMode = MoveMode.STAY;
                    return;
                }
                Vec3 goal = patrolToB ? patrolB : patrolA;
                if (position().distanceToSqr(goal) <= 0.81) {
                    patrolToB = !patrolToB;
                    goal = patrolToB ? patrolB : patrolA;
                    getNavigation().moveTo(goal.x, goal.y, goal.z, controlledSpeed);
                } else if (tickCount % 10 == 0 || getNavigation().isDone()) {
                    getNavigation().moveTo(goal.x, goal.y, goal.z, controlledSpeed);
                }
                if (tickCount % 4 == 0) {
                    serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                            goal.x, goal.y + 0.2, goal.z, 1, 0.05, 0.05, 0.05, 0.0);
                }
            }
            case FOLLOW -> {
                Player target = followPlayerId != null ? serverLevel.getPlayerByUUID(followPlayerId) : null;
                if (target == null) {
                    getNavigation().stop();
                    return;
                }
                if (distanceToSqr(target) > 6.25) {
                    if (tickCount % 5 == 0 || getNavigation().isDone()) {
                        getNavigation().moveTo(target, controlledSpeed);
                    }
                } else {
                    getNavigation().stop();
                    getLookControl().setLookAt(target, 30f, 30f);
                }
            }
        }
    }

    private void tickLiveIk(ServerLevel serverLevel, AnimationController controller) {
        Vec3 targetWorld = switch (ikAimMode) {
            case NONE -> null;
            case WORLD_POINT -> ikWorldPoint;
            case PLAYER -> {
                Player player = ikTargetPlayerId != null
                        ? serverLevel.getPlayerByUUID(ikTargetPlayerId)
                        : serverLevel.getNearestPlayer(this, 24.0);
                yield player != null ? player.position().add(0.0, player.getEyeHeight() * 0.85, 0.0) : null;
            }
        };
        if (targetWorld == null) return;

        // Invert GltfEntityRenderer's root transform (translate * rotateY * modelRootOffset * modelRootScale)
        float scale = modelRootScale();
        scratchInvRoot.translation((float) getX(), (float) getY(), (float) getZ())
                .rotateY((float) Math.toRadians(-yBodyRot))
                .translate(0f, modelRootOffsetY(), 0f)
                .scale(scale)
                .invert();
        scratchInvRoot.transformPosition((float) targetWorld.x, (float) targetWorld.y, (float) targetWorld.z, scratchModelPos);

        if (ikArms == IkArms.RIGHT || ikArms == IkArms.BOTH) {
            controller.setIkTarget("arm_r", scratchModelPos.x, scratchModelPos.y, scratchModelPos.z);
        }
        if (ikArms == IkArms.LEFT || ikArms == IkArms.BOTH) {
            controller.setIkTarget("arm_l", scratchModelPos.x, scratchModelPos.y, scratchModelPos.z);
        }
        if (hasReachChains()) {
            if (ikArms == IkArms.REACH_R) controller.setIkTarget("reach_r", scratchModelPos.x, scratchModelPos.y, scratchModelPos.z);
            if (ikArms == IkArms.REACH_L) controller.setIkTarget("reach_l", scratchModelPos.x, scratchModelPos.y, scratchModelPos.z);
        }

        if (ikAimMode == IkAimMode.WORLD_POINT && tickCount % 2 == 0) {
            serverLevel.sendParticles(ParticleTypes.END_ROD,
                    targetWorld.x, targetWorld.y, targetWorld.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }
}
