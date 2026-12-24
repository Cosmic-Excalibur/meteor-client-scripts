/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ToolItem;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Snapshot of an item stack, exposed to scripts. */
public final class ItemValue implements ScriptHostValue {
    public final ItemStack stack;
    /** Inventory/container index the item came from, or -1 when not from a slot. */
    public final int slot;

    public ItemValue(ItemStack stack, int slot) {
        this.stack = stack.copy();
        this.slot = slot;
    }

    public ItemValue(ItemStack stack) {
        this(stack, -1);
    }

    public String id() {
        return ScriptValues.itemId(stack);
    }

    public Item item() {
        return stack.getItem();
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "id", "itemId" -> id();
            case "count" -> (long) stack.getCount();
            case "slot" -> (long) slot;
            case "name" -> stack.getName().getString();
            case "empty" -> stack.isEmpty();
            case "maxCount" -> (long) stack.getMaxCount();
            case "maxDurability" -> (long) stack.getMaxDamage();
            case "damage" -> (long) stack.getDamage();
            case "durability" -> stack.getMaxDamage() <= 0 ? -1L : (long) (stack.getMaxDamage() - stack.getDamage());
            case "isTool" -> stack.getItem() instanceof ToolItem || (stack.getMaxDamage() > 0 && !(stack.getItem() instanceof ArmorItem));
            case "isArmor" -> stack.getItem() instanceof ArmorItem;
            case "isFood" -> stack.isFood();
            case "isBlock" -> stack.getItem() instanceof BlockItem;
            case "unbreakable" -> stack.getNbt() != null && stack.getNbt().getBoolean("Unbreakable");
            case "miningSpeed" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("item.miningSpeed(blockId) expects a block id");
                BlockState state = resolveState(args.get(0));
                return (double) stack.getMiningSpeedMultiplier(state);
            };
            case "suitableFor" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("item.suitableFor(blockId) expects a block id");
                return stack.isSuitableFor(resolveState(args.get(0)));
            };
            case "hasEnchantment" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("item.hasEnchantment(id) expects an enchantment id");
                Enchantment ench = resolveEnchantment(args.get(0));
                return ench != null && EnchantmentHelper.getLevel(ench, stack) > 0;
            };
            case "enchantmentLevel" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("item.enchantmentLevel(id) expects an enchantment id");
                Enchantment ench = resolveEnchantment(args.get(0));
                return ench == null ? 0L : (long) EnchantmentHelper.getLevel(ench, stack);
            };
            case "enchantments" -> (ScriptNativeFunction) (args, c) -> {
                Map<String, Object> map = new LinkedHashMap<>();
                for (Map.Entry<Enchantment, Integer> e : EnchantmentHelper.get(stack).entrySet()) {
                    map.put(Registries.ENCHANTMENT.getId(e.getKey()).toString(), (long) e.getValue());
                }
                return map;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on item (available: id, count, slot, name, maxCount, maxDurability, damage, durability, isTool, isArmor, isFood, isBlock, unbreakable, miningSpeed(), suitableFor(), hasEnchantment(), enchantmentLevel(), enchantments())");
        };
    }

    private static BlockState resolveState(Object value) {
        if (value instanceof BlockValue b) return b.state;
        String id;
        if (value instanceof String s) id = s;
        else if (value instanceof Block b) return b.getDefaultState();
        else throw new ScriptRuntimeError("Expected a block id or block, got " + ScriptValues.typeName(value));
        Block block = ScriptValues.parseBlock(id, "block");
        return block.getDefaultState();
    }

    private static Enchantment resolveEnchantment(Object value) {
        if (!(value instanceof String s)) return null;
        Identifier id = ScriptValues.identifier(s);
        if (id == null || !Registries.ENCHANTMENT.containsId(id)) return null;
        return Registries.ENCHANTMENT.get(id);
    }

    @Override
    public String scriptType() {
        return "item";
    }

    @Override
    public String scriptDisplay() {
        return "Item(" + id() + " x" + stack.getCount() + (slot >= 0 ? " @" + slot : "") + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ItemValue v && id().equals(v.id()) && stack.getCount() == v.stack.getCount();
    }

    @Override
    public int hashCode() {
        return Objects.hash(id(), stack.getCount());
    }

    @Override
    public String toString() {
        return "ItemValue[" + scriptDisplay() + "]";
    }
}
