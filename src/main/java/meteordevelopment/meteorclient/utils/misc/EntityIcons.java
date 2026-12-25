/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.misc;

import com.mojang.authlib.GameProfile;
import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.decoration.painting.PaintingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Creates and caches client-side entity instances used as icons in entity selector lists.
 *
 * <p>Entities are not added to the world; they only exist so their real model can be rendered by
 * {@link meteordevelopment.meteorclient.utils.render.EntityIconRenderer}. Most entity types are
 * created with {@link EntityType#create(net.minecraft.world.World)}. A few types are invisible by
 * design (markers, interaction boxes, display entities, paintings without a chosen variant) and
 * fall back to a representative item icon instead of spawning an entity. Spawn eggs are not used:
 * most entities have no spawn egg and even egg-bearing entities are rendered as their real model.</p>
 */
public final class EntityIcons {
    private static final Map<EntityType<?>, Entity> ENTITY_CACHE = new HashMap<>();
    private static final Map<EntityType<?>, Item> FALLBACK_ITEMS = new HashMap<>();

    private static final UUID PLAYER_ICON_UUID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    static {
        FALLBACK_ITEMS.put(EntityType.PAINTING, Items.PAINTING);
        FALLBACK_ITEMS.put(EntityType.FALLING_BLOCK, Items.SAND);
        FALLBACK_ITEMS.put(EntityType.MARKER, Items.BARRIER);
        FALLBACK_ITEMS.put(EntityType.INTERACTION, Items.BARRIER);
        FALLBACK_ITEMS.put(EntityType.BLOCK_DISPLAY, Items.GRASS_BLOCK);
        FALLBACK_ITEMS.put(EntityType.ITEM_DISPLAY, Items.ITEM_FRAME);
        FALLBACK_ITEMS.put(EntityType.TEXT_DISPLAY, Items.NAME_TAG);
    }

    private EntityIcons() {}

    public static boolean hasFallback(EntityType<?> type) {
        return FALLBACK_ITEMS.containsKey(type);
    }

    public static ItemStack fallbackStack(EntityType<?> type) {
        // A visible generic fallback for entity types whose model cannot be used as an icon, so
        // a row never ends up with an invisible icon.
        return FALLBACK_ITEMS.getOrDefault(type, Items.BARRIER).getDefaultStack();
    }

    /** Returns the cached icon entity for a type, creating it on first use (or null if unavailable). */
    public static Entity get(EntityType<?> type) {
        if (mc.world == null || mc.player == null || hasFallback(type)) return null;

        Entity cached = ENTITY_CACHE.get(type);
        if (cached != null && cached.getWorld() == mc.world) return cached;

        Entity entity = create(type);
        if (entity != null) ENTITY_CACHE.put(type, entity);
        return entity;
    }

    public static void clear() {
        ENTITY_CACHE.clear();
    }

    private static Entity create(EntityType<?> type) {
        try {
            if (type == EntityType.PLAYER) {
                return new OtherClientPlayerEntity(mc.world, new GameProfile(PLAYER_ICON_UUID, "Player"));
            }

            // Giant has a registered renderer in 1.20.1 but its icon currently comes out blank;
            // reuse the zombie model (the giant model is a scaled zombie) so the row is recognizable.
            if (type == EntityType.GIANT) {
                Entity zombie = EntityType.ZOMBIE.create(mc.world);
                if (zombie != null) return zombie;
            }

            Entity entity = type.create(mc.world);
            if (entity == null) return null;

            if (entity instanceof ItemEntity item) {
                item.setStack(Items.SAND.getDefaultStack());
            } else if (entity instanceof ItemFrameEntity frame) {
                frame.setHeldItemStack(Items.SAND.getDefaultStack());
            }

            return entity;
        } catch (Throwable t) {
            MeteorClient.LOG.debug("Could not create icon entity for {}: {}", type, t.toString());
            return null;
        }
    }
}
