/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Snapshot of a block state at a position, exposed to scripts. */
public final class BlockValue implements ScriptHostValue {
    public final BlockPos pos;
    public final BlockState state;

    public BlockValue(BlockPos pos, BlockState state) {
        this.pos = pos.toImmutable();
        this.state = state;
    }

    public String id() {
        return ScriptValues.blockId(state.getBlock());
    }

    public boolean is(String id) {
        String normalized = ScriptValues.normalizeId(id);
        return id().equals(normalized);
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "id", "block" -> id();
            case "pos" -> new PosValue(pos);
            case "properties", "props" -> properties();
            case "air" -> state.isAir();
            case "replaceable" -> state.isReplaceable();
            case "solid" -> {
                World world = mcWorld();
                yield world != null ? state.isSolidBlock(world, pos) : state.isSolid();
            }
            case "hardness" -> {
                World world = mcWorld();
                yield world != null ? (double) state.getHardness(world, pos) : 0.0;
            }
            case "fluid" -> fluidId();
            case "prop", "get", "property" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("block." + name + "(propertyName) expects a property name");
                return property(String.valueOf(args.get(0)));
            };
            case "hasProp" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) return false;
                return findProperty(String.valueOf(args.get(0))) != null;
            };
            case "is" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("block.is(blockId) expects a block id");
                return is(String.valueOf(args.get(0)));
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on block (available: id, pos, properties, air, replaceable, solid, hardness, fluid, prop(), get(), hasProp(), is())");
        };
    }

    private static World mcWorld() {
        return meteordevelopment.meteorclient.MeteorClient.mc.world;
    }

    private Property<?> findProperty(String name) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(name)) return property;
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public Map<String, Object> properties() {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Property property : state.getProperties()) {
            map.put(property.getName(), normalizeValue(state.get(property)));
        }
        return map;
    }

    public Object property(String name) {
        Property<?> property = findProperty(name);
        if (property == null) return null;
        return normalizeValue(state.get(property));
    }

    private static Object normalizeValue(Object value) {
        if (value instanceof Boolean || value instanceof String) return value;
        if (value instanceof Integer i) return (long) i;
        if (value instanceof Long l) return l;
        if (value instanceof Number n) return n.doubleValue();
        return String.valueOf(value);
    }

    private String fluidId() {
        FluidState fluid = state.getFluidState();
        if (fluid.isEmpty()) return null;
        return Registries.FLUID.getId(fluid.getFluid()).toString();
    }

    @Override
    public String scriptType() {
        return "block";
    }

    @Override
    public String scriptDisplay() {
        return "Block(" + id() + " @ " + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BlockValue b && pos.equals(b.pos) && state.equals(b.state);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pos, state);
    }

    @Override
    public String toString() {
        return "BlockValue[" + scriptDisplay() + "]";
    }
}
