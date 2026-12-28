/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import meteordevelopment.meteorclient.utils.ScreenLayering;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.ShapelessRecipe;
import net.minecraft.registry.Registries;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Implementation of the {@code craft} script namespace: crafts recipes from the player's inventory
 * using the 2x2 player grid, or a nearby crafting table for 3x3 recipes.
 */
public final class CraftApi implements ScriptHostValue {
    private final ScriptApi api;

    public CraftApi(ScriptApi api) {
        this.api = api;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null || mc.world == null) throw new ScriptRuntimeError("Player is not in a world");
        return mc.player;
    }

    private static void click(int slotId, int button, SlotActionType type) {
        ClientPlayerEntity p = player();
        mc.interactionManager.clickSlot(p.currentScreenHandler.syncId, slotId, button, type, p);
    }

    private static String itemId(Object value, String what) {
        if (value instanceof ItemValue iv) return iv.id();
        if (value instanceof String s) return ScriptValues.normalizeId(s);
        throw new ScriptRuntimeError(what + ": expected an item id or item, got " + ScriptValues.typeName(value));
    }

    private static Map<String, Integer> inventoryCounts() {
        Map<String, Integer> counts = new HashMap<>();
        ClientPlayerEntity p = player();
        for (int i = 0; i <= 35; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (!stack.isEmpty()) counts.merge(ScriptValues.itemId(stack), stack.getCount(), Integer::sum);
        }
        ItemStack offhand = p.getInventory().getStack(40);
        if (!offhand.isEmpty()) counts.merge(ScriptValues.itemId(offhand), offhand.getCount(), Integer::sum);
        return counts;
    }

    private static int findInventorySlot(String id) {
        ClientPlayerEntity p = player();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i <= 35; i++) {
                ItemStack stack = p.getInventory().getStack(i);
                if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id)) return i;
            }
            if (pass == 0 && !p.getInventory().getStack(40).isEmpty() && ScriptValues.itemId(p.getInventory().getStack(40)).equals(id)) return 40;
            if (pass == 0) break;
        }
        return -1;
    }

    private static int findInventorySlotWithSpace(String id, int needed) {
        ClientPlayerEntity p = player();
        for (int i = 0; i <= 35; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (!stack.isEmpty() && ScriptValues.itemId(stack).equals(id) && stack.getMaxCount() - stack.getCount() >= needed) return i;
        }
        return -1;
    }

    private static int findEmptyInventorySlot() {
        for (int i = 0; i <= 35; i++) {
            if (player().getInventory().getStack(i).isEmpty()) return i;
        }
        return -1;
    }

    private static int emptySlotInCurrentScreen() {
        int inv = findEmptyInventorySlot();
        if (inv < 0) return -1;
        return SlotUtils.indexToId(inv);
    }

    // ------------------------------------------------------------------
    // Recipe planning
    // ------------------------------------------------------------------

    private record Cell(int gridSlot, Ingredient ingredient) {}
    private record Placement(int gridSlot, String itemId) {}

    private static final class RecipePlan {
        final Recipe<?> recipe;
        final boolean table;
        final int gridWidth;
        final int gridCount;
        final int resultSlot;
        final String outputId;
        final int outputCount;

        RecipePlan(Recipe<?> recipe, boolean table, String outputId, int outputCount) {
            this.recipe = recipe;
            this.table = table;
            this.gridWidth = table ? 3 : 2;
            this.gridCount = table ? 9 : 4;
            this.resultSlot = 0;
            this.outputId = outputId;
            this.outputCount = outputCount;
        }
    }

    private List<Cell> cellsFor(Recipe<?> recipe, boolean table) {
        int width = table ? 3 : 2;
        List<Cell> cells = new ArrayList<>();
        List<Ingredient> ingredients = recipe.getIngredients();

        if (recipe instanceof ShapedRecipe shaped) {
            int w = shaped.getWidth();
            int h = shaped.getHeight();
            for (int row = 0; row < h; row++) {
                for (int col = 0; col < w; col++) {
                    int index = row * w + col;
                    if (index >= ingredients.size()) continue;
                    Ingredient ingredient = ingredients.get(index);
                    if (ingredient == null || ingredient.isEmpty()) continue;
                    cells.add(new Cell(1 + row * width + col, ingredient));
                }
            }
        } else {
            int i = 0;
            for (Ingredient ingredient : ingredients) {
                if (ingredient == null || ingredient.isEmpty()) {
                    i++;
                    continue;
                }
                if (i >= width * width) return null;
                cells.add(new Cell(1 + i, ingredient));
                i++;
            }
        }
        return cells;
    }

    /** Builds a per-craft placement plan from current inventory; null when ingredients are missing. */
    private List<Placement> planPlacement(RecipePlan plan, Map<String, Integer> available) {
        List<Cell> cells = cellsFor(plan.recipe, plan.table);
        if (cells == null) return null;

        Map<String, Integer> counts = new HashMap<>(available);
        List<Placement> placements = new ArrayList<>(cells.size());

        for (Cell cell : cells) {
            String chosen = null;
            for (ItemStack matching : cell.ingredient.getMatchingStacks()) {
                if (matching == null || matching.isEmpty()) continue;
                String id = ScriptValues.itemId(matching);
                int have = counts.getOrDefault(id, 0);
                if (have > 0) {
                    chosen = id;
                    counts.put(id, have - 1);
                    break;
                }
            }
            if (chosen == null) return null;
            placements.add(new Placement(cell.gridSlot, chosen));
        }
        return placements;
    }

    private static void log(String message, RecipePlan plan) {
        meteordevelopment.meteorclient.MeteorClient.LOG.warn("[Script Craft] {} (recipe {}, output {})", message, plan.recipe.getId(), plan.outputId);
    }

    private String outputIdOf(Recipe<?> recipe) {
        ItemStack out = recipe.getOutput(mc.world.getRegistryManager());
        if (out == null || out.isEmpty()) return null;
        return ScriptValues.itemId(out);
    }

    private int outputCountOf(Recipe<?> recipe) {
        ItemStack out = recipe.getOutput(mc.world.getRegistryManager());
        return out == null ? 0 : out.getCount();
    }

    private List<RecipePlan> candidatesFor(String targetId) {
        List<RecipePlan> twoByTwo = new ArrayList<>();
        List<RecipePlan> threeByThree = new ArrayList<>();
        for (CraftingRecipe recipe : mc.world.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
            if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) continue;
            String outId = outputIdOf(recipe);
            if (outId == null || !outId.equals(targetId)) continue;
            int outCount = outputCountOf(recipe);
            if (outCount <= 0) continue;

            boolean fits2 = recipe.fits(2, 2);
            boolean fits3 = recipe.fits(3, 3);
            if (fits2) twoByTwo.add(new RecipePlan(recipe, false, outId, outCount));
            else if (fits3) threeByThree.add(new RecipePlan(recipe, true, outId, outCount));
        }
        List<RecipePlan> result = new ArrayList<>(twoByTwo.size() + threeByThree.size());
        result.addAll(twoByTwo);
        result.addAll(threeByThree);
        return result;
    }

    private RecipePlan choosePlan(String targetId, Map<String, Integer> available, boolean requireTableAvailable) {
        for (RecipePlan plan : candidatesFor(targetId)) {
            if (plan.table && requireTableAvailable && !hasNearbyTable()) continue;
            if (planPlacement(plan, available) != null) return plan;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Crafting table handling
    // ------------------------------------------------------------------

    private BlockPos findNearbyTable() {
        if (mc.player == null || mc.world == null) return null;
        BlockPos center = mc.player.getBlockPos();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
                    BlockState state = mc.world.getBlockState(pos);
                    if (!ScriptValues.blockId(state.getBlock()).equals("minecraft:crafting_table")) continue;
                    double d = pos.getSquaredDistance(center);
                    if (d < bestDist) {
                        bestDist = d;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private boolean hasNearbyTable() {
        return findNearbyTable() != null;
    }

    private void openTable(BlockPos pos) {
        ClientPlayerEntity p = player();
        if (p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5 + 0.05) {
            throw new ScriptRuntimeError("Crafting table at " + pos.toShortString() + " is out of reach (move closer)");
        }
        if (p.currentScreenHandler != null && !(p.currentScreenHandler instanceof PlayerScreenHandler)) {
            p.closeHandledScreen();
        }

        Direction face = ScriptValues.directionTowardPlayer(pos);
        Vec3d hit = Vec3d.ofCenter(pos).add(face.getOffsetX() * 0.49, face.getOffsetY() * 0.49, face.getOffsetZ() * 0.49);
        // Opening the table is a block use: must not be sneaking (or a held block would be placed).
        var result = SneakUtils.callWithSneak(false,
            () -> mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, face, pos, false)));
        if (result == ActionResult.FAIL) throw new ScriptRuntimeError("Failed to open crafting table at " + pos.toShortString());
        if (result.isAccepted()) p.swingHand(Hand.MAIN_HAND);
    }

    private boolean waitForTable(long timeoutTicks) {
        long start = api.manager().getClientTicks();
        while (true) {
            api.runtime().checkCancelled();
            Boolean open = api.client(() -> {
                ClientPlayerEntity p = player();
                return ScreenLayering.isHandledScreenVisible() && p.currentScreenHandler instanceof CraftingScreenHandler;
            });
            if (Boolean.TRUE.equals(open)) {
                api.client(() -> {
                    if (player().currentScreenHandler != null) api.runtime().markScriptScreen(player().currentScreenHandler.syncId);
                    return null;
                });
                api.runtime().sleepTicks(2);
                return true;
            }
            if (api.manager().getClientTicks() - start >= timeoutTicks) return false;
            api.runtime().sleepTicks(1);
        }
    }

    private void closeTable() {
        api.client(() -> {
            ClientPlayerEntity p = player();
            if (p.currentScreenHandler instanceof CraftingScreenHandler) p.closeHandledScreen();
            return null;
        });
        api.runtime().sleepTicks(2);
    }

    // ------------------------------------------------------------------
    // Crafting steps (client thread)
    // ------------------------------------------------------------------

    private List<Placement> placeOneCraft(RecipePlan plan) {
        ScreenHandler handler = player().currentScreenHandler;
        if (plan.table && !(handler instanceof CraftingScreenHandler)) throw new ScriptRuntimeError("Crafting table is no longer open");
        if (!plan.table && !(handler instanceof PlayerScreenHandler)) throw new ScriptRuntimeError("A container screen is open; close it before crafting in the player grid");

        if (!handler.getCursorStack().isEmpty()) throw new ScriptRuntimeError("Cursor is not empty; cannot start crafting");
        for (int i = 1; i <= plan.gridCount; i++) {
            if (!handler.slots.get(i).getStack().isEmpty()) throw new ScriptRuntimeError("Crafting grid is not empty; cannot start crafting");
        }
        if (!handler.slots.get(plan.resultSlot).getStack().isEmpty()) throw new ScriptRuntimeError("Crafting result slot is not empty; cannot start crafting");

        List<Placement> placements = planPlacement(plan, inventoryCounts());
        if (placements == null) return null;

        // Group placements by ingredient so a stack is picked up once, every target grid cell is
        // right-clicked, and the remainder is put back once (4 sand = 6 clicks instead of 12).
        Map<String, List<Integer>> byItem = new java.util.LinkedHashMap<>();
        for (Placement placement : placements) byItem.computeIfAbsent(placement.itemId, k -> new ArrayList<>()).add(placement.gridSlot);

        for (Map.Entry<String, List<Integer>> entry : byItem.entrySet()) {
            int inv = findInventorySlot(entry.getKey());
            if (inv < 0) return null;
            int invSlot = SlotUtils.indexToId(inv);
            if (invSlot < 0) throw new ScriptRuntimeError("Cannot map inventory slot " + inv + " to a screen slot");

            click(invSlot, 0, SlotActionType.PICKUP);
            for (int gridSlot : entry.getValue()) click(gridSlot, 1, SlotActionType.PICKUP); // right click places one item
            if (!handler.getCursorStack().isEmpty()) click(invSlot, 0, SlotActionType.PICKUP); // return the rest of the stack
            if (!handler.getCursorStack().isEmpty()) throw new ScriptRuntimeError("Crafting left an item on the cursor after placing ingredients");
        }
        return placements;
    }

    /** Checks that the server accepted the ingredient placement and computed the expected result. */
    private boolean verifyPlacement(RecipePlan plan, List<Placement> placements) {
        ScreenHandler handler = player().currentScreenHandler;
        if (plan.table && !(handler instanceof CraftingScreenHandler)) return false;
        if (!plan.table && !(handler instanceof PlayerScreenHandler)) return false;
        if (!handler.getCursorStack().isEmpty()) return false;

        for (Placement placement : placements) {
            ItemStack stack = handler.slots.get(placement.gridSlot).getStack();
            if (stack.isEmpty() || !ScriptValues.itemId(stack).equals(placement.itemId)) return false;
        }
        ItemStack result = handler.slots.get(plan.resultSlot).getStack();
        return !result.isEmpty() && ScriptValues.itemId(result).equals(plan.outputId);
    }

    private boolean gridEmpty(RecipePlan plan) {
        ScreenHandler handler = player().currentScreenHandler;
        for (int i = 1; i <= plan.gridCount; i++) {
            if (!handler.slots.get(i).getStack().isEmpty()) return false;
        }
        return true;
    }

    private void cleanupGrid(RecipePlan plan) {
        ScreenHandler handler = player().currentScreenHandler;
        for (int pass = 0; pass < 4; pass++) {
            boolean any = false;
            for (int i = 1; i <= plan.gridCount; i++) {
                if (handler.slots.get(i).getStack().isEmpty()) continue;
                any = true;
                click(i, 0, SlotActionType.PICKUP);
                int dest = emptySlotInCurrentScreen();
                if (dest >= 0) click(dest, 0, SlotActionType.PICKUP);
                else click(i, 0, SlotActionType.PICKUP);
            }
            if (!any) return;
        }
    }

    /** Takes the result of one craft with a single shift-click. Returns the count taken, 0 when there is no room, or -1 when the result slot is empty. */
    private int takeResult(RecipePlan plan) {
        ScreenHandler handler = player().currentScreenHandler;
        ItemStack result = handler.slots.get(plan.resultSlot).getStack();
        if (result.isEmpty()) return -1;

        String id = ScriptValues.itemId(result);
        if (!id.equals(plan.outputId)) {
            throw new ScriptRuntimeError("Crafting produced unexpected item '" + id + "' (expected '" + plan.outputId + "')");
        }
        if (!handler.getCursorStack().isEmpty()) return -1;
        int count = result.getCount();
        if (findInventorySlotWithSpace(id, count) < 0 && findEmptyInventorySlot() < 0) return 0;

        // Shift-clicking the result consumes the ingredients once and moves the result straight
        // into the inventory (no cursor pickup/drop pair).
        click(plan.resultSlot, 0, SlotActionType.QUICK_MOVE);
        return count;
    }

    private void verifyAfterCraft(RecipePlan plan) {
        ScreenHandler handler = player().currentScreenHandler;
        if (!handler.getCursorStack().isEmpty()) throw new ScriptRuntimeError("Crafting left an item on the cursor");
        if (!handler.slots.get(plan.resultSlot).getStack().isEmpty()) throw new ScriptRuntimeError("Crafting result was not taken");
        if (!gridEmpty(plan)) {
            cleanupGrid(plan);
            throw new ScriptRuntimeError("Crafting grid was not empty after crafting");
        }
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    /** Ensures the expected crafting screen handler is active; closes a container if needed. */
    private boolean ensureCraftHandler(RecipePlan plan) {
        for (int i = 0; i < 6; i++) {
            Boolean ok = api.client(() -> {
                ClientPlayerEntity p = player();
                if (plan.table) return p.currentScreenHandler instanceof CraftingScreenHandler;
                if (p.currentScreenHandler instanceof PlayerScreenHandler) return true;
                if (p.currentScreenHandler != null) {
                    if (p.currentScreenHandler instanceof CraftingScreenHandler) {
                        // A crafting table is open but the next recipe fits the 2x2 grid; close it.
                    }
                    p.closeHandledScreen();
                }
                return false;
            });
            if (Boolean.TRUE.equals(ok)) return true;
            api.runtime().sleepTicks(1);
        }
        return false;
    }

    /** Best-effort recovery after an interrupted craft: clear cursor and grid so the next attempt starts clean. */
    private void recoverCraft(RecipePlan plan) {
        try {
            api.client(() -> {
                ClientPlayerEntity p = player();
                ScreenHandler handler = p.currentScreenHandler;
                if (handler == null) return null;

                if (!handler.getCursorStack().isEmpty()) {
                    for (int i = 0; i <= 35; i++) {
                        if (handler.slots.get(SlotUtils.indexToId(i)).getStack().isEmpty()) {
                            click(SlotUtils.indexToId(i), 0, SlotActionType.PICKUP);
                            break;
                        }
                    }
                }

                int gridCount = plan.table ? 9 : 4;
                for (int pass = 0; pass < 3; pass++) {
                    boolean any = false;
                    for (int slot = 1; slot <= gridCount && slot < handler.slots.size(); slot++) {
                        if (handler.slots.get(slot).getStack().isEmpty()) continue;
                        any = true;
                        click(slot, 0, SlotActionType.PICKUP);
                        int dest = emptySlotInCurrentScreen();
                        if (dest >= 0) click(dest, 0, SlotActionType.PICKUP);
                        else click(slot, 0, SlotActionType.PICKUP);
                    }
                    if (!any) break;
                }
                return null;
            });
        } catch (Throwable ignored) {
        }
        api.runtime().sleepTicks(1);
    }

    private Object make(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("craft.make(itemId, count?) expects an item id");
        // Scripts run with UI open. Crafting clicks go through the player's own screen handler; if a
        // container screen happens to be open, close it so the 2x2 grid/player slots are targeted.
        api.client(() -> {
            ClientPlayerEntity p = player();
            if (p.currentScreenHandler != null && !(p.currentScreenHandler instanceof PlayerScreenHandler)) {
                p.closeHandledScreen();
            }
            return null;
        });
        api.runtime().sleepTicks(2);
        String targetId = itemId(args.get(0), "craft.make");
        long wanted = args.size() > 1 ? ScriptValues.toLong(args.get(1), "count") : 1L;
        if (wanted <= 0) return 0L;

        RecipePlan plan = api.client(() -> choosePlan(targetId, inventoryCounts(), true));
        if (plan == null) {
            // Report a more useful error: does a recipe exist at all, and is a table missing?
            boolean recipeExists = api.client(() -> !candidatesFor(targetId).isEmpty());
            if (!recipeExists) throw new ScriptRuntimeError("No crafting recipe found for '" + targetId + "'");
            boolean needsTable = api.client(() -> candidatesFor(targetId).stream().allMatch(p -> p.table));
            if (needsTable) throw new ScriptRuntimeError("Crafting '" + targetId + "' requires a nearby crafting table (within 8 blocks)");
            throw new ScriptRuntimeError("Not enough ingredients to craft '" + targetId + "'");
        }

        boolean tableOpened = false;
        try {
            if (plan.table) {
                BlockPos table = api.client(this::findNearbyTable);
                if (table == null) throw new ScriptRuntimeError("Crafting '" + targetId + "' requires a nearby crafting table (within 8 blocks)");
                api.client(() -> {
                    openTable(table);
                    return null;
                });
                if (!waitForTable(60)) {
                    throw new ScriptRuntimeError("Timed out opening the crafting table");
                }
                tableOpened = true;
            }

            long crafted = 0;
            int failures = 0;
            while (crafted < wanted) {
                api.runtime().checkCancelled();

                // If a container screen opened while crafting, close it (the 2x2 grid lives on the
                // player's own screen handler); a player inventory screen is fine and needs no
                // change. Keep the Meteor GUI visible when it is layered over the container.
                if (!ensureCraftHandler(plan)) {
                    failures++;
                    if (failures >= 3) break;
                    api.runtime().sleepTicks(1);
                    continue;
                }

                final RecipePlan current = plan;
                List<Placement> placements;
                try {
                    placements = api.client(() -> placeOneCraft(current));
                } catch (RuntimeException ex) {
                    log("Crafting state was interrupted (" + ex.getMessage() + "); recovering and retrying.", current);
                    recoverCraft(current);
                    failures++;
                    if (failures >= 4) throw ex;
                    continue;
                }
                if (placements == null) break;

                // Poll every tick instead of sleeping a fixed number of ticks: normally the server
                // has the result ready on the next tick.
                boolean placedOk = false;
                for (int attempt = 0; attempt < 8 && !placedOk; attempt++) {
                    placedOk = Boolean.TRUE.equals(api.client(() -> verifyPlacement(current, placements)));
                    if (!placedOk) api.runtime().sleepTicks(1);
                }
                if (!placedOk) {
                    log("Ingredient placement was not accepted; cleaning the grid and retrying.", current);
                    recoverCraft(current);
                    failures++;
                    if (failures >= 4) break;
                    continue;
                }

                // Shift-click the result into the inventory. 0 means the inventory has no room:
                // clean the grid and return the partial progress so the caller can free a slot.
                int taken = -1;
                for (int attempt = 0; attempt < 4 && taken == -1; attempt++) {
                    taken = api.client(() -> takeResult(current));
                    if (taken == -1) api.runtime().sleepTicks(1);
                }
                if (taken == 0) {
                    recoverCraft(current);
                    break;
                }
                if (taken < 0) {
                    recoverCraft(current);
                    failures++;
                    if (failures >= 2) break;
                    continue;
                }

                boolean settled = false;
                int gridSlots = current.table ? 9 : 4;
                for (int attempt = 0; attempt < 8; attempt++) {
                    settled = Boolean.TRUE.equals(api.client(() -> {
                        ScreenHandler handler = player().currentScreenHandler;
                        if (handler == null || !handler.getCursorStack().isEmpty()) return false;
                        if (!handler.slots.get(0).getStack().isEmpty()) return false;
                        for (int slot = 1; slot <= gridSlots; slot++) if (!handler.slots.get(slot).getStack().isEmpty()) return false;
                        return true;
                    }));
                    if (settled) break;
                    api.runtime().sleepTicks(1);
                }
                if (!settled) {
                    log("Crafting result did not settle; recovering and retrying.", current);
                    recoverCraft(current);
                    failures++;
                    if (failures >= 3) break;
                    continue;
                }

                crafted += taken;
                failures = 0;

                // Recipe selection may need to be revisited after ingredients are consumed.
                if (crafted < wanted) {
                    RecipePlan next = api.client(() -> choosePlan(targetId, inventoryCounts(), true));
                    if (next == null) break;
                    plan = next;
                    if (plan.table && !tableOpened) {
                        // A 2x2 recipe was used first but now only a 3x3 recipe remains; open a table.
                        BlockPos table = api.client(this::findNearbyTable);
                        if (table == null) break;
                        api.client(() -> {
                            openTable(table);
                            return null;
                        });
                        if (!waitForTable(60)) break;
                        tableOpened = true;
                    }
                }
            }
            return crafted;
        } finally {
            if (tableOpened) closeTable();
        }
    }

    private Object canMake(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("craft.canMake(itemId, count?) expects an item id");
        String targetId = itemId(args.get(0), "craft.canMake");
        long wanted = args.size() > 1 ? ScriptValues.toLong(args.get(1), "count") : 1L;

        return api.client(() -> {
            Map<String, Integer> counts = inventoryCounts();
            RecipePlan plan = choosePlan(targetId, counts, false);
            if (plan == null) return false;
            if (plan.table && !hasNearbyTable()) return false;

            long crafted = 0;
            while (crafted < wanted) {
                List<Placement> placements = planPlacement(plan, counts);
                if (placements == null) break;
                for (Placement p : placements) counts.merge(p.itemId, -1, Integer::sum);
                crafted += plan.outputCount;
            }
            return crafted >= wanted;
        });
    }

    // ------------------------------------------------------------------
    // Low-level 2x2 player-grid access (for scripts that manage inventory space themselves)
    // ------------------------------------------------------------------

    private static ScreenHandler playerHandlerOrThrow() {
        ScreenHandler handler = player().currentScreenHandler;
        if (!(handler instanceof PlayerScreenHandler)) {
            throw new ScriptRuntimeError("A container screen is open; close it before using the 2x2 crafting grid");
        }
        return handler;
    }

    /** Returns the current 2x2 grid contents (non-empty ItemValues, slot = grid slot 1..4). */
    private Object grid() {
        return api.client(() -> {
            ScreenHandler handler = playerHandlerOrThrow();
            List<Object> result = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                ItemStack st = handler.slots.get(i).getStack();
                if (!st.isEmpty()) result.add(new ItemValue(st, i));
            }
            return result;
        });
    }

    /** Returns the current 2x2 result stack, or null when empty. */
    private Object result() {
        return api.client(() -> {
            ScreenHandler handler = playerHandlerOrThrow();
            ItemStack st = handler.slots.get(0).getStack();
            return st.isEmpty() ? null : new ItemValue(st, 0);
        });
    }

    /**
     * Places up to {@code count} (default 4) items of {@code itemId} into empty 2x2 grid cells,
     * one item per cell. Leaves the result in the result slot (does not take it). Returns the
     * number of items placed.
     */
    private Object place2x2(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("craft.place(itemId, count?) expects an item id");
        String id = itemId(args.get(0), "craft.place");
        int wanted = args.size() > 1 ? ScriptValues.toInt(args.get(1), "craft.place(count)") : 4;
        if (wanted < 1 || wanted > 4) throw new ScriptRuntimeError("craft.place: count must be 1..4");
        return api.client(() -> {
            ScreenHandler handler = playerHandlerOrThrow();
            if (!handler.getCursorStack().isEmpty()) throw new ScriptRuntimeError("Cursor is not empty; cannot place ingredients");

            List<Integer> targets = new ArrayList<>();
            for (int gridSlot = 1; gridSlot <= 4 && targets.size() < wanted; gridSlot++) {
                if (handler.slots.get(gridSlot).getStack().isEmpty()) targets.add(gridSlot);
            }
            if (targets.isEmpty()) return 0L;

            int inv = findInventorySlot(id);
            if (inv < 0) return 0L;
            int invSlot = SlotUtils.indexToId(inv);
            if (invSlot < 0) return 0L;

            // Pick up the stack once, right-click each target cell, then put the rest back once.
            click(invSlot, 0, SlotActionType.PICKUP);
            for (int gridSlot : targets) click(gridSlot, 1, SlotActionType.PICKUP);
            if (!handler.getCursorStack().isEmpty()) click(invSlot, 0, SlotActionType.PICKUP);
            return (long) targets.size();
        });
    }

    /**
     * Takes the 2x2 result if the player inventory has room for it (an empty slot or a matching
     * stack with enough space). Returns the number taken (0 when empty or no room; the result is
     * left untouched in that case so the caller can free a slot and retry).
     */
    private Object takeResult() {
        for (int attempt = 0; attempt < 4; attempt++) {
            Long moved = api.client(() -> {
                ScreenHandler handler = playerHandlerOrThrow();
                if (!handler.getCursorStack().isEmpty()) return 0L;
                ItemStack resultStack = handler.slots.get(0).getStack();
                if (resultStack.isEmpty()) return 0L;
                String id = ScriptValues.itemId(resultStack);
                int count = resultStack.getCount();
                if (findInventorySlotWithSpace(id, count) < 0 && findEmptyInventorySlot() < 0) return 0L;

                // One shift-click consumes the ingredients and moves the result into the inventory.
                click(0, 0, SlotActionType.QUICK_MOVE);
                return (long) count;
            });
            if (moved == null || moved <= 0) return 0L;

            for (int i = 0; i < 6; i++) {
                api.runtime().sleepTicks(1);
                Boolean settled = api.client(() -> {
                    ScreenHandler handler = playerHandlerOrThrow();
                    if (!handler.slots.get(0).getStack().isEmpty()) return false;
                    for (int slot = 1; slot <= 4; slot++) if (!handler.slots.get(slot).getStack().isEmpty()) return false;
                    return true;
                });
                if (Boolean.TRUE.equals(settled)) return moved;
            }
        }
        return 0L;
    }

    /** Returns items from the 2x2 grid back to the player inventory (best effort). */
    private Object clearGrid() {
        long moved = 0;
        for (int pass = 0; pass < 4; pass++) {
            Boolean any = api.client(() -> {
                ScreenHandler handler = playerHandlerOrThrow();
                boolean had = false;
                for (int i = 1; i <= 4; i++) {
                    if (handler.slots.get(i).getStack().isEmpty()) continue;
                    had = true;
                    click(i, 0, SlotActionType.PICKUP);
                    int dest = emptySlotInCurrentScreen();
                    if (dest >= 0) click(dest, 0, SlotActionType.PICKUP);
                    else click(i, 0, SlotActionType.PICKUP);
                }
                return had;
            });
            if (!Boolean.TRUE.equals(any)) break;
            moved++;
            api.runtime().sleepTicks(2);
        }
        return moved;
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "make", "craft" -> (ScriptNativeFunction) (args, c) -> make(args);
            case "canMake" -> (ScriptNativeFunction) (args, c) -> canMake(args);
            case "grid" -> (ScriptNativeFunction) (args, c) -> grid();
            case "result" -> (ScriptNativeFunction) (args, c) -> result();
            case "place" -> (ScriptNativeFunction) (args, c) -> place2x2(args);
            case "takeResult" -> (ScriptNativeFunction) (args, c) -> takeResult();
            case "clearGrid" -> (ScriptNativeFunction) (args, c) -> clearGrid();
            case "close" -> (ScriptNativeFunction) (args, c) -> {
                closeTable();
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on craft (available: make(), canMake(), grid(), result(), place(), takeResult(), clearGrid(), close())");
        };
    }

    @Override
    public String scriptType() {
        return "craft";
    }

    @Override
    public String scriptDisplay() {
        return "craft";
    }
}
