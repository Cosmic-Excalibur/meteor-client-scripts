/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.ScriptRuntime;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DropperBlock;
import net.minecraft.block.HopperBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.resource.DefaultResourcePack;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Implementation of the {@code world} script namespace. */
public final class WorldApi implements ScriptHostValue {
    private final ScriptApi api;

    public WorldApi(ScriptApi api) {
        this.api = api;
    }

    private static ClientWorld world() {
        if (mc.world == null || mc.player == null) throw new ScriptRuntimeError("Not in a world");
        return mc.world;
    }

    private static ClientPlayerEntity player() {
        if (mc.player == null) throw new ScriptRuntimeError("Player is not available");
        return mc.player;
    }

    private static boolean isLoaded(BlockPos pos) {
        ClientWorld w = world();
        return w.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static BlockState stateAt(BlockPos pos) {
        if (pos.getY() < world().getBottomY() || pos.getY() > world().getTopY()) return null;
        if (!isLoaded(pos)) return null;
        return world().getBlockState(pos);
    }

    private static BlockValue blockAt(BlockPos pos) {
        BlockState state = stateAt(pos);
        return state == null ? null : new BlockValue(pos, state);
    }

    /** Server block-interaction limit in Paper 1.20.1: eye to block centre <= 6.0 blocks. */
    public static final double SERVER_BLOCK_REACH = 6.0;

    private static void checkReach(BlockPos pos) {
        checkReach(pos, 4.5);
    }

    private static void checkReach(BlockPos pos, double reach) {
        ClientPlayerEntity p = player();
        if (p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > reach * reach + 0.05) {
            throw new ScriptRuntimeError("Block at " + pos.toShortString() + " is out of reach (move closer; reach " + ScriptValues.formatDouble(reach) + ")");
        }
    }

    private static void checkEntityReach(Entity entity) {
        ClientPlayerEntity p = player();
        if (p.getEyePos().squaredDistanceTo(entity.getPos().add(0, entity.getHeight() / 2, 0)) > 4.5 * 4.5 + 0.5) {
            throw new ScriptRuntimeError("Entity " + Registries.ENTITY_TYPE.getId(entity.getType()) + " is out of reach (move closer)");
        }
    }

    private static Hand parseHand(Object value, String what) {
        if (value == null) return Hand.MAIN_HAND;
        if (value instanceof String s) {
            if (s.equalsIgnoreCase("main") || s.equalsIgnoreCase("mainhand") || s.equalsIgnoreCase("main_hand")) return Hand.MAIN_HAND;
            if (s.equalsIgnoreCase("off") || s.equalsIgnoreCase("offhand") || s.equalsIgnoreCase("off_hand")) return Hand.OFF_HAND;
        }
        throw new ScriptRuntimeError(what + ": expected 'main' or 'off', got " + ScriptValues.toStr(value));
    }

    private static Map<String, Object> options(Object value, String what) {
        if (value == null) return Map.of();
        return ScriptValues.toMap(value, what);
    }

    private static Direction parseFace(Map<String, Object> opts, BlockPos pos) {
        Object face = opts.get("face");
        if (face == null) return ScriptValues.directionTowardPlayer(pos);
        return ScriptValues.toDirection(face, "face");
    }

    private static BlockHitResult hitResult(BlockPos pos, Direction face) {
        Vec3d center = Vec3d.ofCenter(pos);
        Vec3d hit = center.add(face.getOffsetX() * 0.49, face.getOffsetY() * 0.49, face.getOffsetZ() * 0.49);
        return new BlockHitResult(hit, face, pos, false);
    }

    // ------------------------------------------------------------------
    // Read helpers (must run on client thread)
    // ------------------------------------------------------------------

    private List<BlockValue> scanBlocks(BlockPos min, BlockPos max, Set<String> ids, boolean sortByPlayerDistance) {
        ClientWorld w = world();
        int x0 = Math.min(min.getX(), max.getX()), x1 = Math.max(min.getX(), max.getX());
        int y0 = Math.max(Math.min(min.getY(), max.getY()), w.getBottomY()), y1 = Math.min(Math.max(min.getY(), max.getY()), w.getTopY() - 1);
        int z0 = Math.min(min.getZ(), max.getZ()), z1 = Math.max(min.getZ(), max.getZ());

        long volume = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (volume > 1_000_000L) throw new ScriptRuntimeError("findBlocks area is too large (" + volume + " blocks, max 1000000)");

        ClientPlayerEntity p = player();
        List<BlockValue> found = new ArrayList<>();

        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = y0; y <= y1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = w.getBlockState(pos);
                    if (ids == null) {
                        if (state.isAir()) continue;
                    } else {
                        String id = ScriptValues.blockId(state.getBlock());
                        if (!ids.contains(id)) continue;
                    }
                    found.add(new BlockValue(pos, state));
                }
            }
        }

        if (sortByPlayerDistance) {
            found.sort(Comparator.comparingDouble(b -> b.pos.getSquaredDistance(p.getBlockPos())));
        }
        return found;
    }

    private List<EntityValue> entityList() {
        ClientWorld w = world();
        List<EntityValue> list = new ArrayList<>();
        for (Entity e : w.getEntities()) {
            if (e != null && !e.isRemoved()) list.add(new EntityValue(e));
        }
        return list;
    }

    private static Set<String> idSet(Object value, String what) {
        if (value == null) return null;
        Set<String> set = new HashSet<>();
        if (value instanceof String s) {
            set.add(ScriptValues.normalizeId(s));
            return set;
        }
        if (value instanceof List<?> list) {
            if (list.isEmpty()) return null;
            for (Object o : list) {
                if (!(o instanceof String s)) throw new ScriptRuntimeError(what + ": expected block id strings");
                set.add(ScriptValues.normalizeId(s));
            }
            return set;
        }
        if (value instanceof BlockValue b) {
            set.add(b.id());
            return set;
        }
        throw new ScriptRuntimeError(what + ": expected a block id, a list of block ids, or a block");
    }

    private static String entityTypeId(Entity entity) {
        return Registries.ENTITY_TYPE.getId(entity.getType()).toString();
    }

    private static boolean matchesType(Entity entity, Set<String> types) {
        if (types == null || types.isEmpty()) return true;
        String id = entityTypeId(entity);
        if (types.contains(id)) return true;
        // Allow short names like "donkey" -> "minecraft:donkey"
        for (String type : types) {
            if (ScriptValues.normalizeId(type).equals(id)) return true;
        }
        return false;
    }

    private static Set<String> typeSet(Object value, String what) {
        if (value == null) return null;
        Set<String> set = new HashSet<>();
        if (value instanceof String s) {
            if (s.equals("*") || s.equalsIgnoreCase("any")) return null;
            set.add(ScriptValues.normalizeId(s));
            return set;
        }
        if (value instanceof List<?> list) {
            if (list.isEmpty()) return null;
            for (Object o : list) {
                if (!(o instanceof String s)) throw new ScriptRuntimeError(what + ": expected entity type id strings");
                set.add(ScriptValues.normalizeId(s));
            }
            return set;
        }
        throw new ScriptRuntimeError(what + ": expected an entity type id or a list of ids");
    }

    // ------------------------------------------------------------------
    // Namespace members
    // ------------------------------------------------------------------

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            // ---- environment / F3 style info ----
            case "dimension" -> api.client(() -> world().getRegistryKey().getValue().toString());
            case "difficulty" -> api.client(() -> world().getLevelProperties().getDifficulty().getName());
            case "timeOfDay" -> api.client(() -> world().getTimeOfDay());
            case "gameTime" -> api.client(() -> world().getTime());
            case "day" -> api.client(() -> world().getTime() / 24000L);
            case "weather" -> api.client(() -> {
                ClientWorld w = world();
                if (w.isThundering()) return "thunder";
                if (w.isRaining()) return "rain";
                return "clear";
            });
            case "raining" -> api.client(() -> world().isRaining());
            case "thundering" -> api.client(() -> world().isThundering());
            case "tps" -> TpsTracker.serverTps();
            case "clientTps" -> api.manager().getClientTps();
            case "ping" -> api.client(() -> (long) meteordevelopment.meteorclient.utils.player.PlayerUtils.getPing());
            case "fps" -> api.client(() -> (long) mc.getCurrentFps());
            case "biome" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.biome(pos) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.biome");
                return api.client(() -> {
                    if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
                    return world().getBiome(pos).getKey().map(k -> k.getValue().toString()).orElse("unknown");
                });
            };
            case "seedBiome", "biomeFromSeed" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.seedBiome(pos, seed) expects a position and a seed");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.seedBiome");
                long seed = ScriptValues.toLong(args.get(1), "world.seedBiome(seed)");
                DefaultResourcePack pack = seedDataPack();
                // Pure seed/biome calculation runs on the script worker thread, not the render thread.
                return SeedBiomeMap.biomeAt(pack, seed, pos.getX(), pos.getY(), pos.getZ());
            };
            case "isDesert" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.isDesert(pos, seed) expects a position and a seed");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.isDesert");
                long seed = ScriptValues.toLong(args.get(1), "world.isDesert(seed)");
                DefaultResourcePack pack = seedDataPack();
                return SeedBiomeMap.isDesertAt(pack, seed, pos.getX(), pos.getY(), pos.getZ());
            };
            case "desertRegion" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.desertRegion(pos, seed, opts?) expects a position and a seed");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.desertRegion");
                long seed = ScriptValues.toLong(args.get(1), "world.desertRegion(seed)");
                Map<String, Object> opts = args.size() > 2 ? options(args.get(2), "world.desertRegion(opts)") : Map.of();
                int cellSize = opts.get("cellSize") != null ? ScriptValues.toInt(opts.get("cellSize"), "cellSize") : 32;
                int connectDistance = opts.get("connectDistance") != null ? ScriptValues.toInt(opts.get("connectDistance"), "connectDistance") : 64;
                int maxCells = opts.get("maxCells") != null ? ScriptValues.toInt(opts.get("maxCells"), "maxCells") : 4000;
                int y = opts.get("y") != null ? ScriptValues.toInt(opts.get("y"), "y") : 256;
                DefaultResourcePack pack = seedDataPack();
                // The flood-fill/biome sampling runs on the script worker thread (with a region cache),
                // so enabling the script no longer freezes the render thread.
                return SeedBiomeMap.desertRegion(pack, seed, pos.getX(), pos.getZ(), y, cellSize, connectDistance, maxCells);
            };
            case "surfaceY" -> (ScriptNativeFunction) (args, c) -> {
                int x, z;
                if (args.size() >= 2) {
                    x = ScriptValues.toInt(args.get(0), "world.surfaceY(x)");
                    z = ScriptValues.toInt(args.get(1), "world.surfaceY(z)");
                } else if (!args.isEmpty()) {
                    BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.surfaceY");
                    x = pos.getX();
                    z = pos.getZ();
                } else {
                    throw new ScriptRuntimeError("world.surfaceY(x, z) or world.surfaceY(pos) expects coordinates");
                }
                return api.client(() -> (long) surfaceYAt(world(), x, z));
            };
            case "isExposedSurface", "isOpenSurface" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.isExposedSurface(pos) expects a position");
                Vec3d target = args.get(0) instanceof PosValue pv ? pv.center() : ScriptValues.toVec3d(args.get(0), "world.isExposedSurface");
                return api.client(() -> isExposedSurfaceAt(world(), target));
            };
            case "isSafeToMine", "safeToMine" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.isSafeToMine(pos) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.isSafeToMine");
                return api.client(() -> isLoaded(pos) && !isFluidUnsafe(world(), pos));
            };
            case "escapeInfo" -> (ScriptNativeFunction) (args, c) -> {
                Map<String, Object> opts = args.isEmpty() ? Map.of() : options(args.get(0), "world.escapeInfo(opts)");
                return api.client(() -> {
                    long t0 = System.nanoTime();
                    Map<String, Object> result = escapeInfo(opts);
                    if (Boolean.getBoolean("traversal.debug")) {
                        long ms = (System.nanoTime() - t0) / 1_000_000L;
                        if (ms >= 4) System.out.println("[WorldApi] escapeInfo took " + ms + " ms on " + Thread.currentThread().getName());
                    }
                    return result;
                });
            };
            case "hasReachableSand" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.hasReachableSand(reach) expects a reach distance");
                double reach = ScriptValues.toDouble(args.get(0), "world.hasReachableSand(reach)");
                if (reach <= 0 || reach > 8) throw new ScriptRuntimeError("world.hasReachableSand: reach must be > 0 and <= 8");
                return api.client(() -> hasReachableSurfaceSand(reach));
            };
            case "surfaceSand" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.surfaceSand(minPos, maxPos) expects 2 positions");
                BlockPos min = ScriptValues.toBlockPos(args.get(0), "world.surfaceSand(min)");
                BlockPos max = ScriptValues.toBlockPos(args.get(1), "world.surfaceSand(max)");
                // Surface sand scanning is tick-sliced: each client tick processes a small time
                // budget and the script worker waits for completion. This avoids a long render-thread
                // freeze when the script is enabled or when it starts a new search scan.
                int x0 = Math.min(min.getX(), max.getX()), x1 = Math.max(min.getX(), max.getX());
                int z0 = Math.min(min.getZ(), max.getZ()), z1 = Math.max(min.getZ(), max.getZ());
                long area = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
                if (area > 262_144L) throw new ScriptRuntimeError("surfaceSand area is too large (" + area + " columns, max 262144)");
                CompletableFuture<List<Map<String, Object>>> future = new CompletableFuture<>();
                ScriptRuntime runtime = api.runtime();
                ScriptClientTasks.add(new SurfaceSandTask(runtime, x0, x1, z0, z1, Math.min(min.getY(), max.getY()), Math.max(min.getY(), max.getY()), future));
                while (!future.isDone()) {
                    runtime.checkCancelled();
                    runtime.sleepMillis(2);
                }
                runtime.checkCancelled();
                return new ArrayList<Object>(future.getNow(List.of()));
            };
            case "reachableSand" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.reachableSand(reach, opts?) expects a reach distance");
                double reach = ScriptValues.toDouble(args.get(0), "world.reachableSand(reach)");
                if (reach <= 0 || reach > 8) throw new ScriptRuntimeError("world.reachableSand: reach must be > 0 and <= 8");
                Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.reachableSand(opts)") : Map.of();
                boolean ignoreFalling = !(opts.get("ignoreFalling") instanceof Boolean b) || b;
                return new ArrayList<Object>(api.client(() -> reachableSandBlocks(reach, ignoreFalling)));
            };
            case "light" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.light(pos) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.light");
                return api.client(() -> (long) world().getLightLevel(pos));
            };
            case "chunkLoaded", "isChunkLoaded" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() == 2) {
                    int cx = ScriptValues.toInt(args.get(0), "chunkX") >> 4;
                    int cz = ScriptValues.toInt(args.get(1), "chunkZ") >> 4;
                    return api.client(() -> world().getChunkManager().isChunkLoaded(cx, cz));
                }
                if (args.isEmpty()) throw new ScriptRuntimeError("world.chunkLoaded(pos) expects a position (or x, z)");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.chunkLoaded");
                return api.client(() -> world().getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4));
            };
            case "waitChunk" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.waitChunk(pos, timeoutTicks?) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.waitChunk");
                long timeout = args.size() > 1 ? ScriptValues.toLong(args.get(1), "timeoutTicks") : 200L;
                long start = api.manager().getClientTicks();
                while (true) {
                    api.runtime().checkCancelled();
                    if (api.client(() -> world().getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4))) return true;
                    if (api.manager().getClientTicks() - start >= timeout) return false;
                    api.runtime().sleepTicks(1);
                }
            };

            // ---- block reads ----
            case "getBlock", "block", "blockState" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.block(pos) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.block");
                return api.client(() -> blockAt(pos));
            };
            case "blockId" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.blockId(pos) expects a position");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.blockId");
                return api.client(() -> {
                    BlockState state = stateAt(pos);
                    return state == null ? null : ScriptValues.blockId(state.getBlock());
                });
            };
            case "hasBlock" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.hasBlock(pos, blockId | blockIds) expects 2 arguments");
                BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.hasBlock");
                Set<String> ids = idSet(args.get(1), "world.hasBlock");
                return api.client(() -> {
                    BlockState state = stateAt(pos);
                    if (state == null || ids == null) return false;
                    return ids.contains(ScriptValues.blockId(state.getBlock()));
                });
            };
            case "findBlocks" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.findBlocks(minPos, maxPos, blockIds?) expects at least 2 arguments");
                BlockPos min = ScriptValues.toBlockPos(args.get(0), "world.findBlocks(min)");
                BlockPos max = ScriptValues.toBlockPos(args.get(1), "world.findBlocks(max)");
                Set<String> ids = args.size() > 2 ? idSet(args.get(2), "world.findBlocks(ids)") : null;
                List<BlockValue> blocks = api.client(() -> scanBlocks(min, max, ids, true));
                return new ArrayList<Object>(blocks);
            };
            case "walkRoute", "walkableRoute" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("world.walkRoute(from, to, opts?) expects 2 positions");
                BlockPos from = ScriptValues.toBlockPos(args.get(0), "world.walkRoute(from)");
                BlockPos to = ScriptValues.toBlockPos(args.get(1), "world.walkRoute(to)");
                Map<String, Object> opts = args.size() > 2 ? options(args.get(2), "world.walkRoute(opts)") : Map.of();
                double maxDetour = opts.get("maxDetour") instanceof Number n ? n.doubleValue() : 1.6;
                double maxY = opts.get("maxY") instanceof Number n ? n.doubleValue() : 1.5;
                int radius = opts.get("radius") instanceof Number n ? n.intValue() : 24;
                int maxNodes = opts.get("maxNodes") instanceof Number n ? n.intValue() : 12000;
                boolean geodesic = opts.get("geodesic") != null && ScriptValues.toStrictBool(opts.get("geodesic"), "world.walkRoute.geodesic");
                if (maxDetour < 1.0 || maxDetour > 4.0) throw new ScriptRuntimeError("world.walkRoute: maxDetour must be 1.0..4.0");
                if (maxY < 0 || maxY > 64) throw new ScriptRuntimeError("world.walkRoute: maxY must be 0..64");
                if (radius < 1 || radius > 128) throw new ScriptRuntimeError("world.walkRoute: radius must be 1..128");
                if (maxNodes < 100 || maxNodes > 50000) throw new ScriptRuntimeError("world.walkRoute: maxNodes must be 100..50000");
                return api.client(() -> walkRoute(world(), from, to, maxDetour, maxY, radius, maxNodes, geodesic));
            };
            case "containersNear" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.containersNear(pos, radius?) expects a position");
                BlockPos center = ScriptValues.toBlockPos(args.get(0), "world.containersNear");
                int radius = args.size() > 1 ? ScriptValues.toInt(args.get(1), "radius") : 4;
                if (radius < 0 || radius > 32) throw new ScriptRuntimeError("world.containersNear: radius must be 0..32");
                List<BlockValue> blocks = api.client(() -> scanContainers(center, radius));
                return new ArrayList<Object>(blocks);
            };

            // ---- entities ----
            case "entities" -> (ScriptNativeFunction) (args, c) -> new ArrayList<Object>(api.client(this::entityList));
            case "entitiesNear" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.entitiesNear(pos, radius?) expects a position");
                Vec3d center = args.get(0) instanceof PosValue p ? p.center() : ScriptValues.toVec3d(args.get(0), "world.entitiesNear");
                double radius = args.size() > 1 ? ScriptValues.toDouble(args.get(1), "radius") : 16.0;
                return api.client(() -> {
                    List<EntityValue> list = new ArrayList<>();
                    for (EntityValue ev : entityList()) {
                        if (ev.entity().getPos().squaredDistanceTo(center) <= radius * radius) list.add(ev);
                    }
                    list.sort(Comparator.comparingDouble(e -> e.entity().getPos().squaredDistanceTo(center)));
                    return new ArrayList<Object>(list);
                });
            };
            case "entitiesOfType" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.entitiesOfType(type, pos?, radius?) expects an entity type");
                Set<String> types = typeSet(args.get(0), "world.entitiesOfType");
                Vec3d center = args.size() > 1 ? (args.get(1) instanceof PosValue p ? p.center() : ScriptValues.toVec3d(args.get(1), "world.entitiesOfType(pos)")) : player().getPos();
                double radius = args.size() > 2 ? ScriptValues.toDouble(args.get(2), "radius") : 16.0;
                return api.client(() -> {
                    List<EntityValue> list = new ArrayList<>();
                    for (EntityValue ev : entityList()) {
                        if (!matchesType(ev.entity(), types)) continue;
                        if (ev.entity().getPos().squaredDistanceTo(center) <= radius * radius) list.add(ev);
                    }
                    list.sort(Comparator.comparingDouble(e -> e.entity().getPos().squaredDistanceTo(center)));
                    return new ArrayList<Object>(list);
                });
            };
            case "nearestEntity" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("world.nearestEntity(type?, pos?, radius?) expects a type (or null for any)");
                Set<String> types = typeSet(args.get(0), "world.nearestEntity");
                Vec3d center = args.size() > 1 ? (args.get(1) instanceof PosValue p ? p.center() : ScriptValues.toVec3d(args.get(1), "world.nearestEntity(pos)")) : player().getPos();
                double radius = args.size() > 2 ? ScriptValues.toDouble(args.get(2), "radius") : 16.0;
                return api.client(() -> {
                    EntityValue best = null;
                    double bestDist = Double.MAX_VALUE;
                    for (EntityValue ev : entityList()) {
                        Entity e = ev.entity();
                        if (!e.isAlive() || !matchesType(e, types)) continue;
                        double d = e.getPos().squaredDistanceTo(center);
                        if (d <= radius * radius && d < bestDist) {
                            bestDist = d;
                            best = ev;
                        }
                    }
                    return best;
                });
            };
            case "players" -> (ScriptNativeFunction) (args, c) -> api.client(() -> {
                List<EntityValue> list = new ArrayList<>();
                Vec3d self = player().getPos();
                for (PlayerEntity p : world().getPlayers()) {
                    if (p == player() || p.isRemoved()) continue;
                    list.add(new EntityValue(p));
                }
                list.sort(Comparator.comparingDouble(e -> e.entity().getPos().squaredDistanceTo(self)));
                return new ArrayList<Object>(list);
            });
            case "nearestPlayer" -> (ScriptNativeFunction) (args, c) -> {
                Vec3d center = args.isEmpty() ? player().getPos() : (args.get(0) instanceof PosValue p ? p.center() : ScriptValues.toVec3d(args.get(0), "world.nearestPlayer(pos)"));
                double radius = args.size() > 1 ? ScriptValues.toDouble(args.get(1), "radius") : 32.0;
                return api.client(() -> {
                    EntityValue best = null;
                    double bestDist = Double.MAX_VALUE;
                    for (PlayerEntity p : world().getPlayers()) {
                        if (p == player() || p.isRemoved()) continue;
                        double d = p.getPos().squaredDistanceTo(center);
                        if (d <= radius * radius && d < bestDist) {
                            bestDist = d;
                            best = new EntityValue(p);
                        }
                    }
                    return best;
                });
            };
            case "itemDrops", "itemsNear" -> (ScriptNativeFunction) (args, c) -> {
                Vec3d center = args.isEmpty() ? player().getPos() : (args.get(0) instanceof PosValue p ? p.center() : ScriptValues.toVec3d(args.get(0), "world.itemDrops(pos)"));
                double radius = args.size() > 1 ? ScriptValues.toDouble(args.get(1), "radius") : 8.0;
                Set<String> ids = args.size() > 2 ? idSet(args.get(2), "world.itemDrops(ids)") : null;
                Map<String, Object> dropOpts = args.size() > 3 ? options(args.get(3), "world.itemDrops(opts)") : Map.of();
                boolean exposedOnly = dropOpts.get("exposedOnly") instanceof Boolean b && b;
                boolean groundOnly = dropOpts.get("groundOnly") instanceof Boolean g && g;
                double maxDropDepth = dropOpts.get("maxDropDepth") != null
                    ? ScriptValues.toDouble(dropOpts.get("maxDropDepth"), "world.itemDrops(opts).maxDropDepth") : 3.0;
                double maxRelativeDepth = dropOpts.get("maxRelativeDepth") != null
                    ? ScriptValues.toDouble(dropOpts.get("maxRelativeDepth"), "world.itemDrops(opts).maxRelativeDepth") : 0.0;
                double maxCoverDepth = dropOpts.get("maxCoverDepth") != null
                    ? ScriptValues.toDouble(dropOpts.get("maxCoverDepth"), "world.itemDrops(opts).maxCoverDepth") : 8.0;
                if (maxDropDepth < 0 || maxDropDepth > 24) throw new ScriptRuntimeError("world.itemDrops: maxDropDepth must be 0..24");
                if (maxRelativeDepth < 0 || maxRelativeDepth > 16) throw new ScriptRuntimeError("world.itemDrops: maxRelativeDepth must be 0..16");
                if (maxCoverDepth < 0 || maxCoverDepth > 16) throw new ScriptRuntimeError("world.itemDrops: maxCoverDepth must be 0..16");
                return api.client(() -> {
                    ClientWorld w = world();
                    List<EntityValue> list = new ArrayList<>();
                    for (Entity e : w.getEntities()) {
                        if (!(e instanceof ItemEntity ie) || !ie.isAlive()) continue;
                        if (ie.getStack().isEmpty()) continue;
                        if (ids != null && !ids.contains(ScriptValues.itemId(ie.getStack()))) continue;
                        if (ie.getPos().squaredDistanceTo(center) > radius * radius) continue;
                        if (groundOnly) {
                            // Ground-drop classification: exposed ground (not in a deep narrow
                            // shaft/ravine) or directly under contiguous diggable sand cover; drops
                            // inside caves / under non-sand roofs / deep underground are ignored.
                            if (!isGroundDropAt(w, ie.getPos(), maxRelativeDepth, maxCoverDepth)) continue;
                        } else if (exposedOnly) {
                            // Never chase drops into caves/under overhangs or deep shafts/ravines:
                            // the drop column must be open to the sky and the drop must not be far
                            // below the search centre (normally the player). Shallow 1x1-hole drops
                            // (<= maxDropDepth below the player, open sky above) still qualify.
                            if (ie.getPos().y < center.y - maxDropDepth) continue;
                            if (!isExposedSurfaceAt(w, ie.getPos())) continue;
                        } else if (ie.getPos().y < center.y - maxDropDepth) {
                            continue;
                        }
                        list.add(new EntityValue(ie));
                    }
                    list.sort(Comparator.comparingDouble(e -> e.entity().getPos().squaredDistanceTo(center)));
                    return new ArrayList<Object>(list);
                });
            };

            // ---- block interactions ----
            case "useBlock", "interact" -> (ScriptNativeFunction) (args, c) -> useBlock(args);
            case "useOn" -> (ScriptNativeFunction) (args, c) -> useOn(args);
            case "placeBlock" -> (ScriptNativeFunction) (args, c) -> placeBlock(args);
            case "placeBatch", "placeBlocks" -> (ScriptNativeFunction) (args, c) -> placeBatch(args);
            case "attack", "leftClick" -> (ScriptNativeFunction) (args, c) -> attackBlock(args);
            case "mine", "breakBlock" -> (ScriptNativeFunction) (args, c) -> mine(args);
            case "mineBatch", "breakBlocks" -> (ScriptNativeFunction) (args, c) -> mineBatch(args);
            case "attackEntity" -> (ScriptNativeFunction) (args, c) -> attackEntity(args);
            case "interactEntity" -> (ScriptNativeFunction) (args, c) -> interactEntity(args);
            case "useItem" -> (ScriptNativeFunction) (args, c) -> useItem(args);
            case "stopUsingItem" -> (ScriptNativeFunction) (args, c) -> {
                api.client(() -> {
                    player().stopUsingItem();
                    return null;
                });
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on world (available: dimension, difficulty, timeOfDay, gameTime, day, weather, raining, thundering, tps, clientTps, ping, fps, biome(), seedBiome(), isDesert(), desertRegion(), surfaceY(), surfaceSand(), isSafeToMine(), escapeInfo(), isExposedSurface(), hasReachableSand(), reachableSand(), light(), chunkLoaded(), waitChunk(), block(), blockId(), hasBlock(), findBlocks(), walkRoute(), containersNear(), entities(), entitiesNear(), entitiesOfType(), nearestEntity(), players(), nearestPlayer(), itemDrops(), useBlock(), useOn(), placeBlock(), attack(), mine(), mineBatch(), attackEntity(), interactEntity(), useItem(), stopUsingItem(), placeBatch())");
        };
    }

    // ------------------------------------------------------------------
    // Block interaction implementations
    // ------------------------------------------------------------------

    private Object useBlock(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.useBlock(pos, opts?) expects a position");
        BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.useBlock");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.useBlock(opts)") : Map.of();
        return api.client(() -> {
            ClientWorld w = world();
            if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
            BlockState state = w.getBlockState(pos);
            if (state.isAir()) throw new ScriptRuntimeError("No block at " + pos.toShortString());
            checkReach(pos);

            Direction face = parseFace(opts, pos);
            Hand hand = parseHand(opts.get("hand"), "world.useBlock(hand)");
            // Plain block use requires NOT sneaking (otherwise the held block is placed instead).
            // The player's original sneak state is restored right after the interaction.
            boolean sneak = opts.get("sneak") instanceof Boolean b && b;
            var result = SneakUtils.callWithSneak(sneak,
                () -> mc.interactionManager.interactBlock(player(), hand, hitResult(pos, face)));
            if (result.isAccepted()) player().swingHand(hand);
            return result != net.minecraft.util.ActionResult.FAIL;
        });
    }

    private Object useOn(List<Object> args) {
        if (args.size() < 2) throw new ScriptRuntimeError("world.useOn(clickPos, face, opts?) expects a block position and a face");
        BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.useOn");
        Direction face = ScriptValues.toDirection(args.get(1), "world.useOn(face)");
        Map<String, Object> opts = args.size() > 2 ? options(args.get(2), "world.useOn(opts)") : Map.of();
        return api.client(() -> {
            ClientWorld w = world();
            if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
            checkReach(pos);
            Hand hand = parseHand(opts.get("hand"), "world.useOn(hand)");
            boolean sneak = opts.get("sneak") instanceof Boolean b && b;
            var result = SneakUtils.callWithSneak(sneak,
                () -> mc.interactionManager.interactBlock(player(), hand, hitResult(pos, face)));
            if (result.isAccepted()) player().swingHand(hand);
            return result != net.minecraft.util.ActionResult.FAIL;
        });
    }

    /** Captures the vanilla data pack on the client thread, then returns so seed math can run off-thread. */
    private DefaultResourcePack seedDataPack() {
        return api.client(() -> {
            if (mc.world == null || mc.player == null) throw new ScriptRuntimeError("Not in a world");
            return mc.getDefaultResourcePack();
        });
    }

    private Object placeBlock(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.placeBlock(pos, opts?) expects a position");
        BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.placeBlock");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.placeBlock(opts)") : Map.of();
        return api.client(() -> {
            ClientWorld w = world();
            if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
            if (pos.getY() < w.getBottomY() || pos.getY() > w.getTopY()) throw new ScriptRuntimeError("Position out of world height: " + pos.toShortString());
            BlockState target = w.getBlockState(pos);
            if (!target.isAir() && !target.isReplaceable() && !target.getFluidState().isEmpty()) {
                // A fluid block that is not replaceable still usually allows placing into it; only reject clearly solid blocks.
            }
            if (!target.isAir() && !target.isReplaceable() && target.getFluidState().isEmpty()) {
                throw new ScriptRuntimeError("Target position " + pos.toShortString() + " is occupied by " + ScriptValues.blockId(target.getBlock()));
            }
            checkReach(pos);

            Hand hand = parseHand(opts.get("hand"), "world.placeBlock(hand)");
            Direction explicit = opts.get("face") != null ? ScriptValues.toDirection(opts.get("face"), "world.placeBlock(face)") : null;
            // Always sneak while placing: vanilla skips the clicked block's own use action while
            // sneaking, so the block is placed even if the support/neighbour is a lever, trapdoor,
            // chest, etc. The player's original sneak state is restored afterwards.
            boolean sneak = !(opts.get("sneak") instanceof Boolean b) || b;

            // A block placed against the face opposite to the offset ends up at `pos`.
            Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP};
            for (Direction toNeighbor : order) {
                if (explicit != null && toNeighbor != explicit) continue;
                BlockPos support = pos.offset(toNeighbor);
                if (!isLoaded(support)) continue;
                BlockState supportState = w.getBlockState(support);
                if (supportState.isAir() || supportState.getFluidState().isEmpty() && supportState.isReplaceable()) continue;
                if (supportState.getCollisionShape(w, support).isEmpty()) continue;
                // The clicked support block may be one block further away than the placement position;
                // the server grants an extra block of interaction range for the clicked block.
                if (player().getEyePos().squaredDistanceTo(Vec3d.ofCenter(support)) > 5.4 * 5.4) continue;

                Direction clickFace = toNeighbor.getOpposite();
                var result = SneakUtils.callWithSneak(sneak,
                    () -> mc.interactionManager.interactBlock(player(), hand, hitResult(support, clickFace)));
                if (result.isAccepted()) player().swingHand(hand);
                return result != net.minecraft.util.ActionResult.FAIL;
            }

            throw new ScriptRuntimeError("world.placeBlock: no usable supporting block next to " + pos.toShortString());
        });
    }

    /**
     * Places up to 128 blocks sequentially with a single script call, verifying each target before
     * moving on. Existing non-replaceable blocks are skipped; blocks already equal to {@code id} are
     * reported as existing. Returns {placed, existing, skipped, failed} lists of [x,y,z].
     */
    private Object placeBatch(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.placeBatch(positions, opts?) expects a list of positions");
        List<Object> raw = ScriptValues.toList(args.get(0), "world.placeBatch(positions)");
        if (raw.size() > 128) throw new ScriptRuntimeError("world.placeBatch: too many positions (" + raw.size() + ", max 128)");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.placeBatch(opts)") : Map.of();

        String expectedId = opts.get("id") != null ? ScriptValues.normalizeId(String.valueOf(opts.get("id"))) : null;
        Hand hand = parseHand(opts.get("hand"), "world.placeBatch(hand)");
        Direction explicit = opts.get("face") != null ? ScriptValues.toDirection(opts.get("face"), "world.placeBatch(face)") : null;
        boolean sneak = !(opts.get("sneak") instanceof Boolean b) || b;
        double reach = opts.get("reach") != null ? ScriptValues.toDouble(opts.get("reach"), "world.placeBatch(reach)") : 4.5;
        if (reach <= 0 || reach > SERVER_BLOCK_REACH) throw new ScriptRuntimeError("world.placeBatch: reach must be > 0 and <= " + SERVER_BLOCK_REACH);
        int timeoutTicks = opts.get("timeoutTicks") != null ? ScriptValues.toInt(opts.get("timeoutTicks"), "world.placeBatch(timeoutTicks)") : 6;
        if (timeoutTicks < 2 || timeoutTicks > 40) throw new ScriptRuntimeError("world.placeBatch: timeoutTicks must be 2..40");

        BlockPos[] positions = new BlockPos[raw.size()];
        for (int i = 0; i < positions.length; i++) positions[i] = ScriptValues.toBlockPos(raw.get(i), "world.placeBatch(positions[" + i + "])");

        ScriptRuntime runtime = api.runtime();
        if (runtime.isPaused()) runtime.callOnClient(() -> null);

        CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
        ScriptClientTasks.add(new PlaceBatchTask(runtime, positions, expectedId, hand, explicit, sneak, reach, timeoutTicks, future));
        while (!future.isDone()) {
            runtime.checkCancelled();
            runtime.sleepMillis(2);
        }
        runtime.checkCancelled();
        return future.getNow(Map.of());
    }

    /** Tick-sliced loaded-column scan for world.surfaceSand(); keeps each client tick under a small budget. */
    private final class SurfaceSandTask implements ScriptClientTasks.TickTask {
        private static final long BUDGET_NANOS = 3_000_000L;
        private static final int CHECK_EVERY = 48;

        private final ScriptRuntime runtime;
        private final int x0, x1, z0, z1, minY, maxY;
        private final CompletableFuture<List<Map<String, Object>>> future;
        private final List<int[]> columnsToScan = new ArrayList<>();
        private final List<Object> results = new ArrayList<>();
        private long startedNanos;
        private int ticks;
        private int index;
        private long maxTickWorkNanos;
        private boolean completed;
        private int sandColumns;

        SurfaceSandTask(ScriptRuntime runtime, int x0, int x1, int z0, int z1, int minY, int maxY, CompletableFuture<List<Map<String, Object>>> future) {
            this.runtime = runtime;
            this.x0 = x0; this.x1 = x1; this.z0 = z0; this.z1 = z1;
            this.minY = minY; this.maxY = maxY;
            this.future = future;
        }

        private void buildScanList(ClientWorld w) {
            // Only columns in currently loaded chunks can contain visible sand; skip unloaded chunks
            // instead of testing every column in the configured square.
            for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
                for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                    if (!w.getChunkManager().isChunkLoaded(cx, cz)) continue;
                    int ax = Math.max(x0, cx << 4), bx = Math.min(x1, (cx << 4) + 15);
                    int az = Math.max(z0, cz << 4), bz = Math.min(z1, (cz << 4) + 15);
                    for (int x = ax; x <= bx; x++) {
                        for (int z = az; z <= bz; z++) columnsToScan.add(new int[]{x, z});
                    }
                }
            }
        }

        private void complete() {
            List<Map<String, Object>> out = new ArrayList<>();
            // Results were appended in column order; convert the SandColumn runs to script maps.
            for (Object o : results) {
                @SuppressWarnings("unchecked")
                List<SandColumn> cols = (List<SandColumn>) o;
                for (SandColumn c : cols) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("x", (long) c.x);
                    m.put("z", (long) c.z);
                    m.put("topY", (long) c.topY);
                    m.put("bottomY", (long) c.bottomY);
                    m.put("count", (long) (c.topY - c.bottomY + 1));
                    m.put("top", new PosValue(new BlockPos(c.x, c.topY, c.z)));
                    out.add(m);
                }
            }
            sandColumns = out.size();
            if (!future.isDone()) future.complete(out);
        }

        @Override
        public boolean tick() {
            if (future.isDone()) return false;
            if (runtime.isCancelled() || runtime.isFinished()) {
                if (!future.isDone()) future.completeExceptionally(new ScriptRuntimeError("Script stopped while scanning surface sand"));
                return false;
            }
            if (runtime.isPaused()) return true;

            ClientWorld w = mc.world;
            if (w == null || mc.player == null) {
                if (!future.isDone()) future.complete(List.of());
                return false;
            }
            long tickStart = System.nanoTime();
            try {
                if (startedNanos == 0) {
                    startedNanos = System.nanoTime();
                    buildScanList(w);
                }
                ticks++;
                long deadline = System.nanoTime() + BUDGET_NANOS;
                while (index < columnsToScan.size()) {
                    int[] c = columnsToScan.get(index++);
                    results.add(findEligibleSandRuns(w, c[0], c[1], minY, maxY));
                    if (index % CHECK_EVERY == 0 && System.nanoTime() >= deadline) return true;
                }
                complete();
                completed = true;
                return false;
            } finally {
                long work = System.nanoTime() - tickStart;
                if (work > maxTickWorkNanos) maxTickWorkNanos = work;
                if (completed && Boolean.getBoolean("traversal.debug")) {
                    long wallMs = (System.nanoTime() - startedNanos) / 1_000_000L;
                    System.out.println("[WorldApi] surfaceSand: " + columnsToScan.size() + " loaded columns -> " + sandColumns + " sand columns, wall=" + wallMs + " ms over " + ticks + " tick(s), maxTickWork=" + String.format(java.util.Locale.ROOT, "%.2f", maxTickWorkNanos / 1_000_000.0) + " ms (budget=" + (BUDGET_NANOS / 1_000_000L) + " ms)");
                }
            }
        }
    }

    private final class PlaceBatchTask implements ScriptClientTasks.TickTask {
        private final ScriptRuntime runtime;
        private final BlockPos[] positions;
        private final String expectedId;
        private final Hand hand;
        private final Direction explicitFace;
        private final boolean sneak;
        private final double reach;
        private final int timeoutTicks;
        private final CompletableFuture<Map<String, Object>> future;

        private final List<Object> placed = new ArrayList<>();
        private final List<Object> existing = new ArrayList<>();
        private final List<Object> skipped = new ArrayList<>();
        private final List<Object> failed = new ArrayList<>();

        private int index;
        private boolean waiting;
        private boolean retried;
        private long waitStart;
        private long ticks;

        PlaceBatchTask(ScriptRuntime runtime, BlockPos[] positions, String expectedId, Hand hand, Direction explicitFace, boolean sneak,
                       double reach, int timeoutTicks, CompletableFuture<Map<String, Object>> future) {
            this.runtime = runtime;
            this.positions = positions;
            this.expectedId = expectedId;
            this.hand = hand;
            this.explicitFace = explicitFace;
            this.sneak = sneak;
            this.reach = reach;
            this.timeoutTicks = timeoutTicks;
            this.future = future;
        }

        private static List<Object> coords(BlockPos pos) {
            List<Object> out = new ArrayList<>(3);
            out.add((long) pos.getX());
            out.add((long) pos.getY());
            out.add((long) pos.getZ());
            return out;
        }

        private void complete() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("placed", new ArrayList<>(placed));
            result.put("existing", new ArrayList<>(existing));
            result.put("skipped", new ArrayList<>(skipped));
            result.put("failed", new ArrayList<>(failed));
            if (!future.isDone()) future.complete(result);
        }

        private boolean targetDone(ClientWorld w, BlockPos pos) {
            BlockState state = w.getBlockState(pos);
            if (expectedId != null) return ScriptValues.blockId(state.getBlock()).equals(expectedId);
            return !state.isAir();
        }

        private boolean clickSupport(ClientWorld w, BlockPos pos) {
            Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP};
            for (Direction toNeighbor : order) {
                if (explicitFace != null && toNeighbor != explicitFace) continue;
                BlockPos support = pos.offset(toNeighbor);
                if (!isLoaded(support)) continue;
                BlockState supportState = w.getBlockState(support);
                if (supportState.isAir() || supportState.getFluidState().isEmpty() && supportState.isReplaceable()) continue;
                if (supportState.getCollisionShape(w, support).isEmpty()) continue;
                if (player().getEyePos().squaredDistanceTo(Vec3d.ofCenter(support)) > 5.4 * 5.4) continue;

                Direction clickFace = toNeighbor.getOpposite();
                try {
                    var result = SneakUtils.callWithSneak(sneak,
                        () -> mc.interactionManager.interactBlock(player(), hand, hitResult(support, clickFace)));
                    if (result.isAccepted()) player().swingHand(hand);
                    if (result != net.minecraft.util.ActionResult.FAIL) return true;
                } catch (Throwable ignored) {
                }
            }
            return false;
        }

        @Override
        public boolean tick() {
            if (future.isDone()) return false;

            if (runtime.isCancelled() || runtime.isFinished()) {
                if (!future.isDone()) future.completeExceptionally(new ScriptRuntimeError("Script stopped while placing blocks"));
                return false;
            }

            ClientWorld w = mc.world;
            ClientPlayerEntity p = mc.player;
            if (w == null || p == null || p.isDead()) {
                complete();
                return false;
            }
            if (runtime.isPaused()) return true;

            ticks++;

            while (index < positions.length) {
                BlockPos pos = positions[index];

                if (waiting) {
                    if (targetDone(w, pos)) {
                        placed.add(coords(pos));
                        index++;
                        waiting = false;
                        retried = false;
                        continue;
                    }
                    if (ticks - waitStart >= timeoutTicks) {
                        if (!retried && clickSupport(w, pos)) {
                            retried = true;
                            waitStart = ticks;
                            return true;
                        }
                        failed.add(coords(pos));
                        index++;
                        waiting = false;
                        retried = false;
                        continue;
                    }
                    return true;
                }

                if (!isLoaded(pos)) {
                    failed.add(coords(pos));
                    index++;
                    continue;
                }

                BlockState state = w.getBlockState(pos);
                if (expectedId != null && ScriptValues.blockId(state.getBlock()).equals(expectedId)) {
                    existing.add(coords(pos));
                    index++;
                    continue;
                }
                if (!state.isAir() && !state.isReplaceable() && state.getFluidState().isEmpty()) {
                    skipped.add(coords(pos));
                    index++;
                    continue;
                }
                if (p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > reach * reach) {
                    failed.add(coords(pos));
                    index++;
                    continue;
                }

                if (!clickSupport(w, pos)) {
                    failed.add(coords(pos));
                    index++;
                    continue;
                }

                waiting = true;
                retried = false;
                waitStart = ticks;
                return true;
            }

            complete();
            return false;
        }
    }

    private Object attackBlock(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.attack(pos, opts?) expects a position");
        BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.attack");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.attack(opts)") : Map.of();
        return api.client(() -> {
            ClientWorld w = world();
            if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
            BlockState state = w.getBlockState(pos);
            if (state.isAir()) return false;
            checkReach(pos);

            Direction face = parseFace(opts, pos);
            boolean ok = mc.interactionManager.attackBlock(pos, face);
            player().swingHand(Hand.MAIN_HAND);
            return ok;
        });
    }

    /** Optional requirement on the item held in the main hand while mining. */
    private record ToolSpec(Set<String> ids, int efficiency, int minDurability) {
        boolean matches(ItemStack stack) {
            if (stack == null || stack.isEmpty()) return false;
            if (ids != null && !ids.contains(Registries.ITEM.getId(stack.getItem()).toString())) return false;
            if (efficiency > 0 && EnchantmentHelper.getLevel(Enchantments.EFFICIENCY, stack) < efficiency) return false;
            if (minDurability > 0) {
                int max = stack.getMaxDamage();
                // minDurability is the minimum remaining durability the tool is allowed to reach.
                // A block may only be started while the remaining durability is strictly greater
                // than minDurability, so the final block can take the tool down to minDurability
                // but never below it. The script splits a batch into worst-case-safe sub-batches
                // and re-reads durability after each sub-batch; the host additionally enforces a
                // per-call worst-case budget (remaining - minDurability) and re-checks the tool
                // before every block, so a stale client durability value or a same-tick follow-up
                // block cannot start a block past the allowed minimum.
                if (max <= 0 || max - stack.getDamage() <= minDurability) return false;
            }
            return true;
        }
    }

    /**
     * Parses {@code opts.toolIds} (string or list of item ids), {@code opts.toolEfficiency}
     * (minimum Efficiency level, default 0 = unchecked) and {@code opts.toolMinDurability}
     * (minimum remaining durability the tool is allowed to reach, default 1: a block may be
     * started only while the remaining durability is strictly greater than this value, so the
     * final block can take the tool to minDurability but never below it; 0 disables the durability
     * check). Returns null when no tool requirement is given.
     */
    private static ToolSpec parseToolSpec(Map<String, Object> opts, String what) {
        Object rawIds = opts.get("toolIds");
        if (rawIds == null) return null;
        Set<String> ids = idSet(rawIds, what + ".toolIds");
        if (ids == null || ids.isEmpty()) throw new ScriptRuntimeError(what + ": toolIds must be a non-empty item id or list of item ids");
        int efficiency = opts.get("toolEfficiency") != null ? ScriptValues.toInt(opts.get("toolEfficiency"), what + ".toolEfficiency") : 0;
        int minDurability = opts.get("toolMinDurability") != null ? ScriptValues.toInt(opts.get("toolMinDurability"), what + ".toolMinDurability") : 1;
        if (efficiency < 0 || efficiency > 10) throw new ScriptRuntimeError(what + ": toolEfficiency must be 0..10");
        if (minDurability < 0 || minDurability > 10000) throw new ScriptRuntimeError(what + ": toolMinDurability must be 0..10000");
        return new ToolSpec(ids, efficiency, minDurability);
    }

    /**
     * Mines a batch of blocks with minimal per-block latency. All client work for the whole batch
     * runs in a single per-tick task on the client thread, so each block costs only the ticks the
     * server needs to confirm the break (1 tick for Efficiency V on sand) instead of several
     * script-thread/client-thread round trips. Blocks that are no longer the target block when
     * they are reached are counted as {@code skipped}; blocks that are out of reach or remain
     * unchanged after {@code timeoutTicks} are counted as {@code failed}.
     *
     * <p>args: positions, opts?: { id="minecraft:sand", reach=4.5, intervalTicks=0, timeoutTicks=40 }</p>
     */
    private Object mineBatch(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.mineBatch(positions, opts?) expects a list of positions");
        List<Object> raw = ScriptValues.toList(args.get(0), "world.mineBatch(positions)");
        if (raw.size() > 2048) throw new ScriptRuntimeError("world.mineBatch: too many positions (" + raw.size() + ", max 2048)");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.mineBatch(opts)") : Map.of();

        String id = opts.get("id") != null ? ScriptValues.normalizeId(String.valueOf(opts.get("id"))) : "minecraft:sand";
        double reach = opts.get("reach") != null ? ScriptValues.toDouble(opts.get("reach"), "reach") : 4.5;
        if (reach <= 0 || reach > SERVER_BLOCK_REACH) throw new ScriptRuntimeError("world.mineBatch: reach must be > 0 and <= " + SERVER_BLOCK_REACH + " (server limit)");
        long intervalTicks = opts.get("intervalTicks") != null ? ScriptValues.toLong(opts.get("intervalTicks"), "intervalTicks") : 0L;
        if (intervalTicks < 0 || intervalTicks > 200) throw new ScriptRuntimeError("world.mineBatch: intervalTicks must be 0..200");
        long blockTimeout = opts.get("timeoutTicks") != null ? ScriptValues.toLong(opts.get("timeoutTicks"), "timeoutTicks") : 40L;
        if (blockTimeout < 2 || blockTimeout > 400) throw new ScriptRuntimeError("world.mineBatch: timeoutTicks must be 2..400");
        ToolSpec toolSpec = parseToolSpec(opts, "world.mineBatch");

        BlockPos[] positions = new BlockPos[raw.size()];
        for (int i = 0; i < positions.length; i++) positions[i] = ScriptValues.toBlockPos(raw.get(i), "world.mineBatch(positions[" + i + "])");

        ScriptRuntime runtime = api.runtime();
        if (runtime.isPaused()) {
            // Block here (cancellable/pause-aware) until Baritone resumes before scheduling work.
            runtime.callOnClient(() -> null);
        }

        CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
        ScriptClientTasks.add(new MineBatchTask(runtime, positions, id, reach, intervalTicks, blockTimeout, toolSpec, future));

        while (!future.isDone()) {
            runtime.checkCancelled();
            runtime.sleepMillis(2);
        }
        runtime.checkCancelled();
        return future.getNow(Map.of());
    }

    private final class MineBatchTask implements ScriptClientTasks.TickTask {
        private final ScriptRuntime runtime;
        private final BlockPos[] positions;
        private final String targetId;
        private final double reach;
        private final long intervalTicks;
        private final long blockTimeout;
        private final ToolSpec toolSpec;
        private final CompletableFuture<Map<String, Object>> future;

        private int index;
        private BlockPos current;
        private boolean currentStarted;
        private long currentStartTick;
        private long ticks;
        private long intervalRemaining;
        private long mined;
        private long skipped;
        private long failed;
        private long unsafe;
        private boolean toolLost;
        private int durabilityBudget = -1;
        private int startedBlocks;
        private final List<Object> failedPositions = new ArrayList<>();
        private final List<Object> unsafePositions = new ArrayList<>();

        MineBatchTask(ScriptRuntime runtime, BlockPos[] positions, String targetId, double reach, long intervalTicks, long blockTimeout, ToolSpec toolSpec, CompletableFuture<Map<String, Object>> future) {
            this.runtime = runtime;
            this.positions = positions;
            this.targetId = targetId;
            this.reach = reach;
            this.intervalTicks = intervalTicks;
            this.blockTimeout = blockTimeout;
            this.toolSpec = toolSpec;
            this.future = future;
        }

        private boolean isTarget(BlockPos pos, ClientWorld w) {
            BlockState state = w.getBlockState(pos);
            return state != null && !state.isAir() && Registries.BLOCK.getId(state.getBlock()).toString().equals(targetId);
        }

        /**
         * Worst-case budget for this mining call: each started block may cost 1 durability and a
         * block may be started only while the remaining durability is greater than minDurability.
         * Starting more than remaining - minDurability blocks could therefore take the tool below
         * minDurability if the client-side durability value is stale. The script already chunks
         * batches and re-reads durability between chunks; this per-call budget is a second line of
         * defence (equivalent to what the script does, but independent of client sync inside one
         * call). The initial remaining durability is captured once per call, so Unbreaking cannot
         * reduce the budget below worst-case safety.
         */
        private void initDurabilityBudget(ClientPlayerEntity p) {
            if (durabilityBudget >= 0) return;
            if (toolSpec == null || toolSpec.minDurability() <= 0) {
                durabilityBudget = Integer.MAX_VALUE;
                return;
            }
            ItemStack stack = p.getMainHandStack();
            if (stack == null || stack.isEmpty() || stack.getMaxDamage() <= 0) {
                durabilityBudget = 0;
                return;
            }
            int remaining = stack.getMaxDamage() - stack.getDamage();
            durabilityBudget = Math.max(0, remaining - toolSpec.minDurability());
        }

        @Override
        public boolean tick() {
            if (future.isDone()) return false;

            if (runtime.isCancelled() || runtime.isFinished()) {
                finish(true, null);
                return false;
            }

            ClientWorld w = mc.world;
            ClientPlayerEntity p = mc.player;
            if (w == null || p == null || p.isDead() || mc.interactionManager == null) {
                finish(false, "Player or world is not available");
                return false;
            }

            if (runtime.isPaused()) {
                if (currentStarted) {
                    try {
                        mc.interactionManager.cancelBlockBreaking();
                    } catch (Throwable ignored) {
                    }
                    currentStarted = false;
                    currentStartTick = ticks;
                }
                return true;
            }

            // If the required tool is no longer in the main hand (broken, or the player selected
            // another slot/item), stop the batch immediately: the script re-selects a shovel and
            // retries the remaining blocks instead of mining bare-handed.
            if (toolSpec != null && !toolSpec.matches(p.getMainHandStack())) {
                toolLost = true;
                finish(false, null);
                return false;
            }

            if (intervalRemaining > 0) {
                intervalRemaining--;
                return true;
            }

            ticks++;
            Vec3d eye = p.getEyePos();

            // Resume a block whose breaking was interrupted by a pause.
            if (current != null && !currentStarted) {
                if (!isTarget(current, w)) {
                    mined++;
                    current = null;
                } else {
                    Direction face = ScriptValues.directionTowardPlayer(current);
                    mc.interactionManager.attackBlock(current, face);
                    mc.interactionManager.updateBlockBreakingProgress(current, face);
                    currentStarted = true;
                    currentStartTick = ticks;
                }
            }

            if (current != null && currentStarted) {
                if (!isTarget(current, w)) {
                    mined++;
                    current = null;
                    currentStarted = false;
                    if (intervalTicks > 0) intervalRemaining = intervalTicks;
                } else if (isFluidUnsafe(w, current)) {
                    try {
                        mc.interactionManager.cancelBlockBreaking();
                    } catch (Throwable ignored) {
                    }
                    unsafe++;
                    unsafePositions.add(new PosValue(current));
                    current = null;
                    currentStarted = false;
                    if (intervalTicks > 0) intervalRemaining = intervalTicks;
                } else if (ticks - currentStartTick >= blockTimeout) {
                    try {
                        mc.interactionManager.cancelBlockBreaking();
                    } catch (Throwable ignored) {
                    }
                    failed++;
                    failedPositions.add(new PosValue(current));
                    current = null;
                    currentStarted = false;
                    if (intervalTicks > 0) intervalRemaining = intervalTicks;
                } else {
                    mc.interactionManager.updateBlockBreakingProgress(current, ScriptValues.directionTowardPlayer(current));
                    return true;
                }
            }

            // Start the next still-valid target block in this same tick.
            while (intervalRemaining <= 0 && index < positions.length) {
                BlockPos pos = positions[index++];
                if (!isLoaded(pos)) {
                    skipped++;
                    continue;
                }
                if (!isTarget(pos, w)) {
                    skipped++;
                    continue;
                }
                if (isFluidUnsafe(w, pos)) {
                    unsafe++;
                    unsafePositions.add(new PosValue(pos));
                    skipped++;
                    continue;
                }
                if (eye.squaredDistanceTo(Vec3d.ofCenter(pos)) > reach * reach + 0.05) {
                    failed++;
                    failedPositions.add(new PosValue(pos));
                    continue;
                }
                // Re-check the tool and worst-case durability budget immediately before starting
                // every block. The top-of-tick check above can be stale when the previous block
                // broke earlier in this same tick; without this check the next block could start
                // after the tool already crossed the threshold.
                if (toolSpec != null && !toolSpec.matches(p.getMainHandStack())) {
                    toolLost = true;
                    finish(false, null);
                    return false;
                }
                initDurabilityBudget(p);
                if (startedBlocks >= durabilityBudget) {
                    toolLost = true;
                    finish(false, null);
                    return false;
                }
                Direction face = ScriptValues.directionTowardPlayer(pos);
                mc.interactionManager.attackBlock(pos, face);
                mc.interactionManager.updateBlockBreakingProgress(pos, face);
                startedBlocks++;
                current = pos;
                currentStarted = true;
                currentStartTick = ticks;
                if (!isTarget(pos, w)) {
                    mined++;
                    current = null;
                    currentStarted = false;
                    if (intervalTicks > 0) {
                        intervalRemaining = intervalTicks;
                        break;
                    }
                    continue;
                }
                break;
            }

            if (current == null && intervalRemaining <= 0 && index >= positions.length) {
                finish(false, null);
                return false;
            }
            return true;
        }

        private void finish(boolean cancelled, String error) {
            if (future.isDone()) return;
            try {
                if (currentStarted && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
            } catch (Throwable ignored) {
            }

            long remaining = 0;
            if (current != null) remaining++;
            remaining += Math.max(0, positions.length - index);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("mined", mined);
            result.put("skipped", skipped);
            result.put("failed", failed);
            result.put("failedPositions", new ArrayList<Object>(failedPositions));
            result.put("unsafe", unsafe);
            result.put("unsafePositions", new ArrayList<Object>(unsafePositions));
            result.put("toolLost", toolLost);
            result.put("remaining", remaining);
            result.put("ticks", ticks);
            result.put("cancelled", cancelled);
            if (error != null) result.put("error", error);
            future.complete(result);
        }
    }

    private Object mine(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.mine(pos, opts?) expects a position");
        BlockPos pos = ScriptValues.toBlockPos(args.get(0), "world.mine");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.mine(opts)") : Map.of();
        long timeout = opts.containsKey("timeoutTicks") ? ScriptValues.toLong(opts.get("timeoutTicks"), "timeoutTicks") : 240L;
        double reach = opts.containsKey("reach") ? ScriptValues.toDouble(opts.get("reach"), "world.mine(reach)") : 4.5;
        if (reach <= 0 || reach > SERVER_BLOCK_REACH) throw new ScriptRuntimeError("world.mine: reach must be > 0 and <= " + SERVER_BLOCK_REACH + " (server limit)");

        Direction face = opts.get("face") != null ? ScriptValues.toDirection(opts.get("face"), "world.mine(face)") : null;
        ToolSpec toolSpec = parseToolSpec(opts, "world.mine");

        BlockValue initial = (BlockValue) api.client(() -> {
            ClientWorld w = world();
            if (!isLoaded(pos)) throw new ScriptRuntimeError("Chunk at " + pos.toShortString() + " is not loaded");
            checkReach(pos, reach);
            if (isFluidUnsafe(w, pos)) throw new ScriptRuntimeError("Refusing to mine " + pos.toShortString() + ": removing it could release an adjacent fluid.");
            return blockAt(pos);
        });
        if (initial == null || initial.state.isAir()) return false;
        Direction finalFace = face != null ? face : ScriptValues.directionTowardPlayer(pos);

        if (toolSpec != null && !toolSpec.matches(mc.player.getMainHandStack())) {
            throw new ScriptRuntimeError("Refusing to mine " + pos.toShortString() + ": required tool is not in the main hand.");
        }

        api.client(() -> {
            mc.interactionManager.attackBlock(pos, finalFace);
            return null;
        });

        long start = api.manager().getClientTicks();
        long pausedAtStart = api.runtime().getPausedTicks();
        while (true) {
            api.runtime().checkCancelled();
            boolean done = api.client(() -> {
                ClientWorld w = world();
                if (mc.player == null || mc.player.isDead()) return true;
                if (!isLoaded(pos)) return true;
                BlockState now = w.getBlockState(pos);
                if (now.isAir() || !now.isOf(initial.state.getBlock()) || !now.equals(initial.state)) return true;
                if (toolSpec != null && !toolSpec.matches(mc.player.getMainHandStack())) {
                    mc.interactionManager.cancelBlockBreaking();
                    throw new ScriptRuntimeError("Refusing to mine " + pos.toShortString() + ": required tool is no longer in the main hand.");
                }
                if (isFluidUnsafe(w, pos)) {
                    mc.interactionManager.cancelBlockBreaking();
                    throw new ScriptRuntimeError("Refusing to mine " + pos.toShortString() + ": removing it could release an adjacent fluid.");
                }
                mc.interactionManager.updateBlockBreakingProgress(pos, finalFace);
                return false;
            });
            if (done) return true;

            long activeElapsed = api.manager().getClientTicks() - start - (api.runtime().getPausedTicks() - pausedAtStart);
            if (activeElapsed >= timeout) {
                api.client(() -> {
                    mc.interactionManager.cancelBlockBreaking();
                    return null;
                });
                return false;
            }
            api.runtime().sleepTicks(1);
        }
    }

    private Object attackEntity(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.attackEntity(entity) expects an entity");
        Entity entity = entityArg(args.get(0), "world.attackEntity");
        return api.client(() -> {
            if (!entity.isAlive()) throw new ScriptRuntimeError("Entity is not alive");
            checkEntityReach(entity);
            mc.interactionManager.attackEntity(player(), entity);
            player().swingHand(Hand.MAIN_HAND);
            return true;
        });
    }

    private Object interactEntity(List<Object> args) {
        if (args.isEmpty()) throw new ScriptRuntimeError("world.interactEntity(entity, opts?) expects an entity");
        Entity entity = entityArg(args.get(0), "world.interactEntity");
        Map<String, Object> opts = args.size() > 1 ? options(args.get(1), "world.interactEntity(opts)") : Map.of();
        return api.client(() -> {
            if (!entity.isAlive()) throw new ScriptRuntimeError("Entity is not alive");
            checkEntityReach(entity);
            Hand hand = parseHand(opts.get("hand"), "world.interactEntity(hand)");
            // Default: plain interaction without sneaking; pass { sneak: true } to force sneaking
            // (e.g. to open a donkey's chest). Original sneak state is restored afterwards.
            boolean sneak = opts.get("sneak") instanceof Boolean b && b;
            var result = SneakUtils.callWithSneak(sneak,
                () -> mc.interactionManager.interactEntity(player(), entity, hand));
            if (result.isAccepted()) player().swingHand(hand);
            return result != net.minecraft.util.ActionResult.FAIL;
        });
    }

    private Object useItem(List<Object> args) {
        Map<String, Object> opts = args.isEmpty() ? Map.of() : options(args.get(0), "world.useItem(opts)");
        return api.client(() -> {
            Hand hand = parseHand(opts.get("hand"), "world.useItem(hand)");
            var result = mc.interactionManager.interactItem(player(), hand);
            if (result.isAccepted()) player().swingHand(hand);
            return result != net.minecraft.util.ActionResult.FAIL;
        });
    }

    private static Entity entityArg(Object value, String what) {
        if (value instanceof EntityValue ev) return ev.entity();
        throw new ScriptRuntimeError(what + ": expected an entity value, got " + ScriptValues.typeName(value));
    }

    // ------------------------------------------------------------------
    // Seed biome / surface sand helpers (must run on client thread)
    // ------------------------------------------------------------------

    private static final class SandColumn {
        final int x;
        final int z;
        final int topY;
        final int bottomY;

        SandColumn(int x, int z, int topY, int bottomY) {
            this.x = x;
            this.z = z;
            this.topY = topY;
            this.bottomY = bottomY;
        }
    }

    private static boolean isSandState(BlockState state) {
        return state != null && state.getBlock() == Blocks.SAND;
    }

    /** Highest motion-blocking block Y in a column, or -1 when the chunk is not loaded / empty. */
    static int surfaceYAt(ClientWorld w, int x, int z) {
        if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return -1;
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1;
        if (top < w.getBottomY()) return w.getBottomY() - 1;
        if (top >= w.getTopY()) top = w.getTopY() - 1;
        return top;
    }

    /** True when any block in the 3x3x3 neighbourhood (excluding the block itself) has a fluid. */
    private static boolean hasNearbyFluid(ClientWorld w, BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos n = pos.add(dx, dy, dz);
                    if (n.getY() < w.getBottomY() || n.getY() >= w.getTopY()) continue;
                    if (!w.getChunkManager().isChunkLoaded(n.getX() >> 4, n.getZ() >> 4)) continue;
                    if (!w.getBlockState(n).getFluidState().isEmpty()) return true;
                }
            }
        }
        return false;
    }

    /**
     * Fluid above a sand run with only air/replaceable blocks in between: removing the run would
     * let that fluid drop into the hole. Scans at most 8 blocks upward.
     */
    private static boolean hasFluidAboveThroughAir(ClientWorld w, BlockPos runTop) {
        BlockPos p = runTop.up();
        for (int i = 0; i < 8; i++) {
            if (p.getY() < w.getBottomY() || p.getY() >= w.getTopY()) return false;
            if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) return false;
            BlockState st = w.getBlockState(p);
            if (!st.getFluidState().isEmpty()) return true;
            if (st.isAir() || st.isReplaceable()) {
                p = p.up();
                continue;
            }
            return false;
        }
        return false;
    }

    /**
     * True when mining this block could let a fluid escape:
     * <ul>
     *   <li>a fluid is within the 3x3x3 neighbourhood of the block;</li>
     *   <li>the sand column above the block contains a fluid-adjacent sand block - removing a
     *       lower block would let that column settle down one block and could open the barrier
     *       (the classic "lake enclosed by a one-sand-thick wall" case);</li>
     *   <li>fluid sits above the top of this sand run with only air in between.</li>
     * </ul>
     * This is deliberately conservative: a block for which any of these is true is never mined
     * and is never offered as a search candidate.
     */
    // ------------------------------------------------------------------
    // Walkable surface route (pickup heuristic)
    // ------------------------------------------------------------------

    /**
     * A standable surface column for walking: the highest motion-blocking block must be a
     * non-fluid, non-air block with a collision shape, and there must be no fluid directly above
     * it. Returns {@code Integer.MIN_VALUE} when the column is unloaded, fluid, or has no ground.
     */
    private static int walkTop(ClientWorld w, int x, int z, Map<Long, Integer> cache) {
        long key = (((long) x) << 32) ^ (z & 0xffffffffL);
        Integer cached = cache.get(key);
        if (cached != null) return cached;
        int top = surfaceYAt(w, x, z);
        int result = Integer.MIN_VALUE;
        if (top >= w.getBottomY() && top < w.getTopY()) {
            BlockPos pos = new BlockPos(x, top, z);
            BlockState state = w.getBlockState(pos);
            boolean fluid = !state.getFluidState().isEmpty();
            BlockPos above = pos.up();
            boolean fluidAbove = above.getY() < w.getTopY()
                && !w.getBlockState(above).getFluidState().isEmpty();
            boolean solid = !state.isAir() && !fluid && !state.getCollisionShape(w, pos).isEmpty();
            if (solid && !fluidAbove) result = top;
        }
        cache.put(key, result);
        return result;
    }

    /**
     * Compares a walkable surface route (a Baritone-style walking route over standable columns)
     * with the straight-line/geodesic XZ distance. The script uses this to decide whether a nearby
     * ground drop can simply be walked to or should use the Air-Jump flight strategy.
     *
     * <p>Rules: the player and drop block columns must be standable, the vertical difference
     * between the player feet and the drop and between the end columns must be small
     * ({@code maxY}), and every route step may change the surface height by at most one block.
     * The route is found with Dijkstra over 8-neighbour surface columns within a bounded box
     * around start/target; only routes no longer than the straight/geodesic distance times
     * {@code maxDetour} are explored. In geodesic mode the route cost includes vertical steps and
     * {@code detour}/{@code ok} compare against the 3D start-to-target geodesic distance; the XZ
     * {@code straight}/{@code detour} fields are still reported for compatibility.
     * Result: {@code ok} (walks are at least as good as the straight/geodesic line within the detour
     * limit), {@code reason}, {@code length}, {@code straight}, {@code detour}, {@code geodesic},
     * {@code geodesicDetour}, {@code yDiff}, {@code vertical}, {@code startTop}, {@code targetTop},
     * {@code nodes}.</p>
     */
    private static Map<String, Object> walkRoute(ClientWorld w, BlockPos from, BlockPos to,
                                                 double maxDetour, double maxY, int radius, int maxNodes, boolean geodesic) {
        Map<String, Object> out = new LinkedHashMap<>();
        double startCenterX = from.getX() + 0.5, startCenterZ = from.getZ() + 0.5;
        double targetCenterX = to.getX() + 0.5, targetCenterZ = to.getZ() + 0.5;
        double straight = Math.hypot(targetCenterX - startCenterX, targetCenterZ - startCenterZ);
        if (straight < 0.5) straight = 0.5;
        double yDiff = to.getY() - from.getY();
        double geodesicDist = Math.hypot(straight, yDiff);
        if (geodesicDist < 0.5) geodesicDist = 0.5;
        out.put("straight", straight);
        out.put("geodesic", geodesicDist);
        out.put("yDiff", yDiff);
        out.put("length", -1.0);
        out.put("detour", -1.0);
        out.put("geodesicDetour", -1.0);
        out.put("vertical", 0);
        out.put("startTop", -1);
        out.put("targetTop", -1);
        out.put("nodes", 0);

        if (Math.abs(yDiff) > maxY) {
            out.put("ok", false);
            out.put("reason", "y-difference " + Math.round(yDiff * 100) / 100.0 + " exceeds maxY " + maxY);
            return out;
        }
        if (straight > radius + 0.6) {
            out.put("ok", false);
            out.put("reason", "target " + Math.round(straight * 100) / 100.0 + " blocks away exceeds radius " + radius);
            return out;
        }

        Map<Long, Integer> topCache = new HashMap<>();
        int startTop = walkTop(w, from.getX(), from.getZ(), topCache);
        int targetTop = walkTop(w, to.getX(), to.getZ(), topCache);
        out.put("startTop", startTop);
        out.put("targetTop", targetTop);
        if (startTop == Integer.MIN_VALUE || targetTop == Integer.MIN_VALUE) {
            out.put("ok", false);
            out.put("reason", "start or target column is not standable (unloaded/fluid/no ground)");
            return out;
        }
        out.put("vertical", targetTop - startTop);
        // The drop must actually be on/just above the target surface (not buried under cover or
        // in an air gap); otherwise walking to the column cannot pick it up.
        if (to.getY() < targetTop - 0.1 || to.getY() > targetTop + 1.8) {
            out.put("ok", false);
            out.put("reason", "drop is not on the target surface (dropY=" + to.getY() + ", surface top=" + targetTop + ")");
            return out;
        }
        if (Math.abs((startTop + 1.0) - from.getY()) > 1.2) {
            out.put("ok", false);
            out.put("reason", "player is not standing on the start surface");
            return out;
        }

        double metricStraight = geodesic ? geodesicDist : straight;
        double limit = metricStraight * maxDetour + 0.75;
        int margin = 6 + (int) Math.ceil(straight * 0.15);
        if (margin > 12) margin = 12;
        int minX = Math.min(from.getX(), to.getX()) - margin;
        int maxX = Math.max(from.getX(), to.getX()) + margin;
        int minZ = Math.min(from.getZ(), to.getZ()) - margin;
        int maxZ = Math.max(from.getZ(), to.getZ()) + margin;

        final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        Map<Long, Double> best = new HashMap<>();
        PriorityQueue<double[]> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a[2]));
        long startKey = (((long) from.getX()) << 32) ^ (from.getZ() & 0xffffffffL);
        long targetKey = (((long) to.getX()) << 32) ^ (to.getZ() & 0xffffffffL);
        best.put(startKey, 0.0);
        pq.add(new double[]{from.getX(), from.getZ(), 0.0});
        int nodes = 0;
        double found = -1;
        while (!pq.isEmpty()) {
            double[] cur = pq.poll();
            int cx = (int) cur[0], cz = (int) cur[1];
            double cd = cur[2];
            long ckey = (((long) cx) << 32) ^ (cz & 0xffffffffL);
            Double cb = best.get(ckey);
            if (cb == null || cd > cb + 1.0e-9) continue;
            if (cx == to.getX() && cz == to.getZ()) {
                found = cd;
                break;
            }
            if (++nodes > maxNodes) break;
            int ctop = walkTop(w, cx, cz, topCache);
            if (ctop == Integer.MIN_VALUE) continue;
            for (int[] d : DIRS) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                int ntop = walkTop(w, nx, nz, topCache);
                if (ntop == Integer.MIN_VALUE) continue;
                if (Math.abs(ntop - ctop) > 1) continue;
                double step = (d[0] != 0 && d[1] != 0) ? 1.41421356237 : 1.0;
                if (geodesic) {
                    double dy = ntop - ctop;
                    step = Math.sqrt(step * step + dy * dy);
                }
                double nd = cd + step;
                if (nd > limit) continue;
                long nkey = (((long) nx) << 32) ^ (nz & 0xffffffffL);
                Double nb = best.get(nkey);
                if (nb != null && nb <= nd + 1.0e-9) continue;
                best.put(nkey, nd);
                pq.add(new double[]{nx, nz, nd});
            }
        }

        out.put("nodes", nodes);
        if (found < 0) {
            out.put("ok", false);
            out.put("reason", "no walkable route within detour limit " + maxDetour + " (straight=" + Math.round(straight * 100) / 100.0 + ", explored " + nodes + " columns)");
            return out;
        }
        double detour = found / straight;
        double geodesicDetour = found / geodesicDist;
        out.put("length", found);
        out.put("detour", detour);
        out.put("geodesicDetour", geodesicDetour);
        double usedDetour = geodesic ? geodesicDetour : detour;
        boolean ok = usedDetour <= maxDetour;
        out.put("ok", ok);
        String basis = geodesic ? "geodesic " + Math.round(geodesicDist * 100) / 100.0 : "straight " + Math.round(straight * 100) / 100.0;
        if (ok) {
            out.put("reason", "walkable route " + Math.round(found * 100) / 100.0 + " blocks vs " + basis + " (detour " + Math.round(usedDetour * 100) / 100.0 + ")");
        } else {
            out.put("reason", "walkable route detour " + Math.round(usedDetour * 100) / 100.0 + " exceeds " + maxDetour);
        }
        return out;
    }

    private static boolean isFluidUnsafe(ClientWorld w, BlockPos pos) {
        BlockPos up = pos;
        int guard = 0;
        while (true) {
            if (hasNearbyFluid(w, up)) return true;
            BlockPos next = up.up();
            if (guard++ > 64 || next.getY() >= w.getTopY()) break;
            if (!w.getChunkManager().isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) break;
            if (!isSandState(w.getBlockState(next))) break;
            up = next;
        }
        return hasFluidAboveThroughAir(w, up);
    }

    /** Air-like cell (non-solid) with no motion-blocking block above it in its column (sky access). */
    private static boolean isSkyOpenAir(ClientWorld w, int x, int y, int z) {
        if (y < w.getBottomY() || y >= w.getTopY()) return false;
        if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return false;
        if (w.getBlockState(new BlockPos(x, y, z)).isSolidBlock(w, new BlockPos(x, y, z))) return false;
        int top = surfaceYAt(w, x, z);
        return top >= 0 && top < y;
    }

    /**
     * A sand run is "outdoor" (not cave/underground) when it has sky-open air directly above its
     * top or horizontally beside its top / one block above its top. Normal surface sand passes
     * immediately (the air above it has sky access). Sand under a floating cover (for example a
     * lone floating sandstone block in the air) also passes when the surrounding column is open to
     * the sky, while sand in a cave or under a terrain roof has no sky-open neighbour and fails.
     */
    private static boolean runHasOpenSkyExposure(ClientWorld w, int x, int z, int topY) {
        if (isSkyOpenAir(w, x, topY + 1, z)) return true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            if (isSkyOpenAir(w, x + d[0], topY + 1, z + d[1])) return true;
            if (isSkyOpenAir(w, x + d[0], topY, z + d[1])) return true;
        }
        return false;
    }

    /**
     * Splits a contiguous sand run [bottom, top] at fluid-unsafe blocks and adds safe sub-runs.
     * Scanning top-down, once a block is fluid-unsafe every block below it in the run is unsafe
     * too (mining below would let that block fall into the gap). Fluid above the run with only
     * air in between makes the whole run unsafe.
     */
    private static void addSafeSubRuns(ClientWorld w, int x, int z, int top, int bottom, int minY, int maxY, List<SandColumn> out) {
        boolean blocked = hasFluidAboveThroughAir(w, new BlockPos(x, top, z));
        int runTop = -1;
        for (int y = top; y >= bottom; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!blocked && hasNearbyFluid(w, pos)) blocked = true;
            boolean safe = !blocked;
            if (safe) {
                if (runTop < 0) runTop = y;
            } else if (runTop >= 0) {
                int subBottom = Math.max(bottom, y + 1);
                if (runTop >= minY && subBottom <= maxY) out.add(new SandColumn(x, z, runTop, subBottom));
                runTop = -1;
            }
        }
        if (runTop >= 0) {
            if (runTop >= minY && bottom <= maxY) out.add(new SandColumn(x, z, runTop, bottom));
        }
    }

    /**
     * Finds eligible outdoor sand runs in a column:
     * <ul>
     *   <li>If the topmost motion-blocking block is sand, its contiguous sand run is eligible
     *       (normal desert surface); deeper runs are ignored.</li>
     *   <li>Otherwise the column is scanned downward (up to 40 blocks below the top) for sand runs
     *       that pass {@link #runHasOpenSkyExposure}. This includes sand below a lone floating
     *       block or a thin air gap, while sand in a cave or under a terrain roof stays excluded.</li>
     *   <li>Fluid-unsafe sand blocks (any fluid in the 3x3x3 neighbourhood) are removed from the
     *       candidate runs entirely.</li>
     * </ul>
     */
    private static List<SandColumn> findEligibleSandRuns(ClientWorld w, int x, int z, int minY, int maxY) {
        List<SandColumn> out = new ArrayList<>();
        if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return out;
        int bottomY = w.getBottomY();
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1;
        if (top < bottomY || top >= w.getTopY()) return out;

        if (isSandState(w.getBlockState(new BlockPos(x, top, z)))) {
            int bottom = top;
            while (bottom - 1 >= bottomY && isSandState(w.getBlockState(new BlockPos(x, bottom - 1, z)))) bottom--;
            addSafeSubRuns(w, x, z, top, bottom, minY, maxY, out);
            return out;
        }

        int limit = Math.max(bottomY, top - 40);
        int y = top;
        while (y >= limit) {
            if (isSandState(w.getBlockState(new BlockPos(x, y, z)))) {
                int runTop = y;
                int runBottom = y;
                while (runBottom - 1 >= limit && isSandState(w.getBlockState(new BlockPos(x, runBottom - 1, z)))) runBottom--;
                if (runHasOpenSkyExposure(w, x, z, runTop)) {
                    addSafeSubRuns(w, x, z, runTop, runBottom, minY, maxY, out);
                }
                y = runBottom - 1;
                continue;
            }
            y--;
        }
        return out;
    }

    private static List<Map<String, Object>> surfaceSandColumns(BlockPos min, BlockPos max) {
        ClientWorld w = world();
        int x0 = Math.min(min.getX(), max.getX()), x1 = Math.max(min.getX(), max.getX());
        int z0 = Math.min(min.getZ(), max.getZ()), z1 = Math.max(min.getZ(), max.getZ());
        int minY = Math.min(min.getY(), max.getY());
        int maxY = Math.max(min.getY(), max.getY());
        long area = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        if (area > 262_144L) throw new ScriptRuntimeError("surfaceSand area is too large (" + area + " columns, max 262144)");

        List<Map<String, Object>> result = new ArrayList<>();
        List<SandColumn> columns = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                columns.addAll(findEligibleSandRuns(w, x, z, minY, maxY));
            }
        }
        for (SandColumn c : columns) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("x", (long) c.x);
            m.put("z", (long) c.z);
            m.put("topY", (long) c.topY);
            m.put("bottomY", (long) c.bottomY);
            m.put("count", (long) (c.topY - c.bottomY + 1));
            m.put("top", new PosValue(new BlockPos(c.x, c.topY, c.z)));
            result.add(m);
        }
        return result;
    }

    /**
     * Surface sand blocks currently reachable from the player's eye (within {@code reach} blocks
     * of the block centre), sorted highest layer first and then nearest. Sand whose column is
     * currently in a falling-block entity is skipped when {@code ignoreFalling} is set, so the
     * miner can work on other blocks while those are still in flight.
     */
    /** Radii used to detect an enclosing pit/shaft: walls must be close around the player. */
    private static final int[] PIT_RADII = {2, 3, 4, 5, 6, 8};
    private static final int[] ESCAPE_RADII = {2, 3, 4, 5, 6, 8, 10, 12, 16, 20, 24, 32};
    private static final int[][] ESCAPE_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /**
     * Player is "underground" only when the air around them is not connected to open sky within a
     * small local volume. A pit/shaft open to the sky is therefore NOT underground (it is handled
     * by pit detection), and a lone floating block above the player (with open air around it) does
     * NOT make the area below it a cave. Real caves/overhangs have no sky-open cell reachable
     * through local air, so they return true.
     */
    private static int[] footprintXs(ClientPlayerEntity p) {
        int a = (int) Math.floor(p.getX() - 0.3);
        int b = (int) Math.floor(p.getX() + 0.3);
        return a == b ? new int[]{a} : new int[]{a, b};
    }

    private static int[] footprintZs(ClientPlayerEntity p) {
        int a = (int) Math.floor(p.getZ() - 0.3);
        int b = (int) Math.floor(p.getZ() + 0.3);
        return a == b ? new int[]{a} : new int[]{a, b};
    }

    /**
     * True when the player is under a solid ceiling (cave/tunnel/roof) AND below the local surface
     * top (max heightmap within 2 blocks). This catches cave entrances/tunnels that still have a
     * short path to open sky (where findSkyExit() would say "not underground"): walking into a
     * cave mouth must be treated as cave entry, not as normal surface roaming. An artificial roof
     * over flat ground at the same walking level is covered but not below the surrounding surface,
     * so it is not flagged as a cave (the open-sky exit walk still handles roofs when needed).
     */
    static boolean isPlayerCoveredUnderground(ClientWorld w, ClientPlayerEntity p) {
        if (!hasCaveCeiling(w, p)) return false;
        int pbx = p.getBlockX();
        int pbz = p.getBlockZ();
        int maxSurf = -1;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int s = surfaceYAt(w, pbx + dx, pbz + dz);
                if (s > maxSurf) maxSurf = s;
            }
        }
        return maxSurf >= 0 && p.getY() < maxSurf + 0.5;
    }

    private static boolean hasCaveCeiling(ClientWorld w, ClientPlayerEntity p) {
        int fromY = (int) Math.floor(p.getY()) + 2;
        int toY = fromY + 8;
        int[] xs = footprintXs(p);
        int[] zs = footprintZs(p);
        // Require EVERY footprint column to be covered: standing on the open-sky side of a
        // roof/cave boundary (AABB overlapping one covered column) must not count as "in a cave"
        // once the player's own block centre is outside, otherwise escape walks to the nearest
        // open block would still verify as cave=true and loop.
        for (int x : xs) {
            for (int z : zs) {
                if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return false;
                boolean covered = false;
                for (int y = fromY; y <= toY; y++) {
                    if (y >= w.getTopY()) break;
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState st = w.getBlockState(pos);
                    if (st != null && st.isSolidBlock(w, pos)) {
                        covered = true;
                        break;
                    }
                }
                if (!covered) return false;
            }
        }
        return true;
    }

    /**
     * Ground-drop test used by itemDrops({groundOnly:true}):
     * - exposed drop (at/above its column top): ground unless it sits in a deep narrow shaft/ravine
     *   (>=6 of 8 neighbouring columns are at least maxRelativeDepth higher than the drop);
     * - covered drop: only allowed when it is DIRECTLY under contiguous sand blocks (diggable
     *   cover, no air gap, no non-sand block) and the cover is at most maxCoverDepth thick. This
     *   allows "sand fell on top of the drop" dig-down pickups while ignoring drops inside caves
     *   (air gap / stone roof) and deep underground.
     */
    private static boolean isGroundDropAt(ClientWorld w, Vec3d point, double maxRelativeDepth, double maxCoverDepth) {
        BlockPos pos = BlockPos.ofFloored(point);
        if (!w.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return false;
        int colTop = surfaceYAt(w, pos.getX(), pos.getZ());
        if (colTop < 0) return false;

        if (point.y >= colTop + 0.45) {
            if (maxRelativeDepth <= 0) return true;
            int high = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    int top = surfaceYAt(w, pos.getX() + dx, pos.getZ() + dz);
                    if (top < 0) continue;
                    if (top + 1.0 >= pos.getY() + 0.45 + maxRelativeDepth) high++;
                }
            }
            return high < 6;
        }

        int dropBlockY = pos.getY();
        if (colTop - dropBlockY > maxCoverDepth) return false;
        for (int y = dropBlockY + 1; y <= colTop; y++) {
            BlockPos p = new BlockPos(pos.getX(), y, pos.getZ());
            if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) return false;
            BlockState st = w.getBlockState(p);
            if (st == null || !Registries.BLOCK.getId(st.getBlock()).toString().equals("minecraft:sand")) return false;
        }
        return true;
    }

    /**
     * Nearest open-sky air cell reachable from the player's feet/head through non-solid space, or
     * null when the player is underground/in a cave with no reachable sky exit within the BFS
     * bounds. Used both for the underground flag and as a walk-out target (under overhangs/roofs
     * and cave mouths the exit cell is at the same level as the player, outside the cover).
     */
    static int[] findSkyExit(ClientWorld w, ClientPlayerEntity p) {
        int feetY = p.getBlockY();
        int pbx = p.getBlockX();
        int pbz = p.getBlockZ();
        int[] xs = footprintXs(p);
        int[] zs = footprintZs(p);

        // Fast path: if any column overlapped by the player's footprint has no motion-blocking
        // block at/above the feet, that column is open to the sky (standing on a block boundary
        // next to a shaft/ledge must not make the player look underground).
        for (int x : xs) {
            for (int z : zs) {
                int surface = surfaceYAt(w, x, z);
                // Return the open column itself (not the player's centre block, which may still be
                // under a roof edge when standing on a covered/uncovered block boundary).
                if (surface >= 0 && surface < feetY) return new int[]{x, feetY, z};
            }
        }

        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        HashSet<Long> seen = new HashSet<>();
        int minY = Math.max(w.getBottomY(), feetY - 8);
        int maxY = Math.min(w.getTopY() - 1, feetY + 48);

        for (int x : xs) {
            for (int z : zs) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos start = new BlockPos(x, feetY + dy, z);
                    if (start.getY() < minY || start.getY() > maxY) continue;
                    if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
                    BlockState st = w.getBlockState(start);
                    if (st.isSolidBlock(w, start)) continue;
                    long key = packPos(start);
                    if (seen.add(key)) queue.add(start);
                }
            }
        }

        int visited = 0;
        int[] dxs = {1, -1, 0, 0, 0, 0};
        int[] dys = {0, 0, 1, -1, 0, 0};
        int[] dzs = {0, 0, 0, 0, 1, -1};

        while (!queue.isEmpty() && visited < 16000) {
            BlockPos pos = queue.poll();
            visited++;
            if (isSkyOpenAir(w, pos.getX(), pos.getY(), pos.getZ())) {
                return new int[]{pos.getX(), pos.getY(), pos.getZ()};
            }

            for (int i = 0; i < 6; i++) {
                int nx = pos.getX() + dxs[i];
                int ny = pos.getY() + dys[i];
                int nz = pos.getZ() + dzs[i];
                if (Math.abs(nx - pbx) > 24 || Math.abs(nz - pbz) > 24) continue;
                if (ny < minY || ny > maxY) continue;
                BlockPos n = new BlockPos(nx, ny, nz);
                if (!w.getChunkManager().isChunkLoaded(nx >> 4, nz >> 4)) continue;
                BlockState st = w.getBlockState(n);
                if (st.isSolidBlock(w, n)) continue;
                long key = packPos(n);
                if (seen.add(key)) queue.add(n);
            }
        }
        return null;
    }

    static boolean isPlayerUnderground(ClientWorld w, ClientPlayerEntity p) {
        return findSkyExit(w, p) == null;
    }

    /**
     * A drop/point is "exposed" when it is at or above the topmost motion-blocking block of its
     * own column (open to the sky): drops resting on the surface or at the bottom of an open
     * 1x1 hole/trench qualify, drops inside caves or under a roof/overhang do not.
     */
    private static boolean isExposedSurfaceAt(ClientWorld w, Vec3d point) {
        BlockPos pos = BlockPos.ofFloored(point);
        if (!w.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return false;
        int colTop = surfaceYAt(w, pos.getX(), pos.getZ());
        if (colTop < 0) return false;
        return point.y >= colTop + 0.45;
    }

    /**
     * True only when every column overlapped by the player's AABB footprint is blocked by a
     * solid block between the player's head and the target feet height. Checking the footprint
     * (instead of the single block under the player's centre) avoids false "overhead blocked"
     * errors when standing on a block boundary next to an open column.
     */
    private static boolean hasCeilingAbove(ClientWorld w, ClientPlayerEntity p, double targetFeetY) {
        int fromY = (int) Math.floor(p.getY()) + 2;
        int toY = (int) Math.floor(targetFeetY) + 1;
        int[] xs = footprintXs(p);
        int[] zs = footprintZs(p);

        for (int x : xs) {
            for (int z : zs) {
                boolean blocked = false;
                for (int y = fromY; y <= toY; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                        blocked = true;
                        break;
                    }
                    BlockState st = w.getBlockState(pos);
                    if (st == null || st.isSolidBlock(w, pos)) {
                        blocked = true;
                        break;
                    }
                }
                if (!blocked) return false; // at least one footprint column is open: steering can use it
            }
        }
        return true;
    }

    private static long packPos(BlockPos pos) {
        return ((long) (pos.getX() & 0x3FFFFFF) << 38) | ((long) (pos.getZ() & 0x3FFFFFF) << 12) | (pos.getY() & 0xFFF);
    }

    /**
     * True when any solid block is within ~3 blocks above the player's feet+2 in the player's
     * footprint (a roof/overhang/tree canopy). In that case the "high surfaces" around the player
     * are a ceiling/overhang rather than pit walls, so pit detection must not fire; underground
     * BFS and the walk-out fallback handle real caves/overhangs.
     */
    private static boolean hasSolidOverheadNear(ClientWorld w, ClientPlayerEntity p) {
        int fromY = (int) Math.floor(p.getY()) + 2;
        int toY = fromY + 2;
        int[] xs = footprintXs(p);
        int[] zs = footprintZs(p);
        for (int x : xs) {
            for (int z : zs) {
                for (int y = fromY; y <= toY; y++) {
                    if (y >= w.getTopY()) continue;
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
                    BlockState st = w.getBlockState(pos);
                    if (st != null && st.isSolidBlock(w, pos)) return true;
                }
            }
        }
        return false;
    }

    /**
     * Client-thread analysis used by the Air-Jump pit escape: detects whether the player is
     * underground or enclosed in a pit/shaft (7-8 of 8 directions at a ring radius are at least
     * ~2 blocks higher), finds the nearest climbable rim across several radii/directions, and
     * checks whether a solid ceiling blocks a straight-up ascent. One call replaces dozens of
     * script-side surfaceY round trips.
     */
    private static Map<String, Object> escapeInfo(Map<String, Object> opts) {
        int maxRadius = opts.get("maxRadius") != null ? ScriptValues.toInt(opts.get("maxRadius"), "escapeInfo.maxRadius") : 32;
        if (maxRadius < 4 || maxRadius > 48) throw new ScriptRuntimeError("world.escapeInfo: maxRadius must be 4..48");

        ClientWorld w = world();
        ClientPlayerEntity p = player();
        double px = p.getX();
        double py = p.getY();
        double pz = p.getZ();
        int pbx = p.getBlockX();
        int pbz = p.getBlockZ();

        int[] skyExit = findSkyExit(w, p);
        boolean underground = skyExit == null;
        boolean cave = isPlayerCoveredUnderground(w, p);

        boolean pit = false;
        for (int d : PIT_RADII) {
            if (d > maxRadius) break;
            int high = 0;
            for (int[] dir : ESCAPE_DIRS) {
                int tx = (int) Math.floor(px + dir[0] * d);
                int tz = (int) Math.floor(pz + dir[1] * d);
                int sy = surfaceYAt(w, tx, tz);
                if (sy >= 0 && (sy + 1.0) > py + 1.5) high++;
            }
            // All 8 directions must be at least ~2 blocks higher: one open side means the
            // player can walk out, so don't treat a 7/8 ring (ledge, trench end, path glitch)
            // as a pit and force an Air-Jump escape.
            if (high >= 8) {
                pit = true;
                break;
            }
        }
        if (pit && hasSolidOverheadNear(w, p)) pit = false;

        int[] target = null;
        int bestD = Integer.MAX_VALUE;
        double bestClimb = Double.MAX_VALUE;
        for (int d : ESCAPE_RADII) {
            if (d > maxRadius) break;
            for (int[] dir : ESCAPE_DIRS) {
                int tx = (int) Math.floor(px + dir[0] * d);
                int tz = (int) Math.floor(pz + dir[1] * d);
                int sy = surfaceYAt(w, tx, tz);
                if (sy < 0) continue;
                double climb = (sy + 1.0) - py;
                if (climb < 1.0) continue;
                BlockPos topPos = new BlockPos(tx, sy, tz);
                BlockState topState = w.getBlockState(topPos);
                if (topState == null || topState.isAir() || !topState.isSolidBlock(w, topPos)) continue;
                if (!topState.getFluidState().isEmpty()) continue;
                if (d < bestD || (d == bestD && climb < bestClimb)) {
                    target = new int[]{tx, sy + 1, tz, sy};
                    bestD = d;
                    bestClimb = climb;
                }
            }
        }

        boolean ceilingBlocked = false;
        if (target != null) {
            ceilingBlocked = hasCeilingAbove(w, p, target[1]);
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("underground", underground);
        m.put("cave", cave);
        m.put("pit", pit);
        if (skyExit != null) {
            List<Object> exit = new ArrayList<>(3);
            exit.add((long) skyExit[0]);
            exit.add((long) skyExit[1]);
            exit.add((long) skyExit[2]);
            m.put("exit", exit);
        } else {
            m.put("exit", null);
        }
        if (target != null) {
            List<Object> t = new ArrayList<>(4);
            t.add((long) target[0]);
            t.add((double) target[1]);
            t.add((long) target[2]);
            t.add((long) target[3]);
            m.put("target", t);
            m.put("targetDistance", (long) bestD);
            m.put("climb", bestClimb);
        } else {
            m.put("target", null);
            m.put("targetDistance", -1L);
            m.put("climb", 0.0);
        }
        m.put("ceilingBlocked", ceilingBlocked);
        m.put("maxRadius", (long) maxRadius);
        return m;
    }

    /** Client-thread helper used by Baritone movement to stop as soon as eligible sand is in reach. */
    public static boolean hasReachableSurfaceSand(double reach) {
        if (mc.world == null || mc.player == null) return false;
        return !reachableSandBlocks(reach, true).isEmpty();
    }

    private static List<PosValue> reachableSandBlocks(double reach, boolean ignoreFalling) {
        ClientWorld w = world();
        ClientPlayerEntity p = player();
        Vec3d eye = p.getEyePos();
        int r = (int) Math.ceil(reach) + 2;
        int x0 = (int) Math.floor(p.getX()) - r, x1 = (int) Math.floor(p.getX()) + r;
        int z0 = (int) Math.floor(p.getZ()) - r, z1 = (int) Math.floor(p.getZ()) + r;
        int y0 = (int) Math.floor(p.getY()) - r, y1 = (int) Math.floor(p.getY()) + r;

        Box box = new Box(x0, Math.max(w.getBottomY(), y0), z0, x1 + 1, Math.min(w.getTopY(), y1 + 1), z1 + 1);
        List<FallingBlockEntity> falling = ignoreFalling
            ? w.getEntitiesByClass(FallingBlockEntity.class, box, e -> !e.isRemoved())
            : List.of();

        List<PosValue> found = new ArrayList<>();
        List<SandColumn> columns = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                columns.addAll(findEligibleSandRuns(w, x, z, y0, y1));
            }
        }
        for (SandColumn c : columns) {
            int low = Math.max(c.bottomY, y0);
            int high = Math.min(c.topY, y1);
            for (int y = high; y >= low; y--) {
                BlockPos pos = new BlockPos(c.x, y, c.z);
                Vec3d center = Vec3d.ofCenter(pos);
                if (eye.squaredDistanceTo(center) > reach * reach + 1.0E-6) continue;
                if (isFluidUnsafe(w, pos)) continue;
                if (ignoreFalling && isFallingAt(falling, center)) continue;
                found.add(new PosValue(pos));
            }
        }

        found.sort((a, b) -> {
            int cmp = Integer.compare(b.pos.getY(), a.pos.getY());
            if (cmp != 0) return cmp;
            return Double.compare(eye.squaredDistanceTo(Vec3d.ofCenter(a.pos)), eye.squaredDistanceTo(Vec3d.ofCenter(b.pos)));
        });
        return found;
    }

    private static boolean isFallingAt(List<FallingBlockEntity> falling, Vec3d blockCenter) {
        for (FallingBlockEntity e : falling) {
            if (e.isRemoved()) continue;
            if (Math.abs(e.getX() - blockCenter.x) <= 0.9
                && Math.abs(e.getZ() - blockCenter.z) <= 0.9
                && e.getY() >= blockCenter.y - 2.0 && e.getY() <= blockCenter.y + 2.5) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Container scanning
    // ------------------------------------------------------------------

    private static boolean isContainerBlock(BlockState state) {
        return state.getBlock() instanceof ChestBlock || state.getBlock() instanceof BarrelBlock
            || state.getBlock() instanceof ShulkerBoxBlock || state.getBlock() instanceof HopperBlock
            || state.getBlock() instanceof DispenserBlock || state.getBlock() instanceof DropperBlock;
    }

    private static List<BlockValue> scanContainers(BlockPos center, int radius) {
        ClientWorld w = world();
        List<BlockValue> result = new ArrayList<>();
        int x0 = center.getX() - radius, x1 = center.getX() + radius;
        int y0 = Math.max(center.getY() - radius, w.getBottomY()), y1 = Math.min(center.getY() + radius, w.getTopY() - 1);
        int z0 = center.getZ() - radius, z1 = center.getZ() + radius;

        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = y0; y <= y1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = w.getBlockState(pos);
                    if (!isContainerBlock(state)) continue;

                    // A double chest consists of two block positions sharing one inventory; report it once.
                    if (state.getBlock() instanceof ChestBlock) {
                        ChestType type = state.get(ChestBlock.CHEST_TYPE);
                        if (type == ChestType.RIGHT) continue;
                    }

                    result.add(new BlockValue(pos, state));
                }
            }
        }

        result.sort(Comparator.comparingDouble(b -> b.pos.getSquaredDistance(center)));
        return result;
    }

    @Override
    public String scriptType() {
        return "world";
    }

    @Override
    public String scriptDisplay() {
        return "world";
    }
}
