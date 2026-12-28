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
import net.minecraft.block.BlockState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Implementation of the {@code inv} script namespace (player inventory operations). */
public final class InventoryApi implements ScriptHostValue {
    public static final int HOTBAR_START = 0;
    public static final int HOTBAR_END = 8;
    public static final int MAIN_START = 9;
    public static final int MAIN_END = 35;
    public static final int ARMOR_START = 36; // boots, leggings, chestplate, helmet (PlayerInventory order)
    public static final int OFFHAND = 40;

    private final ScriptApi api;

    public InventoryApi(ScriptApi api) {
        this.api = api;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
        return mc.player;
    }

    private static String wantedId(Object value, String what) {
        if (value instanceof ItemValue iv) return iv.id();
        if (value instanceof ItemStack st) return ScriptValues.itemId(st);
        if (value instanceof String s) return ScriptValues.normalizeId(s);
        throw new ScriptRuntimeError(what + ": expected an item id or item, got " + ScriptValues.typeName(value));
    }

    private static boolean matches(ItemStack stack, String id) {
        return !stack.isEmpty() && ScriptValues.itemId(stack).equals(id);
    }

    private static ItemValue valueAt(int index) {
        ItemStack stack = player().getInventory().getStack(index);
        return stack.isEmpty() ? null : new ItemValue(stack, index);
    }

    private static void ensurePlayerHandler() {
        if (!(player().currentScreenHandler instanceof PlayerScreenHandler)) {
            throw new ScriptRuntimeError("A container screen is open; close it before using inv operations");
        }
    }

    private static void click(int handlerSlot, int button, SlotActionType type) {
        ClientPlayerEntity p = player();
        mc.interactionManager.clickSlot(p.currentScreenHandler.syncId, handlerSlot, button, type, p);
    }

    private List<Object> allSlots(boolean includeArmor) {
        List<Object> result = new ArrayList<>();
        for (int i = 0; i <= OFFHAND; i++) {
            if (!includeArmor && i >= ARMOR_START && i <= 39) continue;
            ItemValue v = valueAt(i);
            if (v != null) result.add(v);
        }
        return result;
    }

    private int countOf(String id, int from, int to) {
        int count = 0;
        for (int i = from; i <= to; i++) {
            ItemStack stack = player().getInventory().getStack(i);
            if (matches(stack, id)) count += stack.getCount();
        }
        return count;
    }

    private ItemValue findIn(String id, int from, int to) {
        if (from <= 0 && to >= HOTBAR_END && from <= HOTBAR_END) {
            // Keep the documented hotbar-first search order for full searches.
        }
        for (int i = from; i <= to; i++) {
            ItemValue v = valueAt(i);
            if (v != null && v.id().equals(id)) return v;
        }
        return null;
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "size" -> (ScriptNativeFunction) (args, c) -> 41L;
            case "slots", "contents", "items" -> (ScriptNativeFunction) (args, c) -> {
                boolean includeArmor = args.isEmpty() || ScriptValues.truthy(args.get(0));
                return api.client(() -> new ArrayList<>(allSlots(includeArmor)));
            };
            case "get" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.get(index) expects an inventory index (0..40)");
                int index = ScriptValues.toInt(args.get(0), "inv.get(index)");
                if (index < 0 || index > 40) throw new ScriptRuntimeError("inv.get: inventory index must be 0..40, got " + index);
                return api.client(() -> valueAt(index));
            };
            case "find" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.find(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.find");
                return api.client(() -> {
                    // hotbar -> main -> offhand -> armor
                    for (int[] range : new int[][]{{0, 8}, {9, 35}, {40, 40}, {36, 39}}) {
                        ItemValue v = findIn(id, range[0], range[1]);
                        if (v != null) return v;
                    }
                    return null;
                });
            };
            case "findHotbar" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.findHotbar(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.findHotbar");
                return api.client(() -> findIn(id, 0, 8));
            };
            case "findInventory" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.findInventory(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.findInventory");
                return api.client(() -> findIn(id, 9, 35));
            };
            case "findAll" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.findAll(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.findAll");
                return api.client(() -> {
                    List<Object> result = new ArrayList<>();
                    for (int i = 0; i <= 40; i++) {
                        ItemValue v = valueAt(i);
                        if (v != null && v.id().equals(id)) result.add(v);
                    }
                    return result;
                });
            };
            case "count" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.count(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.count");
                return api.client(() -> (long) countOf(id, 0, 40));
            };
            case "held", "heldItem", "mainHand" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                ClientPlayerEntity p = player();
                return p.getMainHandStack().isEmpty() ? null : new ItemValue(p.getMainHandStack(), p.getInventory().selectedSlot);
            });
            case "offhandItem" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                ClientPlayerEntity p = player();
                return p.getOffHandStack().isEmpty() ? null : new ItemValue(p.getOffHandStack(), 40);
            });
            case "heldSlot" -> (ScriptNativeFunction) (args, c) -> api.client(() -> (long) player().getInventory().selectedSlot);
            case "select", "selectHotbar" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.select(hotbarSlot) expects a hotbar slot 0..8");
                int slot = ScriptValues.toInt(args.get(0), "inv.select(slot)");
                if (slot < 0 || slot > 8) throw new ScriptRuntimeError("inv.select: hotbar slot must be 0..8, got " + slot);
                return api.client(() -> {
                    ClientPlayerEntity p = player();
                    ensurePlayerHandler();
                    p.getInventory().selectedSlot = slot;
                    p.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
                    return true;
                });
            };
            case "swap" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("inv.swap(inventoryIndexA, inventoryIndexB) expects 2 inventory indices");
                int a = ScriptValues.toInt(args.get(0), "inv.swap(a)");
                int b = ScriptValues.toInt(args.get(1), "inv.swap(b)");
                return swap(a, b);
            };
            case "moveToHotbar" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.moveToHotbar(inventoryIndex, hotbarSlot?) expects an inventory index");
                int index = ScriptValues.toInt(args.get(0), "inv.moveToHotbar(index)");
                Integer hotbar = args.size() > 1 ? ScriptValues.toInt(args.get(1), "inv.moveToHotbar(hotbarSlot)") : null;
                return moveToHotbar(index, hotbar);
            };
            case "hold", "holdItem" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.hold(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.hold");
                return hold(id);
            };
            case "bestToolFor", "bestTool" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.bestToolFor(blockId | block) expects a block");
                Object arg = args.get(0);
                int minDurability = args.size() > 1 ? ScriptValues.toInt(args.get(1), "minDurability") : 1;
                return bestToolFor(arg, minDurability);
            };
            case "equipArmor" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.equipArmor(itemId) expects an armor item id");
                String id = wantedId(args.get(0), "inv.equipArmor");
                return equipArmor(id);
            };
            case "armor" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.armor(slot) expects 'head'/'chest'/'legs'/'feet' or 0..3");
                int index = armorIndex(args.get(0));
                return api.client(() -> valueAt(index));
            };
            case "armorSlots" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                List<Object> result = new ArrayList<>();
                for (int i = 36; i <= 39; i++) {
                    ItemValue v = valueAt(i);
                    if (v != null) result.add(v);
                }
                return result;
            });
            case "freeSlots" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                long n = 0;
                for (int i = 0; i <= 35; i++) if (player().getInventory().getStack(i).isEmpty()) n++;
                return n;
            });
            case "emptySlots" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                List<Object> list = new ArrayList<>();
                for (int i = 0; i <= 35; i++) if (player().getInventory().getStack(i).isEmpty()) list.add((long) i);
                return list;
            });
            case "isFull" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                for (int i = 0; i <= 35; i++) if (player().getInventory().getStack(i).isEmpty()) return false;
                return true;
            });
            case "spaceFor" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.spaceFor(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.spaceFor");
                return api.client(() -> (long) spaceFor(id));
            };
            case "canAccept" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.canAccept(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.canAccept");
                return api.client(() -> spaceFor(id) > 0);
            };
            case "compact", "merge" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.compact(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.compact");
                return compact(id);
            };
            case "dropLeast" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.dropLeast(itemId) expects an item id");
                String id = wantedId(args.get(0), "inv.dropLeast");
                return dropLeast(id);
            };
            case "dropSlot" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.dropSlot(index, all?) expects an inventory index");
                int index = ScriptValues.toInt(args.get(0), "inv.dropSlot(index)");
                boolean all = args.size() <= 1 || ScriptValues.truthy(args.get(1));
                return dropSlot(index, all);
            };
            case "drop" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("inv.drop(itemId, all?) expects an item id");
                String id = wantedId(args.get(0), "inv.drop");
                boolean all = args.size() <= 1 || ScriptValues.truthy(args.get(1));
                return dropItem(id, all);
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on inv (available: size(), slots(), get(), find(), findHotbar(), findInventory(), findAll(), count(), held(), offhandItem(), heldSlot(), select(), swap(), moveToHotbar(), hold(), bestToolFor(), equipArmor(), armor(), armorSlots(), freeSlots(), emptySlots(), isFull(), spaceFor(), canAccept(), compact(), dropLeast(), dropSlot(), drop())");
        };
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private int armorIndex(Object slot) {
        if (slot instanceof Number n) {
            int i = ScriptValues.toInt(slot, "armor slot");
            return switch (i) {
                case 0 -> 39; // head
                case 1 -> 38; // chest
                case 2 -> 37; // legs
                case 3 -> 36; // feet
                default -> throw new ScriptRuntimeError("inv.armor: index must be 0..3 (0=head, 1=chest, 2=legs, 3=feet)");
            };
        }
        String s = String.valueOf(slot).toLowerCase();
        return switch (s) {
            case "head", "helmet", "hat" -> 39;
            case "chest", "chestplate", "torso" -> 38;
            case "legs", "leggings", "pants" -> 37;
            case "feet", "boots", "shoes" -> 36;
            default -> throw new ScriptRuntimeError("inv.armor: unknown armor slot '" + slot + "' (use head/chest/legs/feet)");
        };
    }

    private int spaceFor(String id) {
        ClientPlayerEntity p = player();
        Item item = ScriptValues.idFromRegistry(Registries.ITEM, id);
        int maxCount = item == null ? 64 : Math.max(1, item.getMaxCount());
        int space = 0;
        for (int i = 0; i <= 35; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (stack.isEmpty()) space += maxCount;
            else if (ScriptValues.itemId(stack).equals(id)) space += Math.max(0, stack.getMaxCount() - stack.getCount());
        }
        return space;
    }

    private ItemStack stackAt(int index) {
        return player().getInventory().getStack(index);
    }

    /**
     * Converts a raw PlayerInventory index (0..8 hotbar, 9..35 main, 36 boots, 37 leggings,
     * 38 chestplate, 39 helmet, 40 offhand) to a screen-handler slot id for the player inventory.
     * SlotUtils.indexToId uses Meteor's logical armor order (helmet..boots), which is the reverse
     * of PlayerInventory.getStack's armor order, so armor must be mapped directly.
     */
    private static int handlerSlot(int index) {
        if (index >= 36 && index <= 39) {
            // PlayerScreenHandler: slot 5 = helmet (raw 39), 6 = chestplate (38), 7 = leggings (37), 8 = boots (36)
            return 44 - index;
        }
        if (index == 40) return SlotUtils.OFFHAND;
        return SlotUtils.indexToId(index);
    }

    private boolean swap(int a, int b) {
        if (a < 0 || a > 40 || b < 0 || b > 40) throw new ScriptRuntimeError("inv.swap: inventory indices must be 0..40");
        if (a == b) return true;

        api.client(() -> {
            ensurePlayerHandler();
            int ha = handlerSlot(a);
            int hb = handlerSlot(b);
            boolean aHotbar = a <= 8;
            boolean bHotbar = b <= 8;

            if (aHotbar ^ bHotbar) {
                int hotbar = aHotbar ? a : b;
                int handlerSlot = aHotbar ? hb : ha;
                click(handlerSlot, hotbar, SlotActionType.SWAP);
            } else {
                click(ha, 0, SlotActionType.PICKUP);
                click(hb, 0, SlotActionType.PICKUP);
                click(ha, 0, SlotActionType.PICKUP);
            }
            return null;
        });
        api.runtime().sleepTicks(2);

        return api.client(() -> {
            String nowA = stackAt(a).isEmpty() ? null : ScriptValues.itemId(stackAt(a));
            String nowB = stackAt(b).isEmpty() ? null : ScriptValues.itemId(stackAt(b));
            // We cannot compare against the pre-swap contents here anymore, so report success when
            // the cursor ended up empty (a failed click sequence usually leaves an item on the cursor).
            return player().currentScreenHandler.getCursorStack().isEmpty();
        });
    }

    private long moveToHotbar(int index, Integer hotbarSlot) {
        if (index >= 0 && index <= 8) {
            // Already in the hotbar: just select it.
            api.client(() -> {
                ClientPlayerEntity p = player();
                ensurePlayerHandler();
                p.getInventory().selectedSlot = index;
                p.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(index));
                return null;
            });
            return index;
        }
        if (index < 9 || index > 40) throw new ScriptRuntimeError("inv.moveToHotbar: inventory index must be 9..40 (or a hotbar slot 0..8)");

        int chosen = api.client(() -> {
            ClientPlayerEntity p = player();
            ensurePlayerHandler();
            if (stackAt(index).isEmpty()) throw new ScriptRuntimeError("inv.moveToHotbar: slot " + index + " is empty");
            int target;
            if (hotbarSlot != null) {
                if (hotbarSlot < 0 || hotbarSlot > 8) throw new ScriptRuntimeError("inv.moveToHotbar: hotbar slot must be 0..8");
                target = hotbarSlot;
            } else {
                target = -1;
                for (int i = 0; i <= 8; i++) {
                    if (p.getInventory().getStack(i).isEmpty()) {
                        target = i;
                        break;
                    }
                }
                if (target == -1) target = p.getInventory().selectedSlot;
            }
            return target;
        });

        boolean ok = swap(index, chosen);
        if (!ok) return -1;

        api.client(() -> {
            ClientPlayerEntity p = player();
            p.getInventory().selectedSlot = chosen;
            p.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(chosen));
            return null;
        });
        api.runtime().sleepTicks(1);
        return chosen;
    }

    private long hold(String id) {
        // 1. Hotbar
        Integer found = api.client(() -> {
            ensurePlayerHandler();
            for (int i = 0; i <= 8; i++) {
                if (matches(stackAt(i), id)) return i;
            }
            return -1;
        });
        int slot;
        if (found != null && found >= 0) {
            slot = found;
            api.client(() -> {
                ClientPlayerEntity p = player();
                p.getInventory().selectedSlot = found;
                p.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(found));
                return null;
            });
        } else {
            Integer inv = api.client(() -> {
                for (int i = 9; i <= 35; i++) {
                    if (matches(stackAt(i), id)) return i;
                }
                return -1;
            });
            if (inv == null || inv < 0) return -1;
            slot = (int) moveToHotbar(inv, null);
            if (slot < 0) return -1;
        }

        api.runtime().sleepTicks(1);
        Boolean ok = api.client(() -> matches(player().getMainHandStack(), id));
        return Boolean.TRUE.equals(ok) ? slot : -1;
    }

    private Object bestToolFor(Object arg, int minDurability) {
        if (minDurability < 0) throw new ScriptRuntimeError("inv.bestToolFor: minDurability must be >= 0");
        BlockState state;
        if (arg instanceof BlockValue bv) state = bv.state;
        else {
            String id = arg instanceof String s ? s : ScriptValues.toStr(arg);
            state = ScriptValues.parseBlock(id, "inv.bestToolFor").getDefaultState();
        }

        return api.client(() -> {
            ClientPlayerEntity p = player();
            ItemValue best = null;
            float bestSpeed = -1f;
            int bestRemaining = -1;

            for (int i = 0; i <= 35; i++) {
                ItemStack stack = p.getInventory().getStack(i);
                if (stack.isEmpty()) continue;
                if (!stack.isSuitableFor(state)) continue;

                int maxDamage = stack.getMaxDamage();
                int remaining = maxDamage <= 0 ? Integer.MAX_VALUE : maxDamage - stack.getDamage();
                // minDurability is the minimum remaining durability the tool is allowed to reach:
                // require remaining > minDurability (default 1), so the selected tool can mine at
                // least one block and stop at minDurability without going below it.
                if (maxDamage > 0 && remaining <= Math.max(0, minDurability)) continue;

                float speed = stack.getMiningSpeedMultiplier(state);
                if (speed > bestSpeed || (speed == bestSpeed && remaining > bestRemaining)) {
                    bestSpeed = speed;
                    bestRemaining = remaining;
                    best = new ItemValue(stack, i);
                }
            }
            return best;
        });
    }

    private boolean equipArmor(String id) {
        return api.client(() -> {
            ClientPlayerEntity p = player();
            ensurePlayerHandler();

            Item item = ScriptValues.idFromRegistry(Registries.ITEM, id);
            if (item == null) throw new ScriptRuntimeError("inv.equipArmor: unknown item id '" + id + "'");
            if (!(item instanceof ArmorItem armorItem)) throw new ScriptRuntimeError("inv.equipArmor: '" + id + "' is not armor");

            EquipmentSlot equipmentSlot = armorItem.getSlotType();
            int target = switch (equipmentSlot) {
                case HEAD -> 39;
                case CHEST -> 38;
                case LEGS -> 37;
                case FEET -> 36;
                default -> throw new ScriptRuntimeError("inv.equipArmor: unsupported armor slot " + equipmentSlot);
            };

            if (matches(stackAt(target), id)) return true;

            int source = -1;
            for (int i = 0; i <= 35; i++) {
                if (matches(stackAt(i), id)) {
                    source = i;
                    break;
                }
            }
            if (source == -1) throw new ScriptRuntimeError("inv.equipArmor: '" + id + "' was not found in the inventory");

            click(handlerSlot(source), 0, SlotActionType.PICKUP);
            click(handlerSlot(target), 0, SlotActionType.PICKUP);
            click(handlerSlot(source), 0, SlotActionType.PICKUP);
            return true;
        }) && verifyEquipArmor(id);
    }

    private boolean verifyEquipArmor(String id) {
        api.runtime().sleepTicks(2);
        return Boolean.TRUE.equals(api.client(() -> {
            for (int i = 36; i <= 39; i++) {
                if (matches(stackAt(i), id)) return true;
            }
            return false;
        }));
    }

    /**
     * Merges all matching stacks in the 0..35 player inventory into as few stacks as possible.
     * Only stack counts are moved (via PICKUP clicks); no items are dropped. The 2x2 crafting
     * grid/result, offhand and armor slots are not touched. Returns {before, after, freed} where
     * before/after are the number of matching stacks and freed is the number of freed slots.
     */
    private Object compact(String id) {
        int before = api.client(() -> {
            ensurePlayerHandler();
            int n = 0;
            for (int i = 0; i <= 35; i++) if (matches(stackAt(i), id)) n++;
            return n;
        });

        for (int guard = 0; guard < 24; guard++) {
            int[] move = api.client(() -> {
                ensurePlayerHandler();
                ItemStack source = null;
                int sourceSlot = -1;
                int targetSlot = -1;
                int targetSpace = 0;
                for (int i = 0; i <= 35; i++) {
                    ItemStack st = stackAt(i);
                    if (!matches(st, id)) continue;
                    if (source == null || st.getCount() < source.getCount()) {
                        source = st;
                        sourceSlot = i;
                    }
                }
                if (source == null) return null;
                // Prefer filling the fullest stack that still has room, to minimize the number of stacks.
                int bestCount = -1;
                for (int i = 0; i <= 35; i++) {
                    if (i == sourceSlot) continue;
                    ItemStack st = stackAt(i);
                    if (st.isEmpty() || !ScriptValues.itemId(st).equals(id)) continue;
                    int space = Math.max(0, st.getMaxCount() - st.getCount());
                    if (space > 0 && st.getCount() > bestCount) {
                        bestCount = st.getCount();
                        targetSlot = i;
                        targetSpace = space;
                    }
                }
                if (targetSlot < 0) return null;
                // If the only possible source is already full, there is nothing to move.
                return new int[]{sourceSlot, targetSlot, targetSpace};
            });
            if (move == null) break;

            int sourceSlot = move[0];
            int targetSlot = move[1];
            final int sSlot = sourceSlot;
            final int tSlot = targetSlot;
            api.client(() -> {
                ensurePlayerHandler();
                click(handlerSlot(sSlot), 0, SlotActionType.PICKUP);
                click(handlerSlot(tSlot), 0, SlotActionType.PICKUP);
                for (int i = 0; i < 3 && !player().currentScreenHandler.getCursorStack().isEmpty(); i++) {
                    click(handlerSlot(sSlot), 0, SlotActionType.PICKUP);
                }
                return null;
            });
            api.runtime().sleepTicks(2);
        }

        int after = api.client(() -> {
            ensurePlayerHandler();
            for (int i = 0; i < 3 && !player().currentScreenHandler.getCursorStack().isEmpty(); i++) {
                // Safety: never leave an item on the cursor after merging.
                int dest = -1;
                for (int j = 0; j <= 35; j++) if (stackAt(j).isEmpty()) { dest = j; break; }
                if (dest < 0) break;
                click(handlerSlot(dest), 0, SlotActionType.PICKUP);
            }
            int n = 0;
            for (int i = 0; i <= 35; i++) if (matches(stackAt(i), id)) n++;
            return n;
        });

        int freeAfter = api.client(() -> {
            int n = 0;
            for (int i = 0; i <= 35; i++) if (stackAt(i).isEmpty()) n++;
            return n;
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("before", (long) before);
        result.put("after", (long) after);
        result.put("freed", (long) Math.max(0, before - after));
        result.put("freeSlots", (long) freeAfter);
        return result;
    }

    /** Drops the whole least-count matching stack in 0..35. Returns {slot, count} or null. */
    private Object dropLeast(String id) {
        Integer slot = api.client(() -> {
            ensurePlayerHandler();
            int best = -1;
            int bestCount = Integer.MAX_VALUE;
            for (int i = 0; i <= 35; i++) {
                ItemStack st = stackAt(i);
                if (matches(st, id) && st.getCount() < bestCount) {
                    bestCount = st.getCount();
                    best = i;
                }
            }
            return best;
        });
        if (slot == null || slot < 0) return null;
        int count = api.client(() -> stackAt(slot).getCount());
        dropSlot(slot, true);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("slot", (long) slot);
        result.put("count", (long) count);
        return result;
    }

    private Object dropSlot(int index, boolean all) {
        if (index < 0 || index > 40) throw new ScriptRuntimeError("inv.dropSlot: inventory index must be 0..40");
        api.client(() -> {
            ensurePlayerHandler();
            if (stackAt(index).isEmpty()) return null;
            click(handlerSlot(index), all ? 1 : 0, SlotActionType.THROW);
            return null;
        });
        api.runtime().sleepTicks(2);
        return true;
    }

    private Object dropItem(String id, boolean all) {
        Integer index = api.client(() -> {
            for (int i = 0; i <= 35; i++) {
                if (matches(stackAt(i), id)) return i;
            }
            return -1;
        });
        if (index == null || index < 0) return false;
        return dropSlot(index, all);
    }

    /** Low-level helper used by the crafting API: moves a player inventory stack with a click. */
    int handlerSlotForInventory(int invIndex) {
        return handlerSlot(invIndex);
    }

    @Override
    public String scriptType() {
        return "inv";
    }

    @Override
    public String scriptDisplay() {
        return "inv";
    }
}
