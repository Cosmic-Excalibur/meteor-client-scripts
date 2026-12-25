/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.settings;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WPressable;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.utils.Utils;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.Pair;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

public abstract class LeftRightListSettingScreen<T> extends WindowScreen {
    protected final Setting<?> setting;
    protected final Collection<T> collection;
    private final Registry<T> registry;

    private WTextBox filter;
    private String filterText = "";

    private WTable table;

    public LeftRightListSettingScreen(GuiTheme theme, String title, Setting<?> setting, Collection<T> collection, Registry<T> registry) {
        super(theme, title);

        this.registry = registry;
        this.setting = setting;
        this.collection = collection;
    }

    @Override
    public void initWidgets() {
        // Filter
        filter = add(theme.vanillaTextBox("", getSearchPlaceholder())).minWidth(400).expandX().widget();
        filter.setFocused(true);
        filter.action = () -> {
            filterText = filter.get().trim();

            table.clear();
            initWidgets(registry);
        };

        table = add(theme.table()).expandX().widget();

        initWidgets(registry);
    }

    private void initWidgets(Registry<T> registry) {
        // Left (all)
        WTable left = abc(pairs -> registry.forEach(t -> {
            if (skipValue(t) || collection.contains(t)) return;

            int score = searchScore(t, getValueName(t));
            if (score != Integer.MIN_VALUE) pairs.add(new Pair<>(t, score));
        }), true, t -> {
            addValue(registry, t);

            T v = getAdditionalValue(t);
            if (v != null) addValue(registry, v);
        });

        if (left.cells.size() > 0) table.add(theme.verticalSeparator()).expandWidgetY();

        // Right (selected)
        abc(pairs -> {
            for (T value : collection) {
                if (skipValue(value)) continue;

                int score = searchScore(value, getValueName(value));
                if (score != Integer.MIN_VALUE) pairs.add(new Pair<>(value, score));
            }
        }, false, t -> {
            removeValue(registry, t);

            T v = getAdditionalValue(t);
            if (v != null) removeValue(registry, v);
        });
    }

    private void addValue(Registry<T> registry, T value) {
        if (!collection.contains(value)) {
            collection.add(value);

            setting.onChanged();
            table.clear();
            initWidgets(registry);
        }
    }

    private void removeValue(Registry<T> registry, T value) {
        if (collection.remove(value)) {
            setting.onChanged();
            table.clear();
            initWidgets(registry);
        }
    }

    private WTable abc(Consumer<List<Pair<T, Integer>>> addValues, boolean isLeft, Consumer<T> buttonAction) {
        // Create
        Cell<WTable> cell = this.table.add(theme.table()).top();
        WTable table = cell.widget();

        Consumer<T> forEach = t -> {
            if (!includeValue(t)) return;

            table.add(getValueWidget(t));

            WPressable button = table.add(isLeft ? theme.plus() : theme.minus()).expandCellX().right().widget();
            button.action = () -> buttonAction.accept(t);

            table.row();
        };

        // Sort
        List<Pair<T, Integer>> values = new ArrayList<>();
        addValues.accept(values);
        if (!filterText.isEmpty()) values.sort(Comparator.comparingInt(value -> -value.getRight()));
        for (Pair<T, Integer> pair : values) forEach.accept(pair.getLeft());

        if (table.cells.size() > 0) cell.expandX();

        return table;
    }

    /**
     * Returns the ID searched in addition to the localized name, or null when this screen does not
     * support ID search. Block lists override this with the block registry ID.
     */
    protected Identifier getValueId(T value) {
        return null;
    }

    /** Optional placeholder shown in the existing search box; null keeps it blank. */
    protected String getSearchPlaceholder() {
        return null;
    }

    /**
     * Name search keeps the original word/Levenshtein behaviour; ID matches are ranked above
     * name-only matches (exact ID > prefix > substring) so typing an ID (with or without the
     * "minecraft:" namespace) finds it directly in the same search box.
     */
    private int searchScore(T value, String name) {
        int words = Utils.searchInWords(name, filterText);
        int diff = Utils.searchLevenshteinDefault(name, filterText, false);
        boolean nameMatch = words > 0 || diff <= name.length() / 2;

        Identifier id = getValueId(value);
        int idScore = id == null ? 0 : Utils.searchId(id, filterText);

        if (!nameMatch && idScore == 0) return Integer.MIN_VALUE;
        return idScore > 0 ? 1000 + idScore : -diff;
    }

    protected boolean includeValue(T value) {
        return true;
    }

    protected abstract WWidget getValueWidget(T value);

    protected abstract String getValueName(T value);

    protected boolean skipValue(T value) {
        return false;
    }

    protected T getAdditionalValue(T value) {
        return null;
    }
}
