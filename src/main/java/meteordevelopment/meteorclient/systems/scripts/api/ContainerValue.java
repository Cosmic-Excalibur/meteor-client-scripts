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
import net.minecraft.screen.slot.Slot;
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
                if (args.isEmpty()) throw new ScriptRuntimeError("container.take(itemId, count?) expects an item id");
                String id = wantedId(args.get(0), "container.take");
                if (args.size() <= 1) return take(id);
                int count = ScriptValues.toInt(args.get(1), "container.take(count)");
                if (count < 0) return take(id);
                return takeCount(id, count);
            };
            case "swap" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("container.swap(containerSlot, inventoryIndex) expects a container slot and a player inventory index");
                int containerSlot = ScriptValues.toInt(args.get(0), "container.swap(containerSlot)");
                int inventoryIndex = ScriptValues.toInt(args.get(1), "container.swap(inventoryIndex)");
                return swap(containerSlot, inventoryIndex);
            };
            case "deposit" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("container.deposit(itemId) expects an item id");
                return deposit(wantedId(args.get(0), "container.deposit"));
            };
            case "close" -> (ScriptNativeFunction) (args, c) -> {
                close();
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on container (available: kind, pos, entity, size, slots(), get(), find(), count(), freeSlots(), spaceFor(), isFull(), take(), swap(), deposit(), close())");
        };
    }

    /** Maps a raw PlayerInventory index (0..40) to its handler slot in the currently open container. */
    private int playerHandlerSlot(ScreenHandler handler, int rawIndex) {
        for (int i = 0; i < handler.slots.size(); i++) {
            Slot slot = handler.slots.get(i);
            if (slot.inventory instanceof PlayerInventory && slot.getIndex() == rawIndex) return i;
        }
        return -1;
    }

    /** Finds a raw player inventory slot (0..35) that can receive one more item of {@code id}. */
    private static int findPlayerSlotForOne(ScreenHandler handler, List<Integer> playerSlots, int rawIndexBase, String id) {
        ClientPlayerEntity p = player();
        for (int raw = 0; raw <= 35; raw++) {
            ItemStack st = p.getInventory().getStack(raw);
            if (st.isEmpty()) {
                return raw;
            }
            if (ScriptValues.itemId(st).equals(id) && st.getCount() < st.getMaxCount()) {
                return raw;
            }
        }
        return -1;
    }

    /**
     * Moves at most {@code count} items of {@code id} from this container into the player inventory.
     * Full stacks use QUICK_MOVE; a partially needed stack is picked up and placed item by item with
     * right-clicks, then the remainder is returned to the container. Returns the number moved.
     */
    private long takeCount(String id, int count) {
        api.runtime().checkCancelled();
        long moved = 0;
        int remaining = count;
        int idle = 0;
        for (int guard = 0; guard < 64 && remaining > 0 && idle < 2; guard++) {
            api.runtime().checkCancelled();
            int[] plan = api.client(() -> {
                ScreenHandler handler = handler();
                for (int i = 0; i < containerSlots.size(); i++) {
                    ItemStack stack = containerStack(handler, i);
                    if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) {
                        return new int[]{i, stack.getCount()};
                    }
                }
                return null;
            });
            if (plan == null) break;

            int rel = plan[0];
            int stackCount = plan[1];
            int beforePlayer = api.client(() -> playerCount(id));
            final int want = Math.min(remaining, stackCount);

            if (want == stackCount) {
                api.client(() -> {
                    ScreenHandler handler = handler();
                    click(containerSlots.get(rel), 0, SlotActionType.QUICK_MOVE);
                    return null;
                });
                api.runtime().sleepTicks(2);
            } else {
                // Partial stack: pick up the whole stack, right-click player slots to place exactly
                // `want` items, then return the remainder to the same container slot.
                Integer placed = api.client(() -> {
                    ScreenHandler handler = handler();
                    if (!handler.getCursorStack().isEmpty()) return 0;
                    click(containerSlots.get(rel), 0, SlotActionType.PICKUP);
                    int done = 0;
                    for (int k = 0; k < want; k++) {
                        int raw = findPlayerSlotForOne(handler, playerSlots, 0, id);
                        if (raw < 0) break;
                        int hs = playerHandlerSlot(handler, raw);
                        if (hs < 0) break;
                        click(hs, 1, SlotActionType.PICKUP); // right click places exactly one item
                        done++;
                        if (handler.getCursorStack().isEmpty()) break;
                    }
                    if (!handler.getCursorStack().isEmpty()) {
                        // Return the unused remainder to the container slot.
                        click(containerSlots.get(rel), 0, SlotActionType.PICKUP);
                    }
                    return done;
                });
                api.runtime().sleepTicks(2);
                if (placed == null || placed <= 0) {
                    idle++;
                    continue;
                }
            }

            int afterPlayer = api.client(() -> playerCount(id));
            int delta = afterPlayer - beforePlayer;
            boolean cursorClean = api.client(() -> handler().getCursorStack().isEmpty());
            if (!cursorClean) {
                api.client(() -> {
                    ScreenHandler handler = handler();
                    if (!handler.getCursorStack().isEmpty()) {
                        click(containerSlots.get(rel), 0, SlotActionType.PICKUP);
                    }
                    return null;
                });
                api.runtime().sleepTicks(2);
            }
            if (delta > 0) {
                moved += delta;
                remaining -= delta;
                idle = 0;
            } else {
                idle++;
            }
        }
        return moved;
    }

    /**
     * Swaps a container slot with a player inventory slot (raw 0..35). Works while the container is
     * open; the player inventory click goes through the container screen handler. Returns true when
     * the swap was sent and the cursor is empty afterwards.
     */
    private Object swap(int containerSlot, int inventoryIndex) {
        if (inventoryIndex < 0 || inventoryIndex > 35) {
            throw new ScriptRuntimeError("container.swap: inventory index must be 0..35, got " + inventoryIndex);
        }
        api.runtime().checkCancelled();
        Boolean ok = api.client(() -> {
            ScreenHandler handler = handler();
            if (containerSlot < 0 || containerSlot >= containerSlots.size()) {
                throw new ScriptRuntimeError("Container slot index out of range: " + containerSlot + " (size " + containerSlots.size() + ")");
            }
            int hs = playerHandlerSlot(handler, inventoryIndex);
            if (hs < 0) throw new ScriptRuntimeError("container.swap: could not map player inventory slot " + inventoryIndex);
            if (!handler.getCursorStack().isEmpty()) throw new ScriptRuntimeError("Cursor is not empty; cannot swap slots");
            int cs = containerSlots.get(containerSlot);
            ItemStack containerStack = handler.slots.get(cs).getStack();
            ItemStack playerStack = handler.slots.get(hs).getStack();
            if (containerStack.isEmpty() && playerStack.isEmpty()) return false;
            click(cs, 0, SlotActionType.PICKUP);
            click(hs, 0, SlotActionType.PICKUP);
            if (!handler.getCursorStack().isEmpty()) click(cs, 0, SlotActionType.PICKUP);
            return true;
        });
        api.runtime().sleepTicks(2);
        Boolean clean = api.client(() -> handler().getCursorStack().isEmpty());
        return Boolean.TRUE.equals(ok) && Boolean.TRUE.equals(clean);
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
     * shift-clicks all matching stacks in batches (all clicks of a batch in the same tick, zero
     * interval between clicks) until the container has no room for the item or the player runs
     * out, then waits for the server to apply the batch and repeats if stacks remain.
     */
    private long deposit(String id) {
        api.runtime().checkCancelled();
        long moved = 0;
        int idleRounds = 0;
        // Every round shift-clicks ALL matching inventory stacks in the same client tick (zero
        // interval between clicks). The server processes the batch in order: it fills the
        // container until it is full and ignores the rest. We then wait for the server to apply
        // the batch and repeat if some stacks are left (for example a double chest with room for
        // many stacks or a laggy batch).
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
