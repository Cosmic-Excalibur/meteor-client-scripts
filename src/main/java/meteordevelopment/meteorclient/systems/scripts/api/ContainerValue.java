/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * An open container screen. Container-relative slot indices (0..size-1) are used by the script API;
 * they are mapped to the underlying screen-handler slot ids internally.
 */
public final class ContainerValue implements ScriptHostValue {
    private final ScriptApi api;
    private final int syncId;
    private final String kind;
    private final BlockPos blockPos;
    private final Entity entity;
    private final List<Integer> containerSlots = new ArrayList<>();
    private final List<Integer> playerSlots = new ArrayList<>();

    ContainerValue(ScriptApi api, ScreenHandler handler, String kind, BlockPos blockPos, Entity entity) {
        this.api = api;
        this.syncId = handler.syncId;
        this.kind = kind;
        this.blockPos = blockPos;
        this.entity = entity;

        for (int i = 0; i < handler.slots.size(); i++) {
            if (handler.slots.get(i).inventory instanceof PlayerInventory) playerSlots.add(i);
            else containerSlots.add(i);
        }
    }

    public int syncId() {
        return syncId;
    }

    public int capacity() {
        return containerSlots.size();
    }

    public String kind() {
        return kind;
    }

    public BlockPos blockPos() {
        return blockPos;
    }

    public Entity entity() {
        return entity;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null) throw new ScriptRuntimeError("Player is not available");
        return mc.player;
    }

    private ScreenHandler handler() {
        ClientPlayerEntity p = player();
        ScreenHandler handler = p.currentScreenHandler;
        if (handler == null || handler.syncId != syncId) {
            throw new ScriptRuntimeError("Container '" + kind + "' is no longer open");
        }
        return handler;
    }

    private static String wantedId(Object value, String what) {
        if (value instanceof ItemValue iv) return iv.id();
        if (value instanceof String s) return ScriptValues.normalizeId(s);
        throw new ScriptRuntimeError(what + ": expected an item id or item, got " + ScriptValues.typeName(value));
    }

    private ItemStack containerStack(ScreenHandler handler, int relIndex) {
        if (relIndex < 0 || relIndex >= containerSlots.size()) throw new ScriptRuntimeError("Container slot index out of range: " + relIndex + " (size " + containerSlots.size() + ")");
        return handler.slots.get(containerSlots.get(relIndex)).getStack();
    }

    private static int playerCount(String id) {
        ClientPlayerEntity p = player();
        int count = 0;
        for (int i = 0; i <= 40; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) count += stack.getCount();
        }
        return count;
    }

    private static int containerCount(ScreenHandler handler, List<Integer> slots, String id) {
        int count = 0;
        for (int slot : slots) {
            ItemStack stack = handler.slots.get(slot).getStack();
            if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) count += stack.getCount();
        }
        return count;
    }

    private static void click(int slotId, int button, SlotActionType type) {
        ClientPlayerEntity p = player();
        mc.interactionManager.clickSlot(p.currentScreenHandler.syncId, slotId, button, type, p);
    }

    private List<Object> slotValues() {
        return api.client(() -> {
            ScreenHandler handler = handler();
            List<Object> list = new ArrayList<>();
            for (int i = 0; i < containerSlots.size(); i++) {
                ItemStack stack = containerStack(handler, i);
                if (!stack.isEmpty()) list.add(new ItemValue(stack, i));
            }
            return list;
        });
    }

    private int freeSlots() {
        return api.client(() -> {
            ScreenHandler handler = handler();
            int free = 0;
            for (int i = 0; i < containerSlots.size(); i++) {
                if (containerStack(handler, i).isEmpty()) free++;
            }
            return free;
        });
    }

    private int spaceForHandler(ScreenHandler handler, String id) {
        Item item = ScriptValues.idFromRegistry(Registries.ITEM, id);
        int maxCount = item == null ? 64 : Math.max(1, item.getMaxCount());
        int space = 0;
        for (int i = 0; i < containerSlots.size(); i++) {
            ItemStack stack = containerStack(handler, i);
            if (stack.isEmpty()) space += maxCount;
            else if (ScriptValues.itemId(stack).equals(id)) space += Math.max(0, stack.getMaxCount() - stack.getCount());
        }
        return space;
    }

    private int spaceFor(String id) {
        return api.client(() -> spaceForHandler(handler(), id));
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "kind", "type" -> kind;
            case "pos", "blockPos" -> blockPos == null ? null : new PosValue(blockPos);
            case "entity" -> entity == null ? null : new EntityValue(entity);
            case "size", "capacity" -> (long) containerSlots.size();
            case "slots", "contents" -> (ScriptNativeFunction) (args, c) -> slotValues();
            case "get" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.get(index) expects a container slot index");
                int index = ScriptValues.toInt(args.get(0), "container.get(index)");
                return api.client(() -> {
                    ScreenHandler handler = handler();
                    ItemStack stack = containerStack(handler, index);
                    return stack.isEmpty() ? null : new ItemValue(stack, index);
                });
            };
            case "find" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.find(itemId) expects an item id");
                String id = wantedId(args.get(0), "container.find");
                return api.client(() -> {
                    ScreenHandler handler = handler();
                    for (int i = 0; i < containerSlots.size(); i++) {
                        ItemStack stack = containerStack(handler, i);
                        if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) return new ItemValue(stack, i);
                    }
                    return null;
                });
            };
            case "count" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.count(itemId) expects an item id");
                String id = wantedId(args.get(0), "container.count");
                return api.client(() -> (long) containerCount(handler(), containerSlots, id));
            };
            case "freeSlots" -> (ScriptNativeFunction) (args, c) -> (long) freeSlots();
            case "spaceFor" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.spaceFor(itemId) expects an item id");
                return (long) spaceFor(wantedId(args.get(0), "container.spaceFor"));
            };
            case "isFull" -> (ScriptNativeFunction) (args, c) -> {
                if (!args.isEmpty()) return spaceFor(wantedId(args.get(0), "container.isFull")) == 0;
                return api.client(() -> {
                    ScreenHandler handler = handler();
                    for (int i = 0; i < containerSlots.size(); i++) {
                        ItemStack stack = containerStack(handler, i);
                        if (stack.isEmpty()) return false;
                        if (stack.getCount() < stack.getMaxCount()) return false;
                    }
                    return true;
                });
            };
            case "take" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.take(itemId) expects an item id");
                return take(wantedId(args.get(0), "container.take"));
            };
            case "deposit" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.deposit(itemId) expects an item id");
                return deposit(wantedId(args.get(0), "container.deposit"));
            };
            case "close" -> (ScriptNativeFunction) (args, c) -> {
                close();
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on container (available: kind, pos, entity, size, slots(), get(), find(), count(), freeSlots(), spaceFor(), isFull(), take(), deposit(), close())");
        };
    }

    /** Moves all stacks of {@code id} from this container into the player inventory. */
    private long take(String id) {
        api.runtime().checkCancelled();
        long moved = 0;
        int noProgress = 0;

        for (int attempt = 0; attempt < containerSlots.size() + 4; attempt++) {
            api.runtime().checkCancelled();
            int[] before = api.client(() -> {
                ScreenHandler handler = handler();
                int c = containerCount(handler, containerSlots, id);
                int p = playerCount(id);
                return new int[]{c, p};
            });
            if (before[0] == 0) break;

            Boolean clicked = api.client(() -> {
                ScreenHandler handler = handler();
                for (int i = 0; i < containerSlots.size(); i++) {
                    ItemStack stack = containerStack(handler, i);
                    if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) {
                        click(containerSlots.get(i), 0, SlotActionType.QUICK_MOVE);
                        return true;
                    }
                }
                return false;
            });
            if (!Boolean.TRUE.equals(clicked)) break;

            api.runtime().sleepTicks(2);

            int[] after = api.client(() -> {
                ScreenHandler handler = handler();
                return new int[]{containerCount(handler, containerSlots, id), playerCount(id)};
            });
            int delta = after[1] - before[1];
            if (delta > 0) {
                moved += delta;
                noProgress = 0;
            } else {
                noProgress++;
                if (noProgress >= 2) break;
            }
        }

        return moved;
    }

    /**
     * Moves as much of {@code id} as possible from the player inventory into this container:
     * shift-clicks matching stacks in batches (all clicks of a batch in the same tick, interval 0
     * between clicks) until the container has no room for the item or the player runs out. The old
     * implementation capped this at 8 attempts (8 stacks) and slept 2 ticks after each click; a
     * 27-slot chest/barrel/shulker only ever received 8 stacks per deposit and deposits were slow.
     */
    private long deposit(String id) {
        api.runtime().checkCancelled();
        long moved = 0;
        int idleRounds = 0;
        // Every round shift-clicks ALL matching inventory stacks in the same client tick, i.e. the
        // interval between shift-clicks is 0 ticks (the old loop slept 2 ticks after every single
        // click). The server processes the batch in order: it fills the container until it is full
        // and ignores the rest. We then wait for the server to apply the batch and repeat if some
        // stacks are left (for example a double chest with room for many stacks or a laggy batch).
        int maxRounds = 8;
        for (int round = 0; round < maxRounds && idleRounds < 2; round++) {
            api.runtime().checkCancelled();
            int beforePlayer = api.client(() -> {
                ScreenHandler handler = handler();
                if (spaceForHandler(handler, id) <= 0) return 0;
                return playerCount(id);
            });
            if (beforePlayer == 0) break;

            Integer clicks = api.client(() -> {
                ScreenHandler handler = handler();
                if (spaceForHandler(handler, id) <= 0) return 0;
                ClientPlayerEntity p = player();
                int n = 0;
                for (int i = 0; i <= 35; i++) {
                    ItemStack stack = p.getInventory().getStack(i);
                    if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) {
                        int slotId = SlotUtils.indexToId(i);
                        if (slotId < 0 || slotId >= handler.slots.size()) continue;
                        click(slotId, 0, SlotActionType.QUICK_MOVE);
                        n++;
                    }
                }
                return n;
            });
            if (clicks == null || clicks == 0) break;

            // Wait for the batch to be applied by the server (usually within 1-2 ticks); break as
            // soon as the player's sand count drops so the next batch can be sent immediately.
            int afterPlayer = beforePlayer;
            for (int t = 0; t < 4; t++) {
                api.runtime().sleepTicks(1);
                afterPlayer = api.client(() -> playerCount(id));
                if (afterPlayer < beforePlayer) break;
            }
            int delta = beforePlayer - afterPlayer;
            if (delta > 0) {
                moved += delta;
                idleRounds = 0;
            } else {
                idleRounds++;
            }
        }

        // Let the last batch settle so callers that immediately read spaceFor()/the inventory see
        // the server's final state (no stale "still has room" retry caused by the fast clicks).
        int lastPlayer = -1, lastSpace = -1;
        for (int t = 0; t < 12; t++) {
            api.runtime().checkCancelled();
            api.runtime().sleepTicks(1);
            int[] now = api.client(() -> new int[]{playerCount(id), spaceForHandler(handler(), id)});
            if (now[0] == lastPlayer && now[1] == lastSpace) break;
            lastPlayer = now[0];
            lastSpace = now[1];
        }

        return moved;
    }

    void close() {
        api.client(() -> {
            if (mc.player != null && mc.player.currentScreenHandler != null && mc.player.currentScreenHandler.syncId == syncId) {
                mc.player.closeHandledScreen();
            }
            return null;
        });
        api.runtime().sleepTicks(2);
    }

    @Override
    public String scriptType() {
        return "container";
    }

    @Override
    public String scriptDisplay() {
        return "Container(" + kind + (blockPos != null ? " @ " + blockPos.toShortString() : "") + ", " + containerSlots.size() + " slots)";
    }
}
