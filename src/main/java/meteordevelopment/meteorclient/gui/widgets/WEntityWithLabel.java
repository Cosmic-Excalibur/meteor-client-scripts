/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.utils.misc.EntityIcons;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;

/**
 * Entity icon + name row used in entity selector lists. The name uses Minecraft's own font so
 * translated (CJK etc.) names are visible; the icon is the entity's real model whenever possible.
 */
public class WEntityWithLabel extends WHorizontalList {
    private final EntityType<?> entityType;
    private final String name;

    public WEntityWithLabel(EntityType<?> entityType, String name) {
        this.entityType = entityType;
        this.name = name;
    }

    @Override
    public void init() {
        Entity entity = EntityIcons.get(entityType);
        if (entity != null) {
            add(new WEntityIcon(entity));
        } else {
            add(theme.item(EntityIcons.fallbackStack(entityType)));
        }
        add(theme.vanillaLabel(name));
    }
}
