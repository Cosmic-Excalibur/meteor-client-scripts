/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.settings;

import meteordevelopment.meteorclient.utils.misc.ISerializable;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class SettingGroup implements ISerializable<SettingGroup>, Iterable<Setting<?>> {
    public final String name;
    public boolean sectionExpanded;
    /** Expanded state of named parameter subgroups (Setting.section), persisted with the group. */
    public final Map<String, Boolean> sectionExpandedStates = new HashMap<>();

    final List<Setting<?>> settings = new ArrayList<>(1);

    SettingGroup(String name, boolean sectionExpanded) {
        this.name = name;
        this.sectionExpanded = sectionExpanded;
    }

    public Setting<?> get(String name) {
        for (Setting<?> setting : this) {
            if (setting.name.equals(name)) return setting;
        }

        return null;
    }

    public <T> Setting<T> add(Setting<T> setting) {
        settings.add(setting);

        return setting;
    }

    public Setting<?> getByIndex(int index) {
        return settings.get(index);
    }

    @Override
    public Iterator<Setting<?>> iterator() {
        return settings.iterator();
    }

    @Override
    public NbtCompound toTag() {
        NbtCompound tag = new NbtCompound();

        tag.putString("name", name);
        tag.putBoolean("sectionExpanded", sectionExpanded);

        if (!sectionExpandedStates.isEmpty()) {
            NbtCompound states = new NbtCompound();
            for (Map.Entry<String, Boolean> entry : sectionExpandedStates.entrySet()) states.putBoolean(entry.getKey(), entry.getValue());
            tag.put("sectionExpandedStates", states);
        }

        NbtList settingsTag = new NbtList();
        for (Setting<?> setting : this) if (setting.wasChanged()) settingsTag.add(setting.toTag());
        tag.put("settings", settingsTag);

        return tag;
    }

    @Override
    public SettingGroup fromTag(NbtCompound tag) {
        sectionExpanded = tag.getBoolean("sectionExpanded");

        sectionExpandedStates.clear();
        NbtCompound statesTag = tag.getCompound("sectionExpandedStates");
        for (String key : statesTag.getKeys()) sectionExpandedStates.put(key, statesTag.getBoolean(key));

        NbtList settingsTag = tag.getList("settings", 10);
        for (NbtElement t : settingsTag) {
            NbtCompound settingTag = (NbtCompound) t;

            Setting<?> setting = get(settingTag.getString("name"));
            if (setting != null) setting.fromTag(settingTag);
        }

        return this;
    }
}
