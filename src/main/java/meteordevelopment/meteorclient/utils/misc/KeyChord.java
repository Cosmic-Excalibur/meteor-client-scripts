/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.misc;

import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.input.Input;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.lwjgl.glfw.GLFW.*;

/**
 * A key chord for a module bind: one or more keyboard keys / mouse buttons that all have to be held
 * at the same time (for example {@code M+C}, {@code Alt+C}, {@code Ctrl+Shift+1} or
 * {@code Ctrl+Page Up}).
 *
 * <p>Matching is "all inputs in the chord are down"; extra keys/modifiers are ignored. Left and
 * right variants of Ctrl/Alt/Shift/Super are <b>distinct</b> keys, exactly like the original
 * Meteor keybinds: a chord containing Left Control is not triggered by Right Control. The order of
 * the inputs is kept for display (modifier keys are shown first with their original names, e.g.
 * "Left Control", followed by the other keys/mouse buttons in press order).</p>
 *
 * <p>NBT format: {@code { keys: [ { isKey: 1b, value: <glfw key or mouse button> }, ... ] }}.
 * Older single-bind compounds ({@code isKey/value/modifiers}) are migrated by {@link #fromTag}.
 * </p>
 */
public final class KeyChord implements ISerializable<KeyChord>, ICopyable<KeyChord> {
    /** Maximum number of inputs in one chord (capture ignores keys beyond this). */
    public static final int MAX_KEYS = 8;

    public static final class KeyInput {
        public final boolean isKey;
        public final int value;

        private KeyInput(boolean isKey, int value) {
            this.isKey = isKey;
            this.value = value;
        }

        /** A keyboard key; exact GLFW key code (left/right modifier keys stay distinct). */
        public static KeyInput key(int key) {
            return new KeyInput(true, key);
        }

        public static KeyInput button(int button) {
            return new KeyInput(false, button);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof KeyInput input)) return false;
            return isKey == input.isKey && value == input.value;
        }

        @Override
        public int hashCode() {
            return Objects.hash(isKey, value);
        }
    }

    private final List<KeyInput> inputs = new ArrayList<>();

    public static KeyChord none() {
        return new KeyChord();
    }

    public static KeyChord ofKey(int key) {
        KeyChord chord = new KeyChord();
        if (key >= 0) chord.add(KeyInput.key(key));
        return chord;
    }

    public static KeyChord of(Collection<KeyInput> inputs) {
        KeyChord chord = new KeyChord();
        for (KeyInput input : inputs) chord.add(input);
        return chord;
    }

    private static final int[] MODIFIER_ORDER = {
        GLFW_KEY_LEFT_CONTROL, GLFW_KEY_RIGHT_CONTROL,
        GLFW_KEY_LEFT_ALT, GLFW_KEY_RIGHT_ALT,
        GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT,
        GLFW_KEY_LEFT_SUPER, GLFW_KEY_RIGHT_SUPER
    };

    public static boolean isModifierKey(int key) {
        for (int modifier : MODIFIER_ORDER) {
            if (modifier == key) return true;
        }
        return false;
    }

    public static boolean isBindableMouseButton(int button) {
        return button != GLFW_MOUSE_BUTTON_LEFT && button != GLFW_MOUSE_BUTTON_RIGHT;
    }

    /** Adds an input if it is not already in the chord (and the chord is not full). */
    public void add(KeyInput input) {
        if (input == null || inputs.contains(input) || inputs.size() >= MAX_KEYS) return;
        inputs.add(input);
    }

    public void addKey(int key) {
        if (key >= 0) add(KeyInput.key(key));
    }

    public void addButton(int button) {
        if (button >= 0) add(KeyInput.button(button));
    }

    public List<KeyInput> inputs() {
        return List.copyOf(inputs);
    }

    public int size() {
        return inputs.size();
    }

    public boolean isEmpty() {
        return inputs.isEmpty();
    }

    public boolean isSet() {
        return !inputs.isEmpty();
    }

    /** True when every input of this chord is currently held down (exact keys; extra inputs ignored). */
    public boolean isPressed() {
        if (inputs.isEmpty()) return false;
        for (KeyInput input : inputs) {
            boolean down = input.isKey ? Input.isKeyDown(input.value) : Input.isButtonDown(input.value);
            if (!down) return false;
        }
        return true;
    }

    @Override
    public KeyChord set(KeyChord value) {
        inputs.clear();
        if (value != null) inputs.addAll(value.inputs);
        return this;
    }

    @Override
    public KeyChord copy() {
        return KeyChord.of(inputs);
    }

    @Override
    public String toString() {
        if (inputs.isEmpty()) return "None";

        StringBuilder sb = new StringBuilder();

        // Modifier keys first, in a stable order, using the original Meteor key names
        // ("Left Control", "Right Control", "Left Alt", ... ) so left/right stay distinguishable.
        for (int modifier : MODIFIER_ORDER) {
            for (KeyInput input : inputs) {
                if (input.isKey && input.value == modifier) {
                    if (sb.length() > 0) sb.append('+');
                    sb.append(Utils.getKeyName(modifier));
                    break;
                }
            }
        }

        // Then the remaining keys/buttons in capture order.
        for (KeyInput input : inputs) {
            if (input.isKey && isModifierKey(input.value)) continue;
            if (sb.length() > 0) sb.append('+');
            sb.append(input.isKey ? Utils.getKeyName(input.value) : Utils.getButtonName(input.value));
        }

        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof KeyChord chord)) return false;
        return new LinkedHashSet<>(inputs).equals(new LinkedHashSet<>(chord.inputs));
    }

    @Override
    public int hashCode() {
        return new LinkedHashSet<>(inputs).hashCode();
    }

    // Serialization (new format + migration from old single-bind format)

    @Override
    public NbtCompound toTag() {
        NbtList keys = new NbtList();
        for (KeyInput input : inputs) {
            NbtCompound entry = new NbtCompound();
            entry.putBoolean("isKey", input.isKey);
            entry.putInt("value", input.value);
            keys.add(entry);
        }

        NbtCompound tag = new NbtCompound();
        tag.put("keys", keys);
        return tag;
    }

    @Override
    public KeyChord fromTag(NbtCompound tag) {
        inputs.clear();

        if (tag.contains("keys", NbtElement.LIST_TYPE)) {
            NbtList keys = tag.getList("keys", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < keys.size(); i++) {
                NbtCompound entry = keys.getCompound(i);
                boolean isKey = entry.getBoolean("isKey");
                int value = entry.getInt("value");
                if (isKey) addKey(value);
                else if (isBindableMouseButton(value)) addButton(value);
            }
            return this;
        }

        // Old single-bind format: { isKey: bool, value: int, modifiers?: int }.
        // Modifier bits carry no left/right information, so they migrate to the LEFT variants
        // (consistent with the original single-bind key names that were captured on the left side).
        if (tag.contains("value")) {
            int value = tag.getInt("value");
            if (value < 0) return this;

            int modifiers = tag.contains("modifiers") ? tag.getInt("modifiers") : 0;
            if ((modifiers & GLFW_MOD_CONTROL) != 0) addKey(GLFW_KEY_LEFT_CONTROL);
            if ((modifiers & GLFW_MOD_ALT) != 0) addKey(GLFW_KEY_LEFT_ALT);
            if ((modifiers & GLFW_MOD_SHIFT) != 0) addKey(GLFW_KEY_LEFT_SHIFT);
            if ((modifiers & GLFW_MOD_SUPER) != 0) addKey(GLFW_KEY_LEFT_SUPER);

            boolean isKey = tag.getBoolean("isKey");
            if (isKey) addKey(value);
            else if (isBindableMouseButton(value)) addButton(value);
        }

        return this;
    }
}
