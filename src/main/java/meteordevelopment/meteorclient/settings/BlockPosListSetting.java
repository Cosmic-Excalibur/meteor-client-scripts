/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.settings;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.input.WBlockPosEdit;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WMinus;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * A list of block positions. Used by script parameters of type {@code blockPosList}; the default value
 * may be empty. The settings page shows one editable coordinate row per point with add/remove/reset.
 */
public class BlockPosListSetting extends Setting<List<BlockPos>> {
    public BlockPosListSetting(String name, String description, List<BlockPos> defaultValue, Consumer<List<BlockPos>> onChanged, Consumer<Setting<List<BlockPos>>> onModuleActivated, IVisible visible) {
        super(name, description, defaultValue, onChanged, onModuleActivated, visible);
    }

    @Override
    protected List<BlockPos> parseImpl(String str) {
        List<BlockPos> result = new ArrayList<>();
        for (String part : str.split(";")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            String[] values = trimmed.split(",");
            if (values.length != 3) return null;
            try {
                result.add(new BlockPos(Integer.parseInt(values[0].trim()), Integer.parseInt(values[1].trim()), Integer.parseInt(values[2].trim())));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return result;
    }

    @Override
    protected boolean isValueValid(List<BlockPos> value) {
        if (value == null) return false;
        for (BlockPos pos : value) {
            if (pos == null) return false;
        }
        return true;
    }

    @Override
    protected NbtCompound save(NbtCompound tag) {
        NbtList valueTag = new NbtList();
        for (BlockPos pos : get()) {
            if (pos == null) continue;
            NbtCompound point = new NbtCompound();
            point.putIntArray("pos", new int[] {pos.getX(), pos.getY(), pos.getZ()});
            valueTag.add(point);
        }
        tag.put("value", valueTag);
        return tag;
    }

    @Override
    protected List<BlockPos> load(NbtCompound tag) {
        List<BlockPos> loaded = new ArrayList<>();
        NbtList valueTag = tag.getList("value", NbtElement.COMPOUND_TYPE);
        for (NbtElement element : valueTag) {
            if (!(element instanceof NbtCompound point)) continue;
            int[] coords = point.getIntArray("pos");
            if (coords.length == 3) loaded.add(new BlockPos(coords[0], coords[1], coords[2]));
        }
        get().clear();
        get().addAll(loaded);
        return get();
    }

    @Override
    public void resetImpl() {
        value = new ArrayList<>(defaultValue);
    }

    public static void fillTable(GuiTheme theme, WTable table, BlockPosListSetting setting) {
        table.clear();

        int size = setting.get().size();
        for (int i = 0; i < size; i++) {
            int index = i;
            BlockPos current = setting.get().get(i);
            WBlockPosEdit edit = table.add(theme.blockPosEdit(current)).expandX().widget();
            edit.actionOnRelease = () -> {
                List<BlockPos> next = new ArrayList<>(setting.get());
                if (index >= next.size()) return;
                next.set(index, edit.get());
                setting.set(next);
            };

            WMinus delete = table.add(theme.minus()).widget();
            delete.action = () -> {
                List<BlockPos> next = new ArrayList<>(setting.get());
                if (index < next.size()) next.remove(index);
                setting.set(next);
                fillTable(theme, table, setting);
            };

            table.row();
        }

        if (!setting.get().isEmpty()) {
            table.add(theme.horizontalSeparator()).expandX();
            table.row();
        }

        WButton add = table.add(theme.button("Add")).expandX().widget();
        add.action = () -> {
            List<BlockPos> next = new ArrayList<>(setting.get());
            BlockPos initial = mc.player != null ? mc.player.getBlockPos() : new BlockPos(0, 64, 0);
            next.add(initial);
            setting.set(next);
            fillTable(theme, table, setting);
        };

        WButton reset = table.add(theme.button(GuiRenderer.RESET)).widget();
        reset.action = () -> {
            setting.reset();
            fillTable(theme, table, setting);
        };
    }

    public static class Builder extends SettingBuilder<Builder, List<BlockPos>, BlockPosListSetting> {
        public Builder() {
            super(new ArrayList<>(0));
        }

        public Builder defaultValue(List<BlockPos> defaultValue) {
            return super.defaultValue(defaultValue);
        }

        @Override
        public BlockPosListSetting build() {
            return new BlockPosListSetting(name, description, defaultValue, onChanged, onModuleActivated, visible);
        }
    }
}
