/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.systems.scripts.ScriptLog;
import meteordevelopment.meteorclient.systems.scripts.ScriptRuntime;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Implementation of the {@code player} script namespace, including Baritone-based movement. */
public final class PlayerApi implements ScriptHostValue {
    private static final boolean AIR_DEBUG = Boolean.getBoolean("meteor.debugAirJump");

    private final ScriptApi api;

    public PlayerApi(ScriptApi api) {
        this.api = api;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
        return mc.player;
    }

    private static Vec3d targetVec(Object value, String what) {
        if (value instanceof EntityValue ev) return ev.entity().getPos().add(0, ev.entity().getHeight() / 2, 0);
        if (value instanceof PosValue pv) return pv.center();
        if (value instanceof VecValue vv) return vv.vec;
        return ScriptValues.toVec3d(value, what);
    }

    /**
     * Camera-friendly air yaw. Flight direction comes from the velocity vector, so the view
     * ignores micro-oscillations (deadband) and turns at a bounded rate instead of snapping,
     * avoiding yaw twitch when skimming a block edge.
     */
    private static float applyAirYaw(ClientPlayerEntity p, float desiredYaw, float lastSet) {
        if (Float.isNaN(lastSet)) {
            p.setYaw(desiredYaw);
            return desiredYaw;
        }
        float diff = MathHelper.wrapDegrees(desiredYaw - lastSet);
        if (Math.abs(diff) < 2.5f) return lastSet;
        float step = Math.max(-20.0f, Math.min(20.0f, diff));
        float next = lastSet + step;
        p.setYaw(next);
        return next;
    }

    private static String facingOf(ClientPlayerEntity player) {
        Direction d = Direction.fromRotation(player.getYaw());
        return d.getName();
    }

    private static String gameModeName() {
        if (mc.interactionManager == null) return "unknown";
        return mc.interactionManager.getCurrentGameMode().getName();
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "pos", "position" -> api.client(() -> new VecValue(player().getPos()));
            case "blockPos" -> api.client(() -> new PosValue(player().getBlockPos()));
            case "eyePos" -> api.client(() -> new VecValue(player().getEyePos()));
            case "x" -> api.client(() -> player().getX());
            case "y" -> api.client(() -> player().getY());
            case "z" -> api.client(() -> player().getZ());
            case "health" -> api.client(() -> (double) player().getHealth());
            case "maxHealth" -> api.client(() -> (double) player().getMaxHealth());
            case "absorption" -> api.client(() -> (double) player().getAbsorptionAmount());
            case "food" -> api.client(() -> (long) player().getHungerManager().getFoodLevel());
            case "saturation" -> api.client(() -> (double) player().getHungerManager().getSaturationLevel());
            case "air" -> api.client(() -> (long) player().getAir());
            case "xpLevel" -> api.client(() -> (long) player().experienceLevel);
            case "dead" -> api.client(() -> player().isDead());
            case "alive" -> api.client(() -> player().isAlive() && !player().isDead());
            case "onGround" -> api.client(() -> player().isOnGround());
            case "stepHeight" -> api.client(() -> (double) player().getStepHeight());
            case "sneaking" -> api.client(() -> player().isSneaking());
            case "sprinting" -> api.client(() -> player().isSprinting());
            case "usingItem" -> api.client(() -> player().isUsingItem());
            case "sleeping" -> api.client(() -> player().isSleeping());
            case "sleepTimer" -> api.client(() -> (long) player().getSleepTimer());
            case "inWater" -> api.client(() -> player().isTouchingWater());
            case "inLava" -> api.client(() -> player().isInLava());
            case "fallDistance" -> api.client(() -> (double) player().fallDistance);
            case "yaw" -> api.client(() -> (double) player().getYaw());
            case "pitch" -> api.client(() -> (double) player().getPitch());
            case "facing" -> api.client(() -> facingOf(player()));
            case "gameMode" -> api.client(PlayerApi::gameModeName);
            case "selectedSlot" -> api.client(() -> (long) player().getInventory().selectedSlot);
            case "heldItem" -> api.client(() -> {
                ClientPlayerEntity p = player();
                return p.getMainHandStack().isEmpty() ? null : new ItemValue(p.getMainHandStack(), p.getInventory().selectedSlot);
            });
            case "offhandItem" -> api.client(() -> {
                ClientPlayerEntity p = player();
                return p.getOffHandStack().isEmpty() ? null : new ItemValue(p.getOffHandStack(), 40);
            });
            case "distanceTo" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("player.distanceTo(target) expects a position, vec or entity");
                Vec3d target = targetVec(args.get(0), "player.distanceTo");
                return api.client(() -> player().getPos().distanceTo(target));
            };
            case "inReach" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("player.inReach(pos, margin?) expects a position");
                Object target = args.get(0);
                double margin = args.size() > 1 ? ScriptValues.toDouble(args.get(1), "margin") : 0.0;
                return api.client(() -> {
                    ClientPlayerEntity p = player();
                    double reach = 4.5 + margin;
                    if (target instanceof EntityValue ev) return p.getEyePos().squaredDistanceTo(ev.entity().getPos().add(0, ev.entity().getHeight() / 2, 0)) <= reach * reach;
                    Vec3d t = target instanceof PosValue pv ? pv.center() : ScriptValues.toVec3d(target, "player.inReach");
                    return p.getEyePos().squaredDistanceTo(t) <= reach * reach;
                });
            };
            case "moveTo", "moveNear", "goto" -> (ScriptNativeFunction) (args, c) -> moveTo(args);
            case "moveToXZ", "gotoXZ" -> (ScriptNativeFunction) (args, c) -> moveToXZ(args);
            case "walkTo", "moveDirect" -> (ScriptNativeFunction) (args, c) -> walkTo(args);
            case "airJumpTo", "jumpTo" -> (ScriptNativeFunction) (args, c) -> airJumpTo(args);
            case "airJumpPickup", "pickupJump" -> (ScriptNativeFunction) (args, c) -> airJumpPickup(args);
            case "stopMoving" -> (ScriptNativeFunction) (args, c) -> {
                api.client(() -> {
                    ScriptMovement.cancel(mc);
                    return null;
                });
                return null;
            };
            case "lookAt" -> (ScriptNativeFunction) (args, c) -> lookAt(args);
            case "look" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("player.look(yaw, pitch) expects 2 numbers");
                float yaw = (float) ScriptValues.toDouble(args.get(0), "yaw");
                float pitch = (float) ScriptValues.toDouble(args.get(1), "pitch");
                return api.client(() -> {
                    ClientPlayerEntity p = player();
                    p.setYaw(yaw);
                    p.setPitch(MathHelper.clamp(pitch, -90f, 90f));
                    p.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(p.getYaw(), p.getPitch(), p.isOnGround()));
                    return true;
                });
            };
            case "jump" -> (ScriptNativeFunction) (args, c) -> {
                api.client(() -> {
                    player().jump();
                    return null;
                });
                return true;
            };
            case "sneak" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("player.sneak(true|false) expects a boolean");
                boolean sneak = ScriptValues.toStrictBool(args.get(0), "sneak");
                return api.client(() -> {
                    ClientPlayerEntity p = player();
                    if (p.isSneaking() != sneak) {
                        p.input.sneaking = sneak;
                        p.setSneaking(sneak);
                        p.networkHandler.sendPacket(new ClientCommandC2SPacket(p, sneak ? ClientCommandC2SPacket.Mode.PRESS_SHIFT_KEY : ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
                    }
                    return true;
                });
            };
            case "sprint" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("player.sprint(true|false) expects a boolean");
                boolean sprint = ScriptValues.toStrictBool(args.get(0), "sprint");
                return api.client(() -> {
                    ClientPlayerEntity p = player();
                    if (p.isSprinting() != sprint) {
                        p.setSprinting(sprint);
                        p.networkHandler.sendPacket(new ClientCommandC2SPacket(p, sprint ? ClientCommandC2SPacket.Mode.START_SPRINTING : ClientCommandC2SPacket.Mode.STOP_SPRINTING));
                    }
                    return true;
                });
            };
            case "swing" -> (ScriptNativeFunction) (args, c) -> {
                api.client(() -> {
                    player().swingHand(Hand.MAIN_HAND);
                    return null;
                });
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on player (available: pos, blockPos, eyePos, x, y, z, health, maxHealth, absorption, food, saturation, air, xpLevel, dead, alive, onGround, sneaking, sprinting, usingItem, sleeping, sleepTimer, inWater, inLava, fallDistance, yaw, pitch, facing, gameMode, selectedSlot, heldItem, offhandItem, distanceTo(), inReach(), moveTo(), moveNear(), moveToXZ(), walkTo(), airJumpTo(), airJumpPickup(), stopMoving(), lookAt(), look(), jump(), sneak(), sprint(), swing())");
        };
    }

    // ------------------------------------------------------------------
    // Looking
    // ------------------------------------------------------------------

    private Object lookAt(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("player.lookAt(target, opts?) expects a position, vec or entity");
        Vec3d target = targetVec(args.get(0), "player.lookAt");
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "player.lookAt(opts)") : Map.of();

        api.client(() -> {
            ClientPlayerEntity p = player();
            Vec3d eye = p.getEyePos();
            double dx = target.x - eye.x;
            double dy = target.y - eye.y;
            double dz = target.z - eye.z;
            double horizontal = Math.sqrt(dx * dx + dz * dz);

            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontal)));
            p.setYaw(yaw);
            p.setPitch(MathHelper.clamp(pitch, -90f, 90f));
            p.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(p.getYaw(), p.getPitch(), p.isOnGround()));
            return null;
        });

        if (opts.get("wait") instanceof Boolean b && b) api.runtime().sleepTicks(1);
        return true;
    }

    // ------------------------------------------------------------------
    // Baritone movement
    // ------------------------------------------------------------------

    private Object moveTo(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("player.moveTo(pos, range?, timeoutTicks?, opts?) expects a position");
        Object targetArg = args.get(0);
        double range = args.size() > 1 ? ScriptValues.toDouble(args.get(1), "moveTo.range") : 1.0;
        long timeoutTicks = args.size() > 2 ? ScriptValues.toLong(args.get(2), "moveTo.timeoutTicks") : 600L;
        Map<String, Object> opts = args.size() > 3 ? ScriptValues.toMap(args.get(3), "player.moveTo(opts)") : Map.of();
        double sandStopReach = parseSandStopReach(opts);
        int stallTicks = parseStallTicks(opts);
        double speed = parseMoveSpeed(opts);
        boolean allowUnderground = parseAllowUnderground(opts);

        if (range < 0) throw new ScriptRuntimeError("moveTo: range must be >= 0");
        if (range > 64) throw new ScriptRuntimeError("moveTo: range too large (max 64)");

        boolean alreadyThere = api.client(() -> {
            ClientPlayerEntity p = player();
            if (targetArg instanceof PosValue pv) return pv.pos.getSquaredDistance(p.getBlockPos()) <= range * range;
            Vec3d t = targetVec(targetArg, "player.moveTo");
            return p.getPos().distanceTo(t) <= range;
        });
        if (alreadyThere) return true;

        BlockPos targetPos;
        if (targetArg instanceof PosValue pv) {
            targetPos = pv.pos;
        } else {
            targetPos = BlockPos.ofFloored(targetVec(targetArg, "player.moveTo"));
        }

        Goal goal = new GoalNear(targetPos, (int) Math.max(0, Math.ceil(range)));
        return api.client(() -> {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            Settings settings = BaritoneAPI.getSettings();
            return new MoveSession(baritone, settings, goal, targetPos, range, timeoutTicks, sandStopReach, stallTicks, speed, allowUnderground);
        }).run();
    }

    /**
     * Moves to within {@code range} blocks of (x, z), letting Baritone choose the surface Y.
     * Useful for long-distance roaming across uneven terrain: no target block is buried in sand
     * and no climb to the top of a sand column is forced.
     */
    private Object moveToXZ(List<Object> args) {
        if (args.size() < 2) throw new ScriptRuntimeError("player.moveToXZ(x, z, range?, timeoutTicks?, opts?) expects x and z");
        int x = ScriptValues.toInt(args.get(0), "moveToXZ.x");
        int z = ScriptValues.toInt(args.get(1), "moveToXZ.z");
        double range = args.size() > 2 ? ScriptValues.toDouble(args.get(2), "moveToXZ.range") : 1.0;
        long timeoutTicks = args.size() > 3 ? ScriptValues.toLong(args.get(3), "moveToXZ.timeoutTicks") : 600L;
        Map<String, Object> opts = args.size() > 4 ? ScriptValues.toMap(args.get(4), "player.moveToXZ(opts)") : Map.of();
        double sandStopReach = parseSandStopReach(opts);
        int stallTicks = parseStallTicks(opts);
        double speed = parseMoveSpeed(opts);
        boolean allowUnderground = parseAllowUnderground(opts);

        if (range < 0) throw new ScriptRuntimeError("moveToXZ: range must be >= 0");
        if (range > 64) throw new ScriptRuntimeError("moveToXZ: range too large (max 64)");

        boolean alreadyThere = api.client(() -> {
            ClientPlayerEntity p = player();
            double dx = p.getX() - (x + 0.5);
            double dz = p.getZ() - (z + 0.5);
            return dx * dx + dz * dz <= range * range;
        });
        if (alreadyThere) return true;

        Goal goal = new GoalNearXZ(x, z, (int) Math.max(0, Math.ceil(range)));
        return api.client(() -> {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            Settings settings = BaritoneAPI.getSettings();
            return new MoveSession(baritone, settings, goal, new BlockPos(x, player().getBlockY(), z), range, timeoutTicks, sandStopReach, stallTicks, speed, allowUnderground);
        }).run();
    }

    /**
     * Short-range direct walk without Baritone pathfinding. Steers straight toward the target at
     * a configurable speed (Meteor-Speed-style horizontal override), jumping over one-block steps
     * and stopping when within {@code range}; callers fall back to {@code moveTo} if this fails.
     * This avoids Baritone's per-target path calculation pause when collecting nearby drops.
     *
     * <p>args: target (position/vec/entity), opts?: { range=0.6, timeoutTicks=80, speed=5.6,
     * jump=true, stallTicks=20 }. {@code speed} is blocks/second (0 = default 5.6, i.e. vanilla
     * sprint speed); max 20.</p>
     */
    private Object walkTo(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("player.walkTo(target, opts?) expects a position, vec or entity");
        Vec3d target = targetVec(args.get(0), "player.walkTo");
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "player.walkTo(opts)") : Map.of();

        double range = opts.get("range") != null ? ScriptValues.toDouble(opts.get("range"), "walkTo.range") : 0.6;
        long timeoutTicks = opts.get("timeoutTicks") != null ? ScriptValues.toLong(opts.get("timeoutTicks"), "walkTo.timeoutTicks") : 80L;
        double speed = opts.get("speed") != null ? ScriptValues.toDouble(opts.get("speed"), "walkTo.speed") : 0;
        boolean jump = opts.get("jump") == null || ScriptValues.toStrictBool(opts.get("jump"), "walkTo.jump");
        int stallTicks = opts.get("stallTicks") != null ? ScriptValues.toInt(opts.get("stallTicks"), "walkTo.stallTicks") : 20;

        if (range < 0 || range > 8) throw new ScriptRuntimeError("walkTo: range must be 0..8");
        if (timeoutTicks < 1 || timeoutTicks > 600) throw new ScriptRuntimeError("walkTo: timeoutTicks must be 1..600");
        if (speed < 0 || speed > 20) throw new ScriptRuntimeError("walkTo: speed must be 0..20 blocks/second");
        if (stallTicks < 0 || stallTicks > 100) throw new ScriptRuntimeError("walkTo: stallTicks must be 0..100");

        final double walkSpeed = speed > 0 ? speed : 5.6;
        final double walkRange = range;
        final boolean walkJump = jump;
        final int walkStall = stallTicks;

        boolean alreadyThere = api.client(() -> {
            ClientPlayerEntity p = player();
            double dx = target.x - p.getX();
            double dz = target.z - p.getZ();
            double dy = target.y - p.getY();
            return Math.sqrt(dx * dx + dz * dz) <= walkRange && Math.abs(dy) <= 1.2;
        });
        if (alreadyThere) return true;

        ScriptRuntime runtime = api.runtime();
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        try {
            api.client(() -> {
                ClientPlayerEntity p = player();
                if (p.isDead()) throw new ScriptRuntimeError("Player is dead");
                ScriptMovement.cancel(mc);
                ScriptSpeedControl.beginDirect(walkSpeed, target.x, target.z);
                ScriptClientTasks.add(new DirectWalkTask(runtime, target, walkRange, timeoutTicks, walkSpeed, walkJump, walkStall, future));
                return true;
            });
            while (!future.isDone()) {
                runtime.checkCancelled();
                runtime.sleepTicks(1);
            }
        } catch (Throwable t) {
            try {
                runtime.callOnClientCleanup(() -> {
                    ScriptSpeedControl.clear();
                    future.complete(false);
                    ScriptMovement.cancel(mc);
                    return null;
                });
            } catch (Throwable ignored) {
            }
            throw t;
        }
        return future.getNow(false);
    }

    /** Parses {@code opts.allowUnderground}: escape/exit walks may start/continue while underground. */
    private boolean parseAllowUnderground(Map<String, Object> opts) {
        Object raw = opts.get("allowUnderground");
        if (raw == null) return false;
        if (!(raw instanceof Boolean b)) throw new ScriptRuntimeError("allowUnderground must be true or false");
        return b;
    }

    /** Parses {@code opts.stallTicks}: abort a movement that stops making progress (0 = disabled). */
    private static int parseStallTicks(Map<String, Object> opts) {
        Object raw = opts.get("stallTicks");
        if (raw == null) return 0;
        int ticks = ScriptValues.toInt(raw, "stallTicks");
        if (ticks < 0 || ticks > 600) throw new ScriptRuntimeError("stallTicks must be 0..600");
        return ticks;
    }

    /** Parses {@code opts.speed}: optional Baritone walking speed in blocks/second (0 = off; up to 30). */
    private static double parseMoveSpeed(Map<String, Object> opts) {
        Object raw = opts.get("speed");
        if (raw == null) return 0;
        double speed = ScriptValues.toDouble(raw, "speed");
        if (speed < 0 || speed > 30) throw new ScriptRuntimeError("speed must be 0..30 blocks/second (0 = off)");
        return speed;
    }

    /** Parses {@code opts.stopOnReachableSand}: stop the path as soon as eligible surface sand is in reach. */
    private static double parseSandStopReach(Map<String, Object> opts) {
        Object raw = opts.get("stopOnReachableSand");
        if (raw == null) return 0;
        if (raw instanceof Boolean b) return b ? 4.5 : 0;
        double reach = ScriptValues.toDouble(raw, "stopOnReachableSand");
        if (reach < 0 || reach > 8) throw new ScriptRuntimeError("stopOnReachableSand must be 0 or 0.1..8");
        return reach;
    }

    /**
     * Air-jump assisted short climb/move (same physics as Meteor's Air Jump: {@code player.jump()}
     * while airborne), with horizontal steering. Jumps are spaced at least 7 ticks apart (default 8)
     * so each cycle contains falling packets that reset the vanilla/Paper "Flying is not enabled on
     * this server" floating counter (which kicks after 81 consecutive floating server ticks when
     * allow-flight=false). Intended for escaping sand pits / short climbs, not continuous flight.
     *
     * <p>args: target position, opts?: { speed=0.20, jumpTicks=8, range=0.9, timeoutTicks=300 }</p>
     */
    private Object airJumpTo(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("player.airJumpTo(target, opts?) expects a target position");
        Vec3d target = targetVec(args.get(0), "player.airJumpTo");
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "player.airJumpTo(opts)") : Map.of();
        double speed = opts.get("speed") != null ? ScriptValues.toDouble(opts.get("speed"), "speed") : 0.20;
        double speedBps = opts.get("speedBps") != null ? ScriptValues.toDouble(opts.get("speedBps"), "airJumpTo.speedBps") : 0.0;
        int jumpTicks = opts.get("jumpTicks") != null ? ScriptValues.toInt(opts.get("jumpTicks"), "jumpTicks") : 8;
        int burstTicks = opts.get("burstTicks") != null ? ScriptValues.toInt(opts.get("burstTicks"), "burstTicks") : 50;
        int recoverTicks = opts.get("recoverTicks") != null ? ScriptValues.toInt(opts.get("recoverTicks"), "recoverTicks") : 10;
        double range = opts.get("range") != null ? ScriptValues.toDouble(opts.get("range"), "range") : 0.9;
        long timeoutTicks = opts.get("timeoutTicks") != null ? ScriptValues.toLong(opts.get("timeoutTicks"), "timeoutTicks") : 300L;
        boolean requireGround = opts.get("requireGround") != null && ScriptValues.toStrictBool(opts.get("requireGround"), "airJumpTo.requireGround");
        int stuckTicks = opts.get("stuckTicks") != null ? ScriptValues.toInt(opts.get("stuckTicks"), "airJumpTo.stuckTicks") : 0;
        if (speed < 0.05 || speed > 0.28) throw new ScriptRuntimeError("airJumpTo: speed must be 0.05..0.28 blocks/tick");
        if (speedBps < 0 || speedBps > 20) throw new ScriptRuntimeError("airJumpTo: speedBps must be 0..20 blocks/second");
        if (stuckTicks != 0 && (stuckTicks < 20 || stuckTicks > 200)) throw new ScriptRuntimeError("airJumpTo: stuckTicks must be 0 (off) or 20..200");
        if (speedBps > 0) speed = Math.max(0.05, Math.min(1.0, speedBps / 20.0));
        if (jumpTicks < 1 || jumpTicks > 20) throw new ScriptRuntimeError("airJumpTo: jumpTicks must be 1..20 (1..6 uses burst/recover cycling; 7..20 is the safe continuous cadence)");
        if (burstTicks < 10 || burstTicks > 70) throw new ScriptRuntimeError("airJumpTo: burstTicks must be 10..70");
        if (recoverTicks < 6 || recoverTicks > 20) throw new ScriptRuntimeError("airJumpTo: recoverTicks must be 6..20");
        if (range < 0.2 || range > 4) throw new ScriptRuntimeError("airJumpTo: range must be 0.2..4");
        if (timeoutTicks != 0 && (timeoutTicks < 20 || timeoutTicks > 2400)) throw new ScriptRuntimeError("airJumpTo: timeoutTicks must be 0 (no timeout) or 20..2400");

        api.client(() -> {
            ScriptMovement.cancel(mc);
            return null;
        });

        ScriptRuntime runtime = api.runtime();
        if (runtime.isPaused()) runtime.callOnClient(() -> null);

        boolean fast = jumpTicks < 7;
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        ScriptClientTasks.add(new AirJumpTask(runtime, target, speed, jumpTicks, fast, burstTicks, recoverTicks, range, timeoutTicks, requireGround, stuckTicks, future));

        while (!future.isDone()) {
            runtime.checkCancelled();
            runtime.sleepMillis(2);
        }
        runtime.checkCancelled();
        boolean reached = Boolean.TRUE.equals(future.getNow(false));

        if (reached) {
            // Let the player land, keeping horizontal motion stopped.
            long settleStart = api.manager().getClientTicks();
            while (api.manager().getClientTicks() - settleStart < 40) {
                api.runtime().checkCancelled();
                boolean onGround = api.client(() -> {
                    ClientPlayerEntity p = player();
                    Vec3d v = p.getVelocity();
                    p.setVelocity(0, v.y, 0);
                    return p.isOnGround();
                });
                if (onGround) break;
                api.runtime().sleepTicks(1);
            }
        } else {
            api.client(() -> {
                ScriptMovement.cancel(mc);
                return null;
            });
        }
        return reached;
    }

    /**
     * Client-tick task for {@code player.walkTo}: points the player at the target and lets
     * {@link ScriptSpeedControl} apply straight-line horizontal velocity at the requested speed;
     * vanilla vertical physics handles gravity and jumps. Stops on arrival, timeout, stall or
     * runtime cancellation, clearing the speed override and horizontal momentum in every case.
     */
    private static final class DirectWalkTask implements ScriptClientTasks.TickTask {
        private final ScriptRuntime runtime;
        private final Vec3d target;
        private final double range;
        private final long timeoutTicks;
        private final double speed;
        private final boolean jump;
        private final int stallTicks;
        private final CompletableFuture<Boolean> future;

        private long ticks;
        private int jumpCooldown;
        private int stalled;
        private double lastX, lastZ;
        private boolean hasPos;
        private double anchorX, anchorZ, pathLen;
        private long anchorTick;
        private boolean hasAnchor;
        private boolean paused;
        private boolean finished;

        DirectWalkTask(ScriptRuntime runtime, Vec3d target, double range, long timeoutTicks, double speed, boolean jump, int stallTicks, CompletableFuture<Boolean> future) {
            this.runtime = runtime;
            this.target = target;
            this.range = range;
            this.timeoutTicks = timeoutTicks;
            this.speed = speed;
            this.jump = jump;
            this.stallTicks = stallTicks;
            this.future = future;
        }

        private static void stopHorizontal(ClientPlayerEntity p) {
            try {
                Vec3d v = p.getVelocity();
                p.setVelocity(0, v.y, 0);
            } catch (Throwable ignored) {
            }
        }

        private void finish(boolean reached, ClientPlayerEntity p) {
            if (finished) return;
            finished = true;
            ScriptSpeedControl.clear();
            if (p != null) stopHorizontal(p);
            if (!future.isDone()) future.complete(reached);
        }

        private void resetEdgeDetector(ClientPlayerEntity p) {
            lastX = p.getX();
            lastZ = p.getZ();
            hasPos = true;
            stalled = 0;
            hasAnchor = false;
            pathLen = 0;
        }

        @Override
        public boolean tick() {
            if (future.isDone()) {
                ScriptSpeedControl.clear();
                return false;
            }

            ClientPlayerEntity p = mc.player;
            if (runtime.isCancelled() || runtime.isFinished() || mc.world == null || p == null || p.isDead()) {
                finish(false, p);
                return false;
            }

            if (runtime.isPaused()) {
                if (!paused) {
                    paused = true;
                    ScriptSpeedControl.clear();
                    stopHorizontal(p);
                }
                return true;
            }
            if (paused) {
                paused = false;
                ScriptSpeedControl.beginDirect(speed, target.x, target.z);
                resetEdgeDetector(p);
            }

            // Never keep walking blindly into a cave: if this short walk crosses into an
            // underground/covered area, stop and let the caller's cave-escape logic take over.
            if (mc.world != null && (WorldApi.isPlayerUnderground(mc.world, p) || WorldApi.isPlayerCoveredUnderground(mc.world, p))) {
                ScriptLog.info("Direct walk aborted: player entered a cave/covered underground area; stopping instead of walking deeper.");
                finish(false, p);
                return false;
            }

            ticks++;
            if (ticks > timeoutTicks) {
                finish(false, p);
                return false;
            }

            double dx = target.x - p.getX();
            double dz = target.z - p.getZ();
            double dy = target.y - p.getY();
            double hd = Math.sqrt(dx * dx + dz * dz);
            if (hd <= range && Math.abs(dy) <= 1.2) {
                finish(true, p);
                return false;
            }

            if (hd > 0.001) {
                float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                p.setYaw(yaw);
            }

            // Only jump when the target is not below us. Jumping while trying to enter a 1x1
            // hole/step down keeps the player bouncing on the rim; letting gravity do the work
            // (combined with the adaptive slowdown above) drops the player into the hole.
            if (jump) {
                if (jumpCooldown > 0) jumpCooldown--;
                if (p.isOnGround() && jumpCooldown <= 0 && p.horizontalCollision && target.y >= p.getY() - 0.35) {
                    p.jump();
                    jumpCooldown = 5;
                }
            }

            double px = p.getX();
            double pz = p.getZ();
            double moved = 0;
            if (!hasPos) {
                lastX = px;
                lastZ = pz;
                hasPos = true;
            } else {
                moved = Math.hypot(px - lastX, pz - lastZ);
                if (moved >= 0.04) {
                    lastX = px;
                    lastZ = pz;
                    stalled = 0;
                } else {
                    stalled++;
                }
            }
            if (stallTicks > 0 && stalled >= stallTicks && ticks > 10) {
                ScriptLog.info("Direct walk stalled near (" + String.format(java.util.Locale.ROOT, "%.2f", px) + "," + String.format(java.util.Locale.ROOT, "%.2f", pz) + "); stopping so the caller can fall back to Baritone/Air-Jump (no jump-forward edge nudge).");
                finish(false, p);
                return false;
            }

            // Oscillation / no-net-progress guard: walking back and forth across a block boundary
            // produced plenty of per-tick movement (so the stall counter kept resetting) but almost
            // no net displacement. Fail after a short window so the caller can fall back to
            // Baritone/AirJump instead of twitching on the boundary for the whole timeout.
            if (!hasAnchor) {
                anchorX = px;
                anchorZ = pz;
                anchorTick = ticks;
                pathLen = 0;
                hasAnchor = true;
            } else {
                pathLen += moved;
                double net = Math.hypot(px - anchorX, pz - anchorZ);
                if (net >= 0.9 || ticks - anchorTick >= 40) {
                    anchorX = px;
                    anchorZ = pz;
                    anchorTick = ticks;
                    pathLen = 0;
                } else if (ticks - anchorTick >= 14 && pathLen >= 1.1) {
                    ScriptLog.info("Direct walk oscillated near (" + String.format(java.util.Locale.ROOT, "%.2f", px) + "," + String.format(java.util.Locale.ROOT, "%.2f", pz) + "); stopping so the caller can fall back to Baritone/Air-Jump (no jump-forward edge nudge).");
                    finish(false, p);
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Client-tick task that performs the Air-Jump climb with exact jump cadence.
     *
     * <p>{@code jumpTicks >= 7}: every jump cycle contains at least one falling movement packet,
     * which resets Paper's consecutive-floating counter, so the cadence is safe indefinitely
     * (slow: ~1 block per 8 ticks at jumpTicks=8).</p>
     *
     * <p>{@code jumpTicks &lt; 7}: fast burst mode. Jumping every tick (or every few ticks) gives
     * ~0.4 blocks/tick, but the server sees continuously positive ΔY. Paper kicks after 81 counted
     * floating ticks when allow-flight=false, so after {@code burstTicks} floating ticks the task
     * stops jumping for {@code recoverTicks} ticks; the first falling packet arrives 6 ticks after
     * the last jump and resets the counter, then the next burst starts. With burstTicks=50 and
     * recoverTicks=10 the continuous floating span is about 55 ticks, leaving a large margin
     * below 81 while climbing roughly 20 blocks per ~1.2 s cycle.</p>
     */
    /**
     * Air-Jump straight-line pickup flight: fly in a straight XZ line toward the drop block centre,
     * using safe burst air jumps only to stay above the terrain/obstacles along the line and above
     * the drop's Y (never continuously rising), align to the block centre, then descend. Unless
     * No Fall is active, one air jump is performed ~1.7 blocks above the landing block to reset
     * fall distance; with No Fall the player lands directly. Returns true once on the ground at the
     * target XZ; the script then polls pickup and digs down if the drop is still covered.
     */
    private Object airJumpPickup(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("player.airJumpPickup(target, opts?) expects a target position");
        Vec3d target = targetVec(args.get(0), "player.airJumpPickup");
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "player.airJumpPickup(opts)") : Map.of();

        double speed = opts.get("speed") != null ? ScriptValues.toDouble(opts.get("speed"), "airJumpPickup.speed") : 0.28;
        double speedBps = opts.get("speedBps") != null ? ScriptValues.toDouble(opts.get("speedBps"), "airJumpPickup.speedBps") : 0.0;
        double alignRange = opts.get("alignRange") != null ? ScriptValues.toDouble(opts.get("alignRange"), "airJumpPickup.alignRange") : 0.25;
        double maxLift = opts.get("maxLift") != null ? ScriptValues.toDouble(opts.get("maxLift"), "airJumpPickup.maxLift") : 10.0;
        long timeoutTicks = opts.get("timeoutTicks") != null ? ScriptValues.toLong(opts.get("timeoutTicks"), "airJumpPickup.timeoutTicks") : 600L;
        boolean noFall = opts.get("noFall") != null && ScriptValues.toStrictBool(opts.get("noFall"), "airJumpPickup.noFall");
        boolean landingJump = opts.get("landingJump") == null || ScriptValues.toStrictBool(opts.get("landingJump"), "airJumpPickup.landingJump");
        int jumpTicks = opts.get("jumpTicks") != null ? ScriptValues.toInt(opts.get("jumpTicks"), "airJumpPickup.jumpTicks") : 1;
        int burstTicks = opts.get("burstTicks") != null ? ScriptValues.toInt(opts.get("burstTicks"), "airJumpPickup.burstTicks") : 50;
        int recoverTicks = opts.get("recoverTicks") != null ? ScriptValues.toInt(opts.get("recoverTicks"), "airJumpPickup.recoverTicks") : 10;
        int stuckTicks = opts.get("stuckTicks") != null ? ScriptValues.toInt(opts.get("stuckTicks"), "airJumpPickup.stuckTicks") : 0;
        Double cruiseY = opts.get("cruiseY") != null ? ScriptValues.toDouble(opts.get("cruiseY"), "airJumpPickup.cruiseY") : null;
        String label = opts.get("label") != null ? String.valueOf(opts.get("label")).trim() : "pickup";
        if (label.isEmpty()) label = "pickup";
        if (label.length() > 32) throw new ScriptRuntimeError("airJumpPickup: label must be at most 32 characters");

        if (speed < 0.05 || speed > 0.28) throw new ScriptRuntimeError("airJumpPickup: speed must be 0.05..0.28 blocks/tick");
        if (speedBps < 0 || speedBps > 20) throw new ScriptRuntimeError("airJumpPickup: speedBps must be 0..20 blocks/second");
        if (speedBps > 0) speed = Math.max(0.05, Math.min(1.0, speedBps / 20.0));
        if (alignRange < 0.05 || alignRange > 0.8) throw new ScriptRuntimeError("airJumpPickup: alignRange must be 0.05..0.8");
        if (maxLift < 0 || maxLift > 64) throw new ScriptRuntimeError("airJumpPickup: maxLift must be 0..64");
        if (timeoutTicks < 20 || timeoutTicks > 2400) throw new ScriptRuntimeError("airJumpPickup: timeoutTicks must be 20..2400");
        if (jumpTicks < 1 || jumpTicks > 20) throw new ScriptRuntimeError("airJumpPickup: jumpTicks must be 1..20");
        if (burstTicks < 10 || burstTicks > 70) throw new ScriptRuntimeError("airJumpPickup: burstTicks must be 10..70");
        if (recoverTicks < 6 || recoverTicks > 20) throw new ScriptRuntimeError("airJumpPickup: recoverTicks must be 6..20");
        if (stuckTicks != 0 && (stuckTicks < 20 || stuckTicks > 200)) throw new ScriptRuntimeError("airJumpPickup: stuckTicks must be 0 (off) or 20..200");
        if (cruiseY != null && (Double.isNaN(cruiseY) || cruiseY < -64 || cruiseY > 320)) throw new ScriptRuntimeError("airJumpPickup: cruiseY must be -64..320");

        ScriptRuntime runtime = api.runtime();
        if (runtime.isPaused()) runtime.callOnClient(() -> null);
        // make sure no Baritone path / look target is left fighting the Air-Jump steering (a
        // Baritone look override plus the task's yaw would look like camera/yaw spasms). ScriptMovement
        // cancel clears pathing, forced keys and the script Speed override.
        api.client(() -> {
            ScriptMovement.cancel(mc);
            return null;
        });
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        ScriptClientTasks.add(new AirJumpPickupTask(runtime, target, speed, alignRange, maxLift, cruiseY, landingJumpEnabled(noFall, landingJump), jumpTicks, burstTicks, recoverTicks, timeoutTicks, stuckTicks, label, future));

        while (!future.isDone()) {
            runtime.checkCancelled();
            runtime.sleepMillis(2);
        }
        runtime.checkCancelled();
        return future.getNow(false);
    }

    private static boolean landingJumpEnabled(boolean noFall, boolean landingJump) {
        return landingJump && !noFall;
    }

    private static final class AirJumpTask implements ScriptClientTasks.TickTask {
        private final ScriptRuntime runtime;
        private final Vec3d target;
        private final double speed;
        private final int jumpTicks;
        private final boolean fast;
        private final int burstTicks;
        private final int recoverTicks;
        private final double range;
        private final long timeoutTicks;
        private final boolean requireGround;
        private final int stuckTicks;
        private final CompletableFuture<Boolean> future;

        private long ticks;
        private int cooldown;
        private int floatingTicks;
        private int recoverLeft;
        private boolean recovering;
        private double progressX, progressY, progressZ;
        private boolean hasProgressAnchor;
        private int noProgressTicks;
        private float debugLastYawSet = Float.NaN;
        private int debugTicks;

        private static String f(double v) {
            return String.format(java.util.Locale.ROOT, "%.2f", v);
        }

        AirJumpTask(ScriptRuntime runtime, Vec3d target, double speed, int jumpTicks, boolean fast, int burstTicks, int recoverTicks, double range, long timeoutTicks, boolean requireGround, int stuckTicks, CompletableFuture<Boolean> future) {
            this.runtime = runtime;
            this.target = target;
            this.speed = speed;
            this.jumpTicks = jumpTicks;
            this.fast = fast;
            this.burstTicks = burstTicks;
            this.recoverTicks = recoverTicks;
            this.range = range;
            this.timeoutTicks = timeoutTicks;
            this.requireGround = requireGround;
            this.stuckTicks = stuckTicks;
            this.future = future;
        }

        private void stopHorizontal(ClientPlayerEntity p) {
            ScriptSpeedControl.clear();
            try {
                Vec3d v = p.getVelocity();
                p.setVelocity(0, v.y, 0);
            } catch (Throwable ignored) {
            }
        }

        private void finish(boolean reached) {
            ScriptSpeedControl.clear();
            if (!future.isDone()) future.complete(reached);
        }

        @Override
        public boolean tick() {
            if (future.isDone()) {
                ScriptSpeedControl.clear();
                return false;
            }

            if (runtime.isCancelled() || runtime.isFinished()) {
                if (mc.player != null) stopHorizontal(mc.player);
                finish(false);
                return false;
            }

            ClientWorld w = mc.world;
            ClientPlayerEntity p = mc.player;
            if (w == null || p == null || p.isDead()) {
                finish(false);
                return false;
            }

            if (runtime.isPaused()) {
                stopHorizontal(p);
                return true;
            }

            if (timeoutTicks > 0 && ticks >= timeoutTicks) {
                stopHorizontal(p);
                finish(false);
                return false;
            }
            ticks++;

            double dx = target.x - p.getX();
            double dz = target.z - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);
            // Optional ground-landing mode (used by script roaming/escape): do not finish merely
            // because the player reached the target height while still airborne beside a pillar
            // or ledge; require an actual landing at the target height. Otherwise the task could
            // "succeed" at y=82 beside a pillar, stop steering, and let the player fall back to
            // the base. The upper bound also prevents a lower target from being "done" at start.
            boolean done = hd <= range && p.getY() >= target.y - 0.05
                && (!requireGround || (p.isOnGround() && p.getY() <= target.y + 0.75));
            if (done) {
                stopHorizontal(p);
                finish(true);
                return false;
            }

            // stuck detection for Air-Jump roaming. If the player stays near the same spot
            // for a while (blocked by a ceiling/wall/edge), abort early so the script can switch
            // to a Baritone route instead of burning the whole timeout.
            if (stuckTicks > 0) {
                if (!hasProgressAnchor) {
                    progressX = p.getX();
                    progressY = p.getY();
                    progressZ = p.getZ();
                    hasProgressAnchor = true;
                    noProgressTicks = 0;
                }
                // 3D progress so a legitimate vertical climb (e.g. onto a tall pillar beside the
                // player) does not count as stuck; only lingering near the same spot does.
                double progress = Math.sqrt((p.getX() - progressX) * (p.getX() - progressX)
                    + (p.getY() - progressY) * (p.getY() - progressY)
                    + (p.getZ() - progressZ) * (p.getZ() - progressZ));
                if (progress >= 0.9) {
                    progressX = p.getX();
                    progressY = p.getY();
                    progressZ = p.getZ();
                    noProgressTicks = 0;
                } else if (++noProgressTicks >= stuckTicks) {
                    stopHorizontal(p);
                    ScriptLog.info("Air Jump roam stuck near (" + String.format(java.util.Locale.ROOT, "%.2f", p.getX()) + "," + String.format(java.util.Locale.ROOT, "%.2f", p.getZ()) + ") for " + noProgressTicks + " tick(s); aborting so the script can switch to a Baritone route.");
                    finish(false);
                    return false;
                }
            }

            float debugDesiredYaw = Float.NaN;
            if (hd > 0.001) {
                debugDesiredYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                if (AIR_DEBUG) {
                    debugTicks++;
                    float before = p.getYaw();
                    double yawErr = debugLastYawSet == Float.NaN ? 0 : Math.abs(MathHelper.wrapDegrees(before - debugLastYawSet));
                    IBaritone dbgBt = BaritoneAPI.getProvider().getPrimaryBaritone();
                    boolean dbgPathing = dbgBt != null && dbgBt.getPathingBehavior().isPathing();
                    boolean dbgGoal = dbgBt != null && dbgBt.getCustomGoalProcess().isActive();
                    boolean dbgLook = dbgBt != null && dbgBt.getPathingBehavior().getCurrent() != null;
                    MeteorClient.LOG.info("[AirJumpTask] tick={} pos=({},{},{}) yawBefore={} yawSetPrev={} yawDesired={} yawErr={} hd={} vy={} onGround={} coll={} targetY={} baritone(pathing={},goal={},exec={})",
                        debugTicks, f(p.getX()), f(p.getY()), f(p.getZ()), f(before), f(debugLastYawSet), f(debugDesiredYaw), f(yawErr),
                        f(hd), f(p.getVelocity().y), p.isOnGround(), p.horizontalCollision, f(target.y), dbgPathing, dbgGoal, dbgLook);
                    if (yawErr > 5.0) MeteorClient.LOG.warn("[AirJumpTask] YAW-OVERRIDE before={} wasSet={} diff={} baritone(pathing={},goal={},exec={})", f(before), f(debugLastYawSet), f(yawErr), dbgPathing, dbgGoal, dbgLook);
                }
                // freeze the view when very close to the target so a collision or a tiny
                // overshoot cannot flip the desired yaw 180 degrees and make the camera jitter.
                // freeze while colliding with a block edge and rate-limit/deadband yaw
                // changes so skimming an edge below cannot make the camera twitch. Flight velocity
                // is set directly from (dx,dz) below, so camera smoothing does not affect the path.
                if (hd > 0.6 && !p.horizontalCollision) {
                    debugLastYawSet = applyAirYaw(p, debugDesiredYaw, debugLastYawSet);
                }
            }
            // clamp the horizontal step to half the remaining distance (vanilla-style arrival)
            // so high speed cannot overshoot the target and flip the heading back and forth.
            double step = Math.min(speed, Math.max(0.01, hd * 0.5));
            double vx = hd > 0.001 ? dx / hd * step : 0;
            double vz = hd > 0.001 ? dz / hd * step : 0;
            // whenever a block edge blocks the flight (not only below an elevated target),
            // stop pushing sideways and climb first; otherwise the player skims/stalls at the
            // edge and the camera looks like it twitches. Normal forward flight resumes as soon
            // as the collision clears.
            boolean blockedNow = p.horizontalCollision;
            if (blockedNow) {
                vx = 0;
                vz = 0;
            }

            // Keep jumping while below the target height or while blocked by an edge; when
            // already at/above target height but not yet horizontally over it, keep a small
            // upward cadence so the player does not fall back into the pit while crossing the rim.
            boolean wantJump = p.getY() < target.y + 0.15 || blockedNow;

            if (fast) {
                if (recovering) {
                    if (recoverLeft > 0) recoverLeft--;
                    if (recoverLeft <= 0 || p.isOnGround()) {
                        recovering = false;
                        floatingTicks = 0;
                        cooldown = 0;
                    }
                } else {
                    if (cooldown > 0) cooldown--;
                    if (floatingTicks >= burstTicks) {
                        recovering = true;
                        recoverLeft = recoverTicks;
                    } else {
                        if (wantJump && cooldown <= 0) {
                            p.jump();
                            cooldown = jumpTicks;
                        }
                        // Every tick inside the burst counts toward the continuous-floating span
                        // (even ticks without a jump still have positive ΔY while ascending).
                        floatingTicks++;
                    }
                }
            } else {
                if (cooldown > 0) cooldown--;
                if (wantJump && cooldown <= 0) {
                    p.jump();
                    cooldown = jumpTicks;
                }
            }

            // Apply the horizontal velocity in the PlayerMoveEvent (after Speed) so the requested
            // speed stays effective in the air even if Meteor's Speed module is enabled.
            ScriptSpeedControl.setAirVelocity(vx, vz);
            p.setVelocity(vx, p.getVelocity().y, vz);
            return true;
        }
    }

    /** Client-tick task behind player.airJumpPickup(): straight-line XZ cruise, align, descend, land. */
    private static final class AirJumpPickupTask implements ScriptClientTasks.TickTask {
        private final ScriptRuntime runtime;
        private final Vec3d target;
        private final double speed;
        private final double alignRange;
        private final double maxLift;
        private final Double configuredCruiseY;
        private final boolean landingJump;
        private final int jumpTicks;
        private final int burstTicks;
        private final int recoverTicks;
        private final long timeoutTicks;
        private final int stuckTicks;
        private final String label;
        private final CompletableFuture<Boolean> future;

        private boolean initialized;
        private double targetX, targetZ, dropY;
        private double pathMaxSurface;
        private double cruiseY, maxCruiseY;
        private int ticks;
        private double progressX, progressY, progressZ;
        private boolean hasProgressAnchor;
        private int noProgressTicks;
        private int cooldown;
        private int floatingTicks;
        private int recoverLeft;
        private boolean recovering;
        private boolean descending;
        private boolean landingJumpDone;
        private int lastLiftTick = -100;
        private float debugLastYawSet = Float.NaN;
        private int debugTicks;

        AirJumpPickupTask(ScriptRuntime runtime, Vec3d target, double speed, double alignRange, double maxLift, Double configuredCruiseY,
                          boolean landingJump, int jumpTicks, int burstTicks, int recoverTicks, long timeoutTicks, int stuckTicks, String label, CompletableFuture<Boolean> future) {
            this.runtime = runtime;
            this.target = target;
            this.speed = speed;
            this.alignRange = alignRange;
            this.maxLift = maxLift;
            this.configuredCruiseY = configuredCruiseY;
            this.landingJump = landingJump;
            this.jumpTicks = jumpTicks;
            this.burstTicks = burstTicks;
            this.recoverTicks = recoverTicks;
            this.timeoutTicks = timeoutTicks;
            this.stuckTicks = stuckTicks;
            this.label = label;
            this.future = future;
        }

        private String tag() {
            return "AirJump " + label;
        }

        private void stopHorizontal(ClientPlayerEntity p) {
            ScriptSpeedControl.clear();
            try {
                Vec3d v = p.getVelocity();
                p.setVelocity(0, v.y, 0);
            } catch (Throwable ignored) {
            }
        }

        private void finish(boolean reached) {
            ScriptSpeedControl.clear();
            if (!future.isDone()) future.complete(reached);
        }

        private static String f(double v) {
            return String.format(java.util.Locale.ROOT, "%.2f", v);
        }

        private static double maxSurfaceAlongLine(ClientWorld w, double x0, double z0, double x1, double z1) {
            // sample finely and also check columns around the flight line (player width/block
            // edges) so the cruise altitude clears the edges of blocks we pass over, not just the
            // centre line. This prevents skimming/clipping block edges during Air-Jump roaming.
            double dx = x1 - x0, dz = z1 - z0;
            double dist = Math.sqrt(dx * dx + dz * dz);
            int steps = Math.max(1, (int) Math.ceil(dist / 0.35));
            double max = -1;
            double[] offX = {0.0, 0.42, -0.42, 0.0, 0.0, 0.30, 0.30, -0.30, -0.30};
            double[] offZ = {0.0, 0.0, 0.0, 0.42, -0.42, 0.30, -0.30, 0.30, -0.30};
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                double px = x0 + dx * t;
                double pz = z0 + dz * t;
                for (int k = 0; k < offX.length; k++) {
                    int x = (int) Math.floor(px + offX[k]);
                    int z = (int) Math.floor(pz + offZ[k]);
                    int top = WorldApi.surfaceYAt(w, x, z);
                    if (top > max) max = top;
                }
            }
            return max;
        }

        /**
         * Highest solid obstacle directly ahead of the player along the flight direction, capped at
         * the current flight ceiling. Only consulted when the player actually collides while
         * cruising, so normal flights keep their terrain-planned cruise height (no automatic extra
         * height).
         */
        private double obstacleTopAhead(ClientWorld w, ClientPlayerEntity p, double targetX, double targetZ, double ceilingY) {
            double dx = targetX - p.getX();
            double dz = targetZ - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);
            if (hd < 0.01) return p.getY();

            double ux = dx / hd;
            double uz = dz / hd;
            double px = -uz;
            double pz = ux;
            double[] dists = {0.7, 1.2, 1.8, 2.4};
            double[] sides = {0.0, 0.45, -0.45, 0.8, -0.8};
            int yMin = (int) Math.floor(p.getY()) - 1;
            int yMax = (int) Math.min(Math.ceil(ceilingY + 2.0), w.getTopY() - 1);
            double top = p.getY();

            for (double dist : dists) {
                for (double side : sides) {
                    int bx = (int) Math.floor(p.getX() + ux * dist + px * side);
                    int bz = (int) Math.floor(p.getZ() + uz * dist + pz * side);
                    for (int y = yMax; y >= yMin; y--) {
                        BlockPos pos = new BlockPos(bx, y, bz);
                        var state = w.getBlockState(pos);
                        if (state.isAir()) continue;
                        if (state.getCollisionShape(w, pos).isEmpty()) continue;
                        if (y > top) top = y;
                        break;
                    }
                }
            }
            return top;
        }

        private void jumpControl(ClientPlayerEntity p, boolean wantJump) {
            if (recovering) {
                if (recoverLeft > 0) recoverLeft--;
                if (recoverLeft <= 0 || p.isOnGround()) {
                    recovering = false;
                    floatingTicks = 0;
                    cooldown = 0;
                }
                return;
            }
            if (cooldown > 0) cooldown--;
            if (floatingTicks >= burstTicks) {
                recovering = true;
                recoverLeft = recoverTicks;
                return;
            }
            if (wantJump && cooldown <= 0) {
                p.jump();
                cooldown = jumpTicks;
                floatingTicks++;
            } else if (p.getVelocity().y > 0.12) {
                floatingTicks++;
            } else {
                floatingTicks = 0;
            }
        }

        @Override
        public boolean tick() {
            if (future.isDone()) {
                ScriptSpeedControl.clear();
                return false;
            }

            if (runtime.isCancelled() || runtime.isFinished()) {
                if (mc.player != null) stopHorizontal(mc.player);
                finish(false);
                return false;
            }

            ClientWorld w = mc.world;
            ClientPlayerEntity p = mc.player;
            if (w == null || p == null || p.isDead()) {
                finish(false);
                return false;
            }

            if (runtime.isPaused()) {
                stopHorizontal(p);
                return true;
            }

            if (ticks >= timeoutTicks) {
                stopHorizontal(p);
                ScriptLog.info(tag() + " timed out at (" + f(p.getX()) + "," + f(p.getY()) + "," + f(p.getZ()) + ").");
                finish(false);
                return false;
            }
            ticks++;

            if (!initialized) {
                targetX = Math.floor(target.x) + 0.5;
                targetZ = Math.floor(target.z) + 0.5;
                dropY = target.y;
                pathMaxSurface = maxSurfaceAlongLine(w, p.getX(), p.getZ(), targetX, targetZ);
                double auto = Math.max(dropY + 2.0, pathMaxSurface + 2.5);
                cruiseY = configuredCruiseY != null ? configuredCruiseY : auto;
                maxCruiseY = Math.max(cruiseY, Math.max(p.getY(), dropY)) + maxLift;
                initialized = true;
                ScriptLog.info(tag() + ": target=(" + f(targetX) + "," + f(dropY) + "," + f(targetZ) + "), start=(" + f(p.getX()) + "," + f(p.getY()) + "," + f(p.getZ()) + "), pathMaxSurface=" + f(pathMaxSurface) + ", cruiseY=" + f(cruiseY) + ", maxCruiseY=" + f(maxCruiseY) + ", landingJump=" + landingJump + ", speed=" + f(speed) + " b/t.");
            }

            // Never fly into a cave/covered area: abort and let the script's cave-escape logic run.
            if (WorldApi.isPlayerUnderground(w, p) || WorldApi.isPlayerCoveredUnderground(w, p)) {
                stopHorizontal(p);
                ScriptLog.info(tag() + " aborted: player entered a cave/covered underground area.");
                finish(false);
                return false;
            }

            if (stuckTicks > 0) {
                if (!hasProgressAnchor) {
                    progressX = p.getX();
                    progressY = p.getY();
                    progressZ = p.getZ();
                    hasProgressAnchor = true;
                    noProgressTicks = 0;
                }
                double progress = Math.sqrt((p.getX() - progressX) * (p.getX() - progressX)
                    + (p.getY() - progressY) * (p.getY() - progressY)
                    + (p.getZ() - progressZ) * (p.getZ() - progressZ));
                if (progress >= 0.9) {
                    progressX = p.getX();
                    progressY = p.getY();
                    progressZ = p.getZ();
                    noProgressTicks = 0;
                } else if (++noProgressTicks >= stuckTicks) {
                    stopHorizontal(p);
                    ScriptLog.info(tag() + " stuck near (" + f(p.getX()) + "," + f(p.getY()) + "," + f(p.getZ()) + ") for " + noProgressTicks + " tick(s); aborting so the script can switch movement mode.");
                    finish(false);
                    return false;
                }
            }

            double dx = targetX - p.getX();
            double dz = targetZ - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);

            if (AIR_DEBUG) {
                debugTicks++;
                float before = p.getYaw();
                float desired = hd > 0.001 ? (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) : before;
                double yawErr = debugLastYawSet == Float.NaN ? 0 : Math.abs(MathHelper.wrapDegrees(before - debugLastYawSet));
                IBaritone dbgBt = BaritoneAPI.getProvider().getPrimaryBaritone();
                boolean dbgPathing = dbgBt != null && dbgBt.getPathingBehavior().isPathing();
                boolean dbgGoal = dbgBt != null && dbgBt.getCustomGoalProcess().isActive();
                boolean dbgExec = dbgBt != null && dbgBt.getPathingBehavior().getCurrent() != null;
                MeteorClient.LOG.info("[AirJumpPickup] tick={} pos=({},{},{}) yawBefore={} yawSetPrev={} yawWanted={} yawErr={} hd={} vy={} onGround={} coll={} descending={} cruiseY={} targetY={} baritone(pathing={},goal={},exec={})",
                    debugTicks, f(p.getX()), f(p.getY()), f(p.getZ()), f(before), f(debugLastYawSet), f(desired), f(yawErr),
                    f(hd), f(p.getVelocity().y), p.isOnGround(), p.horizontalCollision, descending, f(cruiseY), f(dropY), dbgPathing, dbgGoal, dbgExec);
                if (yawErr > 5.0) MeteorClient.LOG.warn("[AirJumpPickup] YAW-OVERRIDE before={} wasSet={} diff={} baritone(pathing={},goal={},exec={})", f(before), f(debugLastYawSet), f(yawErr), dbgPathing, dbgGoal, dbgExec);
            }

            if (!descending) {
                if (hd <= alignRange) {
                    descending = true;
                    ScriptLog.info(tag() + ": aligned at XZ (" + f(p.getX()) + "," + f(p.getZ()) + "), hd=" + f(hd) + "; descending from y=" + f(p.getY()) + " (targetY=" + f(dropY) + ").");
                } else {
                    // Straight-line shortest XZ route: steer directly at the drop block centre.
                    double step = Math.min(speed, Math.max(0.02, hd * 0.5));
                    double vx = dx / hd * step;
                    double vz = dz / hd * step;
                    float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                    // freeze the view in the final approach so collisions/edge contact cannot
                    // flip the desired yaw and cause camera spasms.
                    // also freeze while touching an edge and rate-limit/deadband yaw changes
                    // during cruise; velocity is applied directly from (dx,dz), so smoothing the
                    // camera does not change the flight line.
                    if (hd > 0.6 && !p.horizontalCollision) {
                        debugLastYawSet = applyAirYaw(p, yaw, debugLastYawSet);
                    }

                    // Terrain ahead higher than the planned cruise: only when the player ACTUALLY
                    // collides while cruising, measure the obstacle ahead and raise the cruise
                    // altitude just enough to clear its top (+2.5). Unobstructed flights never raise
                    // above the normal terrain-planned cruise height; the ceiling (maxCruiseY) only
                    // limits how far a real blocker can lift the path.
                    if (p.horizontalCollision && ticks > 3 && cruiseY < maxCruiseY && ticks - lastLiftTick >= 2) {
                        double obstacle = obstacleTopAhead(w, p, targetX, targetZ, maxCruiseY);
                        boolean obstacleReachesCruise = obstacle >= cruiseY - 0.6;
                        if (obstacleReachesCruise || p.getY() >= cruiseY - 0.85) {
                            double old = cruiseY;
                            double needed = Math.max(cruiseY + 1.5, obstacle + 2.5);
                            cruiseY = Math.min(maxCruiseY, needed);
                            lastLiftTick = ticks;
                            if (cruiseY > old + 0.01) {
                                ScriptLog.info(tag() + ": terrain blocking ahead at y=" + f(p.getY()) + " (obstacle top=" + f(obstacle) + "), raising cruiseY " + f(old) + " -> " + f(cruiseY) + " (max " + f(maxCruiseY) + ").");
                            }
                        }
                    }

                    // Any edge collision during cruise stops horizontal push and climbs; pushing
                    // into the edge for several ticks before raising the cruise height causes a
                    // brief stop and camera jitter.
                    boolean blockedNow = p.horizontalCollision;
                    boolean wantJump = p.getY() < cruiseY - 0.15 || blockedNow;
                    jumpControl(p, wantJump);
                    if (blockedNow) {
                        vx = 0;
                        vz = 0;
                    }
                    // Apply in PlayerMoveEvent after Speed so airborne speed works with Speed on.
                    ScriptSpeedControl.setAirVelocity(vx, vz);
                    p.setVelocity(vx, p.getVelocity().y, vz);
                    return true;
                }
            }

            // Descend phase: stop horizontal motion, stay centred, and land.
            double vx = 0, vz = 0;
            if (hd > 0.08) {
                double step = Math.min(0.10, Math.max(0.01, hd * 0.5));
                vx = dx / hd * step;
                vz = dz / hd * step;
            }

            int top = WorldApi.surfaceYAt(w, p.getBlockX(), p.getBlockZ());
            double groundY = top >= 0 ? top + 1.0 : p.getY();

            if (landingJump && !landingJumpDone && !p.isOnGround() && p.getVelocity().y < 0 && p.getY() - groundY <= 1.7) {
                p.jump();
                landingJumpDone = true;
                ScriptLog.info(tag() + ": landing jump at y=" + f(p.getY()) + " (" + f(p.getY() - groundY) + " above groundY=" + f(groundY) + ") to reset fall damage.");
            }

            if (p.isOnGround()) {
                stopHorizontal(p);
                ScriptLog.info(tag() + ": landed at (" + f(p.getX()) + "," + f(p.getY()) + "," + f(p.getZ()) + "), hd=" + f(hd) + ", landingJump=" + landingJumpDone + ", landingJumpAllowed=" + landingJump + ".");
                finish(true);
                return false;
            }

            ScriptSpeedControl.setAirVelocity(vx, vz);
            p.setVelocity(vx, p.getVelocity().y, vz);
            return true;
        }
    }

    private Object moveToBlock(BlockPos target, double range, long timeoutTicks) {
        return moveTo(List.of(new PosValue(target), range, timeoutTicks));
    }

    /** Goal that is satisfied when the player is within {@code range} blocks horizontally of (x, z). */
    private static final class GoalNearXZ implements Goal {
        private final int x;
        private final int z;
        private final int range;

        GoalNearXZ(int x, int z, int range) {
            this.x = x;
            this.z = z;
            this.range = range;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            long dx = x - this.x;
            long dz = z - this.z;
            return dx * dx + dz * dz <= (long) range * range;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return GoalXZ.calculate(x - this.x, z - this.z);
        }
    }

    /** One client-thread snapshot of movement state. */
    private record MoveSnapshot(boolean inGoal, boolean active, boolean sand, boolean underground, boolean cave, double x, double y, double z) {}

    /** Helper that performs the asynchronous wait on the script thread while Baritone paths. */
    private final class MoveSession {
        final IBaritone baritone;
        final Settings settings;
        final Goal goal;
        final BlockPos targetPos;
        final long timeoutTicks;
        final double range;
        final double sandStopReach;
        final int stallTicks;
        final double speed;
        final boolean allowUnderground;
        boolean oldAllowBreak, oldAllowPlace, oldAllowParkourPlace;

        MoveSession(IBaritone baritone, Settings settings, Goal goal, BlockPos targetPos, double range, long timeoutTicks, double sandStopReach, int stallTicks, double speed, boolean allowUnderground) {
            this.baritone = baritone;
            this.settings = settings;
            this.goal = goal;
            this.targetPos = targetPos;
            this.timeoutTicks = timeoutTicks;
            this.range = range;
            this.sandStopReach = sandStopReach;
            this.stallTicks = stallTicks;
            this.speed = speed;
            this.allowUnderground = allowUnderground;
        }

        Object run() {
            boolean started = false;
            boolean reached = false;
            boolean stoppedAtSand = false;
            boolean abortedUnderground = false;
            Boolean allowedToStart = api.client(() -> {
                ClientPlayerEntity p = player();
                if (p.isDead()) throw new ScriptRuntimeError("Player is dead");
                // Regular (surface) movement must never start while the player is already in a
                // cave/covered area: callers first escape to open sky. Escape/exit walks pass
                // allowUnderground=true so they may start and finish underground.
                if (!allowUnderground && mc.world != null
                    && (WorldApi.isPlayerUnderground(mc.world, p) || WorldApi.isPlayerCoveredUnderground(mc.world, p))) return false;
                oldAllowBreak = settings.allowBreak.value;
                oldAllowPlace = settings.allowPlace.value;
                oldAllowParkourPlace = settings.allowParkourPlace.value;
                settings.allowBreak.value = false;
                settings.allowPlace.value = false;
                settings.allowParkourPlace.value = false;
                if (speed > 0) ScriptSpeedControl.beginBaritone(speed);
                baritone.getCustomGoalProcess().setGoalAndPath(goal);
                return true;
            });
            if (!Boolean.TRUE.equals(allowedToStart)) {
                ScriptLog.info("Movement not started: player is underground/in a cave; escaping to open sky first.");
                return false;
            }
            started = true;
            try {

                long start = api.manager().getClientTicks();
                long pausedAtStart = api.runtime().getPausedTicks();
                int idleTicks = 0;
                ScriptRuntime runtime = api.runtime();

                long lastMoveTick = start;
                double lastX = 0, lastY = 0, lastZ = 0;
                boolean hasPos = false;
                boolean hasMoved = false;
                double anchorX = 0, anchorZ = 0;
                long anchorTick = start;
                boolean hasAnchor = false;

                while (true) {
                    runtime.checkCancelled();
                    // callOnClient blocks while scripts are paused by Baritone; timeout subtracts
                    // paused ticks so a #pause does not expire a movement.
                    MoveSnapshot state = api.client(() -> {
                        ClientPlayerEntity p = player();
                        if (p.isDead()) throw new ScriptRuntimeError("Player died while moving");
                        boolean inGoal = goal.isInGoal(p.getBlockPos());
                        boolean active = baritone.getPathingBehavior().isPathing()
                            || baritone.getPathingBehavior().getInProgress().isPresent()
                            || baritone.getCustomGoalProcess().isActive();
                        boolean sand = sandStopReach > 0 && WorldApi.hasReachableSurfaceSand(sandStopReach);
                        boolean underground = mc.world != null && WorldApi.isPlayerUnderground(mc.world, p);
                        boolean cave = mc.world != null && WorldApi.isPlayerCoveredUnderground(mc.world, p);
                        return new MoveSnapshot(inGoal, active, sand, underground, cave, p.getX(), p.getY(), p.getZ());
                    });

                    if (!allowUnderground && (state.underground || state.cave)) {
                        ScriptLog.info("Movement aborted: player entered a cave/covered underground area; stopping here instead of going deeper.");
                        abortedUnderground = true;
                        break;
                    }
                    if (state.inGoal) {
                        reached = true;
                        break;
                    }
                    if (state.sand) {
                        // Eligible surface sand is now inside reach: stop pathing and let the
                        // caller enter the mining phase immediately.
                        reached = true;
                        stoppedAtSand = true;
                        break;
                    }

                    long now = api.manager().getClientTicks();

                    // Track per-tick movement (for both the classic stall check and the
                    // net-progress check below).
                    if (!hasPos) {
                        lastX = state.x;
                        lastY = state.y;
                        lastZ = state.z;
                        lastMoveTick = now;
                        hasPos = true;
                    } else {
                        double dx = state.x - lastX;
                        double dy = state.y - lastY;
                        double dz = state.z - lastZ;
                        if (dx * dx + dy * dy + dz * dz > 0.09) {
                            lastX = state.x;
                            lastY = state.y;
                            lastZ = state.z;
                            lastMoveTick = now;
                            hasMoved = true;
                        }
                    }

                    // Net-progress check: oscillating across a block boundary keeps the per-tick
                    // "moved" check happy forever, so also measure net displacement from an anchor.
                    // If the player makes no net progress for a window, stop the movement so the
                    // caller can fall back (Air-Jump/etc.). Speed is never modified or disabled.
                    if (!hasAnchor) {
                        anchorX = state.x;
                        anchorZ = state.z;
                        anchorTick = now;
                        hasAnchor = true;
                    } else {
                        double net = Math.hypot(state.x - anchorX, state.z - anchorZ);
                        if (net > 1.2) {
                            anchorX = state.x;
                            anchorZ = state.z;
                            anchorTick = now;
                        } else if (hasMoved) {
                            long window = Math.max(24, stallTicks > 0 ? stallTicks : 32);
                            if (now - anchorTick >= window) {
                                ScriptLog.info("Movement made no net progress for " + window + " tick(s); stopping so the caller can fall back (speed is not modified).");
                                break;
                            }
                        }
                    }

                    if (stallTicks > 0 && now - lastMoveTick >= stallTicks) break;

                    if (!state.active) {
                        idleTicks++;
                        if (idleTicks >= 20) break;
                    } else {
                        idleTicks = 0;
                    }

                    long activeElapsed = now - start - (runtime.getPausedTicks() - pausedAtStart);
                    // timeoutTicks <= 0 means no time limit: normal roaming is governed by progress
                    // and stuck handling instead of a hard timeout.
                    if (timeoutTicks > 0 && activeElapsed >= timeoutTicks) break;
                    runtime.sleepTicks(1);
                }

            } finally {
                // Always release the Speed override, including cancellation and #stop.
                ScriptSpeedControl.clear();
                final boolean wasReached = reached;
                final boolean wasStarted = started;
                final boolean wasStoppedAtSand = stoppedAtSand;
                // Cleanup must run even when the runtime was cancelled mid-walk: callOnClient
                // throws when cancelled, which would leave Baritone walking and its
                // allowBreak/allowPlace settings changed.
                api.runtime().callOnClientCleanup(() -> {
                    if (!wasReached || wasStoppedAtSand) {
                        try {
                            ScriptMovement.cancel(mc);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (wasStarted) {
                        settings.allowBreak.value = oldAllowBreak;
                        settings.allowPlace.value = oldAllowPlace;
                        settings.allowParkourPlace.value = oldAllowParkourPlace;
                    }
                    return null;
                });
            }

            if (!reached && !abortedUnderground) {
                // One last check: GoalNear may count block positions, and the player might be just outside.
                try {
                    Boolean closeEnough = api.runtime().callOnClientCleanup(() -> {
                        ClientPlayerEntity p = player();
                        if (goal instanceof GoalNear) return goal.isInGoal(p.getBlockPos()) || p.getPos().distanceTo(Vec3d.ofCenter(targetPos)) <= range + 0.75;
                        return goal.isInGoal(p.getBlockPos());
                    });
                    reached = closeEnough != null && closeEnough;
                } catch (Exception ignored) {
                }
            }

            return reached;
        }
    }

    @Override
    public String scriptType() {
        return "player";
    }

    @Override
    public String scriptDisplay() {
        return "player";
    }
}
