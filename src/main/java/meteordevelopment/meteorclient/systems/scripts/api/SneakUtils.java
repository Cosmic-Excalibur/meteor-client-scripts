/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;

import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Temporary sneak control for scripted interactions.
 *
 * <p>Vanilla decides whether a block interaction uses the block or places the held item based on the
 * player's sneak state: while sneaking the block's own use action is skipped and the held block is
 * placed; while not sneaking the block's use action (lever, trapdoor, chest, ...) runs first. There
 * is no packet flag to override that, so we set the state for the interaction packet and restore the
 * player's original state right afterwards.</p>
 *
 * <p>ClientPlayerEntity.isSneaking() reads input.sneaking, therefore both input.sneaking and the
 * entity flag must be set, and the server has to be told with PRESS/RELEASE_SHIFT_KEY (the packets
 * are ordered before/after the interaction packet).</p>
 */
public final class SneakUtils {
    private SneakUtils() {}

    public static boolean isSneaking(ClientPlayerEntity player) {
        if (player == null) return false;
        return player.input != null ? player.input.sneaking : player.isSneaking();
    }

    /** Sets the client + server sneak state. Does not send a packet when the state is already correct. */
    public static void set(ClientPlayerEntity player, boolean sneaking) {
        if (player == null) return;

        boolean before = isSneaking(player);
        if (player.input != null) player.input.sneaking = sneaking;
        player.setSneaking(sneaking);

        if (before != sneaking && player.networkHandler != null) {
            player.networkHandler.sendPacket(new ClientCommandC2SPacket(player, sneaking
                ? ClientCommandC2SPacket.Mode.PRESS_SHIFT_KEY
                : ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
        }
    }

    /** Runs {@code action} with the desired sneak state and restores the previous state afterwards. */
    public static void runWithSneak(boolean sneaking, Runnable action) {
        ClientPlayerEntity player = mc.player;
        if (player == null) {
            action.run();
            return;
        }

        boolean before = isSneaking(player);
        boolean changed = before != sneaking;
        if (changed) set(player, sneaking);
        try {
            action.run();
        } finally {
            if (changed) set(player, before);
        }
    }

    /** Same as {@link #runWithSneak(boolean, Runnable)} but returns the action's result. */
    public static <T> T callWithSneak(boolean sneaking, Supplier<T> action) {
        ClientPlayerEntity player = mc.player;
        if (player == null) return action.get();

        boolean before = isSneaking(player);
        boolean changed = before != sneaking;
        if (changed) set(player, sneaking);
        try {
            return action.get();
        } finally {
            if (changed) set(player, before);
        }
    }
}
