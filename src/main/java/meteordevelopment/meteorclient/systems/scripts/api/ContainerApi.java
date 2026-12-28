/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.utils.ScreenLayering;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DropperBlock;
import net.minecraft.block.HopperBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.screen.Generic3x3ContainerScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.HopperScreenHandler;
import net.minecraft.screen.HorseScreenHandler;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Implementation of the {@code container} script namespace. */
public final class ContainerApi implements ScriptHostValue {
    private final ScriptApi api;

    public ContainerApi(ScriptApi api) {
        this.api = api;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
        return mc.player;
    }

    private static void closeHandlerIfNeeded() {
        ClientPlayerEntity p = player();
        if (p.currentScreenHandler != null && !(p.currentScreenHandler instanceof PlayerScreenHandler)) {
            p.closeHandledScreen();
        }
    }

    private static boolean allowedHandler(ScreenHandler handler) {
        return handler instanceof GenericContainerScreenHandler
            || handler instanceof ShulkerBoxScreenHandler
            || handler instanceof HorseScreenHandler
            || handler instanceof HopperScreenHandler
            || handler instanceof Generic3x3ContainerScreenHandler;
    }

    private static String kindOfBlock(Block block) {
        if (block instanceof ChestBlock) return "chest";
        if (block instanceof BarrelBlock) return "barrel";
        if (block instanceof ShulkerBoxBlock) return "shulker_box";
        if (block instanceof HopperBlock) return "hopper";
        if (block instanceof DispenserBlock) return "dispenser";
        if (block instanceof DropperBlock) return "dropper";
        return null;
    }

    private static String kindOfHandler(ScreenHandler handler) {
        if (handler instanceof HorseScreenHandler) return "entity_chest";
        if (handler instanceof ShulkerBoxScreenHandler) return "shulker_box";
        if (handler instanceof HopperScreenHandler) return "hopper";
        if (handler instanceof Generic3x3ContainerScreenHandler) return "dispenser";
        return "container";
    }

    private ContainerValue waitForContainer(String kindHint, BlockPos blockPos, Entity entity, long timeoutTicks) {
        long start = api.manager().getClientTicks();
        while (true) {
            api.runtime().checkCancelled();

            ContainerValue value = api.client(() -> {
                ClientPlayerEntity p = player();
                ScreenHandler handler = p.currentScreenHandler;
                if (handler == null || handler instanceof PlayerScreenHandler) return null;
                if (!ScreenLayering.isHandledScreenVisible()) return null;
                if (!allowedHandler(handler)) {
                    throw new ScriptRuntimeError("Unexpected screen opened: " + handler.getClass().getSimpleName());
                }
                api.runtime().markScriptScreen(handler.syncId);
                return new ContainerValue(api, handler, kindHint != null ? kindHint : kindOfHandler(handler), blockPos, entity);
            });

            if (value != null) {
                api.runtime().sleepTicks(2);
                return value;
            }

            if (api.manager().getClientTicks() - start >= timeoutTicks) {
                api.client(() -> {
                    closeHandlerIfNeeded();
                    return null;
                });
                throw new ScriptRuntimeError("Timed out waiting for " + (blockPos != null ? "container at " + blockPos.toShortString() : "entity container") + " to open (blocked, too far, or not a container?)");
            }

            api.runtime().sleepTicks(1);
        }
    }

    private Object open(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("container.open(posOrEntity, opts?) expects a block position or an entity");
        Object target = args.get(0);
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "container.open(opts)") : Map.of();
        long timeout = opts.containsKey("timeoutTicks") ? ScriptValues.toLong(opts.get("timeoutTicks"), "timeoutTicks") : 60L;

        if (target instanceof PosValue pv) return openBlock(pv.pos, timeout);
        if (target instanceof EntityValue ev) return openEntity(ev.entity(), timeout);
        throw new ScriptRuntimeError("container.open: expected a block position or entity, got " + ScriptValues.typeName(target));
    }

    public ContainerValue openBlock(BlockPos pos, long timeoutTicks) {
        // Close any handler that is already open first.
        api.client(() -> {
            closeHandlerIfNeeded();
            return null;
        });
        api.runtime().sleepTicks(2);

        String kind = api.client(() -> {
            if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
            if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");

            BlockState state = mc.world.getBlockState(pos);
            String k = kindOfBlock(state.getBlock());
            if (k == null) throw new ScriptRuntimeError("Block at " + pos.toShortString() + " is not a container (" + ScriptValues.blockId(state.getBlock()) + ")");

            ClientPlayerEntity p = mc.player;
            if (p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5 + 0.05) {
                throw new ScriptRuntimeError("Container at " + pos.toShortString() + " is out of reach (move closer)");
            }

            Direction face = ScriptValues.directionTowardPlayer(pos);
            Vec3d hit = Vec3d.ofCenter(pos).add(face.getOffsetX() * 0.49, face.getOffsetY() * 0.49, face.getOffsetZ() * 0.49);
            // Opening a container is a block use: it must happen while NOT sneaking, otherwise
            // the held item would be placed. Restore the player's original state afterwards.
            var result = SneakUtils.callWithSneak(false,
                () -> mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, face, pos, false)));
            if (result == ActionResult.FAIL) throw new ScriptRuntimeError("Failed to interact with container at " + pos.toShortString());
            if (result.isAccepted()) p.swingHand(Hand.MAIN_HAND);
            return k;
        });

        return waitForContainer(kind, pos, null, timeoutTicks);
    }

    private ContainerValue openEntity(Entity entity, long timeoutTicks) {
        api.client(() -> {
            closeHandlerIfNeeded();
            return null;
        });
        api.runtime().sleepTicks(2);

        String kind = api.client(() -> {
            if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
            if (!entity.isAlive()) throw new ScriptRuntimeError("Entity is not alive");
            ClientPlayerEntity p = mc.player;
            if (p.getEyePos().squaredDistanceTo(entity.getPos().add(0, entity.getHeight() / 2, 0)) > 4.5 * 4.5 + 0.5) {
                throw new ScriptRuntimeError("Entity is out of reach (move closer)");
            }
            // Donkeys, mules, llamas and horses only open their inventory when the player is
            // sneaking; a normal right click would mount them instead. Non-horse entities are
            // interacted with without sneaking. The player's original sneak state is restored
            // right after the interaction packet.
            boolean horse = entity instanceof AbstractHorseEntity;
            var result = SneakUtils.callWithSneak(horse,
                () -> mc.interactionManager.interactEntity(p, entity, Hand.MAIN_HAND));
            if (result == ActionResult.FAIL) throw new ScriptRuntimeError("Failed to interact with entity");
            if (result.isAccepted()) p.swingHand(Hand.MAIN_HAND);
            return "entity_chest";
        });

        return waitForContainer(kind, null, entity, timeoutTicks);
    }

    private Object close() {
        api.client(() -> {
            closeHandlerIfNeeded();
            return null;
        });
        api.runtime().sleepTicks(2);
        return null;
    }

    /** Returns the currently open container, or null when none is open (used by craft/others). */
    public ScreenHandler currentHandlerOrNull() {
        return api.client(() -> {
            ClientPlayerEntity p = player();
            ScreenHandler handler = p.currentScreenHandler;
            if (handler == null || handler instanceof PlayerScreenHandler) return null;
            return ScreenLayering.isHandledScreenVisible() ? handler : null;
        });
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "open" -> (ScriptNativeFunction) (args, c) -> open(args);
            case "openBlock" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.openBlock(pos, timeoutTicks?) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "container.openBlock");
                long timeout = args.size() > 1 ? ScriptValues.toLong(args.get(1), "timeoutTicks") : 60L;
                return openBlock(pos, timeout);
            };
            case "openEntity" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.openEntity(entity, timeoutTicks?) expects an entity");
                if (!(args.get(0) instanceof EntityValue ev)) throw new ScriptRuntimeError("container.openEntity: expected an entity");
                long timeout = args.size() > 1 ? ScriptValues.toLong(args.get(1), "timeoutTicks") : 60L;
                return openEntity(ev.entity(), timeout);
            };
            case "close" -> (ScriptNativeFunction) (args, c) -> close();
            case "isOpen" -> (ScriptNativeFunction) (args, c) -> currentHandlerOrNull() != null;
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on container (available: open(), openBlock(), openEntity(), close(), isOpen())");
        };
    }

    @Override
    public String scriptType() {
        return "containerApi";
    }

    @Override
    public String scriptDisplay() {
        return "container";
    }
}
