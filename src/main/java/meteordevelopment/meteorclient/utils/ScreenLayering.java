/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils;

import meteordevelopment.meteorclient.gui.WidgetScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Keeps a Meteor {@link WidgetScreen} visible on top of a vanilla {@link HandledScreen}
 * (container, inventory, crafting table, ...) instead of letting the container screen replace it.
 *
 * <p>The handled screen is rendered underneath the Meteor screen. Escape closes the Meteor screen
 * first and reveals the handled screen; a handled screen closing on its own (script, E key, server)
 * only removes the background layer and leaves the Meteor screen open. F3-style other screens are
 * not layered.</p>
 */
public final class ScreenLayering {
    private static boolean closingHandledScreen;

    private ScreenLayering() {}

    /** Marks that the vanilla closeHandledScreen/closeScreen path is running (so setScreen(null) is not a GUI close). */
    public static void beginHandledScreenClose() {
        closingHandledScreen = true;
    }

    public static void endHandledScreenClose() {
        closingHandledScreen = false;
    }

    private static boolean consumeHandledScreenClose() {
        boolean value = closingHandledScreen;
        closingHandledScreen = false;
        return value;
    }

    /** The handled screen currently visible, either current or layered underneath a WidgetScreen. */
    public static HandledScreen<?> visibleHandledScreen() {
        MinecraftClient client = mc;
        if (client == null) return null;
        if (client.currentScreen instanceof HandledScreen<?> handled) return handled;
        if (client.currentScreen instanceof WidgetScreen widget && widget.getBackgroundScreen() instanceof HandledScreen<?> handled) return handled;
        return null;
    }

    public static boolean isHandledScreenVisible() {
        return visibleHandledScreen() != null;
    }

    /** Attaches and initializes a handled screen underneath the given Meteor screen. */
    public static void attachBackground(WidgetScreen top, HandledScreen<?> handled) {
        MinecraftClient client = mc;
        if (client == null) return;
        top.setBackgroundScreen(handled);
        handled.onDisplayed();
        handled.init(client, client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight());
    }

    /**
     * Called at the head of MinecraftClient.setScreen. Returns true when the vanilla replacement
     * must be cancelled because the screen was handled by the layering rules.
     */
    public static boolean interceptSetScreen(Screen next) {
        // A normal (non-quickPlay) launch calls setScreen inside MinecraftClient.<init> before
        // MeteorClient.mc is assigned; never dereference it during that early startup call.
        MinecraftClient client = mc;
        if (client == null) return false;
        if (!(client.currentScreen instanceof WidgetScreen top) || top.isClosed()) return false;
        boolean handledClose = consumeHandledScreenClose();

        if (next instanceof HandledScreen<?> handled) {
            attachBackground(top, handled);
            return true;
        }

        if (next == null) {
            if (top.getBackgroundScreen() == null) return false;

            if (handledClose) {
                // The underlying container/inventory was closed (script, E key, server): keep the
                // Meteor GUI open and just drop the now-closed background layer.
                top.clearBackgroundScreen();
                return true;
            }

            // The Meteor GUI itself is closing via setScreen(null) (close button or similar):
            // let its normal close path run; removed() restores the handled screen underneath.
            top.close();
            return true;
        }

        if (next instanceof WidgetScreen nextWidget) {
            // Navigating from one Meteor screen to another keeps the container underneath.
            Screen background = top.takeBackgroundScreen();
            if (background != null) nextWidget.setBackgroundScreen(background);
            return false;
        }

        return false;
    }
}
