/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets.input;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.marker.Marker;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import static meteordevelopment.meteorclient.MeteorClient.mc;
import static meteordevelopment.meteorclient.utils.Utils.canUpdate;

public class WBlockPosEdit extends WHorizontalList {
    public Runnable action;
    public Runnable actionOnRelease;

    private WTextBox textBoxX, textBoxY, textBoxZ;

    private Screen previousScreen;

    private BlockPos value;
    private BlockPos lastValue;

    private boolean clicking;

    public WBlockPosEdit(BlockPos value) {
        this.value = value;
    }

    @Override
    public void init() {
        addTextBox();

        if (canUpdate()) {
            WButton click = add(theme.button("Click")).expandX().widget();
            click.action = () -> {
                String sb = "Click!\n" + "Right click to pick a new position.\n" +
                    "Left click to cancel.";
                Modules.get().get(Marker.class).info(sb);

                clicking = true;
                MeteorClient.EVENT_BUS.subscribe(this);
                previousScreen = mc.currentScreen;
                mc.setScreen(null);
            };

            WButton here = add(theme.button("Set Here")).expandX().widget();
            here.action = () -> {
                lastValue = value;
                set(new BlockPos(mc.player.getBlockPos()));
                newValueCheck();

                clear();
                init();
            };
        }
    }

    @EventHandler
    private void onStartBreakingBlock(StartBreakingBlockEvent event) {
        if (clicking) {
            clicking = false;
            event.cancel();
            MeteorClient.EVENT_BUS.unsubscribe(this);
            mc.setScreen(previousScreen);
        }
    }

    @EventHandler
    private void onInteractBlock(InteractBlockEvent event) {
        if (clicking) {
            if (event.result.getType() == HitResult.Type.MISS) return;
            lastValue = value;
            set(event.result.getBlockPos());
            newValueCheck();

            clicking = false;
            event.cancel();
            MeteorClient.EVENT_BUS.unsubscribe(this);
            mc.setScreen(previousScreen);
        }
    }

    private boolean filter(String text, char c) {
        boolean good;
        boolean validate = true;

        if (c == '-' && text.isEmpty()) {
            good = true;
            validate = false;
        }
        else good = Character.isDigit(c);

        if (good && validate) {
            try {
                Integer.parseInt(text + c);
            } catch (NumberFormatException ignored) {
                good = false;
            }
        }

        return good;
    }

    public BlockPos get() {
        return value;
    }

    public void set(BlockPos value) {
        this.value = value;
        syncTextBoxes();
    }

    /** Keeps the three text boxes in sync with the current value (reset button, Click, Set Here, ...). */
    private void syncTextBoxes() {
        if (textBoxX == null) return;
        setText(textBoxX, Integer.toString(value.getX()));
        setText(textBoxY, Integer.toString(value.getY()));
        setText(textBoxZ, Integer.toString(value.getZ()));
    }

    private static void setText(WTextBox box, String text) {
        if (!text.equals(box.get())) box.set(text);
    }

    /** Parses one coordinate box; empty/partial input (-) and invalid text keep the previous component. */
    private static int readBox(WTextBox box, int fallback) {
        String text = box.get();
        if (text == null || text.isEmpty() || text.equals("-")) return fallback;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Applies the current text box contents to {@link #value} immediately (live update while typing). */
    private void applyFromBoxes() {
        BlockPos next = new BlockPos(
            readBox(textBoxX, value.getX()),
            readBox(textBoxY, value.getY()),
            readBox(textBoxZ, value.getZ())
        );
        if (!next.equals(value)) {
            value = next;
            newValueCheck();
        }
    }

    private void addTextBox() {
        textBoxX = add(theme.textBox(Integer.toString(value.getX()), this::filter)).minWidth(75).widget();
        textBoxY = add(theme.textBox(Integer.toString(value.getY()), this::filter)).minWidth(75).widget();
        textBoxZ = add(theme.textBox(Integer.toString(value.getZ()), this::filter)).minWidth(75).widget();

        // Update the setting (and the module params) as soon as the text changes, without waiting
        // for the text box to lose focus.
        textBoxX.action = this::applyFromBoxes;
        textBoxY.action = this::applyFromBoxes;
        textBoxZ.action = this::applyFromBoxes;

        textBoxX.actionOnUnfocused = () -> {
            lastValue = value;
            value = new BlockPos(readBox(textBoxX, value.getX()), value.getY(), value.getZ());
            syncTextBoxes();
            newValueCheck();
        };

        textBoxY.actionOnUnfocused = () -> {
            lastValue = value;
            value = new BlockPos(value.getX(), readBox(textBoxY, value.getY()), value.getZ());
            syncTextBoxes();
            newValueCheck();
        };

        textBoxZ.actionOnUnfocused = () -> {
            lastValue = value;
            value = new BlockPos(value.getX(), value.getY(), readBox(textBoxZ, value.getZ()));
            syncTextBoxes();
            newValueCheck();
        };
    }

    private void newValueCheck() {
        if (value != lastValue) {
            if (action != null) action.run();
            if (actionOnRelease != null) actionOnRelease.run();
        }
    }
}
