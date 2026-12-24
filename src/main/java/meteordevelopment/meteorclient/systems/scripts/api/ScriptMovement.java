/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.util.math.Vec3d;

/**
 * Movement cleanup shared by script deactivation, errors and {@code player.stopMoving()}.
 *
 * <p>Script movement is driven by Baritone, which keeps walking until its current path is
 * cancelled. Cancelling the script thread alone is not enough (and the old cleanup ran through
 * {@code callOnClient}, which immediately threw once the runtime was cancelled), so deactivation
 * left the player walking. This helper cancels Baritone, clears its forced keys, releases the
 * local movement input and stops horizontal momentum.</p>
 */
public final class ScriptMovement {
    private ScriptMovement() {}

    public static void cancel(MinecraftClient mc) {
        // Stop any script Speed override immediately, even when the script is cancelled before its
        // movement helper gets to its finally block.
        ScriptSpeedControl.clear();
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            try {
                baritone.getPathingBehavior().cancelEverything();
            } catch (Throwable ignored) {
            }
            try {
                baritone.getInputOverrideHandler().clearAllKeys();
            } catch (Throwable ignored) {
            }
            try {
                if (baritone.getCustomGoalProcess().isActive()) baritone.getCustomGoalProcess().onLostControl();
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }

        ClientPlayerEntity player = mc.player;
        if (player == null) return;

        try {
            if (mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
        } catch (Throwable ignored) {
        }

        try {
            if (player.input != null) {
                player.input.pressingForward = false;
                player.input.pressingBack = false;
                player.input.pressingLeft = false;
                player.input.pressingRight = false;
                player.input.jumping = false;
                player.input.movementForward = 0;
                player.input.movementSideways = 0;
            }

            if (player.isSprinting()) {
                player.setSprinting(false);
                if (player.networkHandler != null) {
                    player.networkHandler.sendPacket(new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
                }
            }

            Vec3d velocity = player.getVelocity();
            if (velocity.x != 0 || velocity.z != 0) {
                player.setVelocity(0, velocity.y, 0);
            }
        } catch (Throwable ignored) {
        }
    }
}
