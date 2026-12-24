/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.AbstractDonkeyEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Objects;

/** A live entity reference exposed to scripts. */
public final class EntityValue implements ScriptHostValue {
    private final Entity entity;

    public EntityValue(Entity entity) {
        this.entity = entity;
    }

    public Entity entity() {
        return entity;
    }

    public String typeId() {
        return Registries.ENTITY_TYPE.getId(entity.getType()).toString();
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "id", "type" -> typeId();
            case "entityId" -> (long) entity.getId();
            case "uuid" -> entity.getUuidAsString();
            case "name" -> entity.getName().getString();
            case "customName" -> entity.getCustomName() == null ? null : entity.getCustomName().getString();
            case "pos" -> new VecValue(entity.getPos());
            case "blockPos" -> new PosValue(entity.getBlockPos());
            case "eyePos" -> new VecValue(entity.getEyePos());
            case "velocity" -> new VecValue(entity.getVelocity());
            case "alive" -> entity.isAlive();
            case "removed" -> entity.isRemoved();
            case "isPlayer" -> entity.isPlayer();
            case "isItem" -> entity instanceof ItemEntity;
            case "item" -> {
                if (entity instanceof ItemEntity itemEntity) yield new ItemValue(itemEntity.getStack());
                yield null;
            }
            case "itemCount" -> {
                if (entity instanceof ItemEntity itemEntity) yield (long) itemEntity.getStack().getCount();
                yield 0L;
            }
            case "hasChest" -> entity instanceof AbstractDonkeyEntity donkey && donkey.hasChest();
            case "health" -> {
                if (entity instanceof LivingEntity living) yield (double) living.getHealth();
                yield null;
            }
            case "maxHealth" -> {
                if (entity instanceof LivingEntity living) yield (double) living.getMaxHealth();
                yield null;
            }
            case "onGround" -> entity.isOnGround();
            case "age" -> (long) entity.age;
            case "distanceTo" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("entity.distanceTo(target) expects a position, vec or entity");
                return distanceTo(entity, args.get(0), "entity.distanceTo");
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on entity (available: id, type, entityId, uuid, name, customName, pos, blockPos, eyePos, velocity, alive, removed, isPlayer, isItem, item, itemCount, hasChest, health, maxHealth, onGround, age, distanceTo())");
        };
    }

    public static double distanceTo(Entity from, Object target, String what) {
        Vec3d targetPos;
        if (target instanceof EntityValue ev) targetPos = ev.entity.getPos();
        else if (target instanceof PosValue pv) targetPos = pv.center();
        else if (target instanceof VecValue vv) targetPos = vv.vec;
        else if (target instanceof List<?> list && list.size() == 3) {
            targetPos = new Vec3d(ScriptValues.toDouble(list.get(0), what), ScriptValues.toDouble(list.get(1), what), ScriptValues.toDouble(list.get(2), what));
        } else throw new ScriptRuntimeError(what + ": expected pos, vec or entity, got " + ScriptValues.typeName(target));
        return from.getPos().distanceTo(targetPos);
    }

    @Override
    public String scriptType() {
        return "entity";
    }

    @Override
    public String scriptDisplay() {
        return "Entity(" + typeId() + " @ " + ScriptValues.formatDouble(entity.getX()) + "," + ScriptValues.formatDouble(entity.getY()) + "," + ScriptValues.formatDouble(entity.getZ()) + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EntityValue e && entity.getUuid().equals(e.entity.getUuid());
    }

    @Override
    public int hashCode() {
        return Objects.hash(entity.getUuid());
    }

    @Override
    public String toString() {
        return "EntityValue[" + scriptDisplay() + "]";
    }
}
