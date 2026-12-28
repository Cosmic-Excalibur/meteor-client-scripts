/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryEntryLookup;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.resource.DefaultResourcePack;
import net.minecraft.resource.InputSupplier;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Seed-based overworld biome queries for scripts, using the game's own 1.20.1 multi-noise
 * generator (the same vanilla logic ChunkBase/cubiomes model for this version).
 *
 * <p>The client does not know the server seed, so the script passes it explicitly. Sampling the
 * 1.20.1 {@link MultiNoiseBiomeSource} with a {@link NoiseConfig} built from that seed yields the
 * exact biome at any block column, without needing the chunk to be loaded.</p>
 */
public final class SeedBiomeMap {
    private static final String DESERT = "minecraft:desert";
    private static final int MAX_SESSIONS = 4;
    /** Vanilla 1.20.1 worldgen registries loaded from the client's vanilla data resources. */
    private static volatile DynamicRegistryManager.Immutable worldgenRegistries;
    private static final LinkedHashMap<Long, Session> SESSIONS = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Session> eldest) {
            return size() > MAX_SESSIONS;
        }
    };
    /** Recently computed connected desert regions, reused across script activations. */
    private static final int MAX_REGION_CACHE = 12;
    private static final LinkedHashMap<String, List<Map<String, Object>>> REGION_CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Map<String, Object>>> eldest) {
            return size() > MAX_REGION_CACHE;
        }
    };

    private SeedBiomeMap() {}

    private static final class Session {
        final NoiseConfig noise;
        final MultiNoiseBiomeSource source;
        final MultiNoiseUtil.MultiNoiseSampler sampler;

        Session(NoiseConfig noise, MultiNoiseBiomeSource source) {
            this.noise = noise;
            this.source = source;
            this.sampler = noise.getMultiNoiseSampler();
        }
    }

    private static Session session(long seed, DefaultResourcePack pack) {
        synchronized (SESSIONS) {
            Session cached = SESSIONS.get(seed);
            if (cached != null) return cached;

            // The client's synced dynamic registries do not include worldgen registries
            // (noise_settings/noise/multi_noise_parameter_list are server-side only), so load the
            // vanilla 1.20.1 worldgen registries from the client's vanilla data resources once.
            // This is the same data the vanilla server uses to build its overworld generator.
            // This method is called from the script worker thread (after capturing the pack on the
            // client thread), so registry loading and biome sampling do not stall rendering.
            if (worldgenRegistries == null) {
                // The client resource manager exposes client assets only (data/ resources are not in
                // its resource packs, so getAllResources() finds no worldgen JSON and the loaded
                // registries would be empty). The vanilla client jar's data/ is available through
                // the default resource pack as SERVER_DATA, so build a tiny data-only resource
                // manager around it and load the vanilla 1.20.1 worldgen registries from that.
                worldgenRegistries = RegistryLoader.load(
                    new VanillaDataResourceManager(pack),
                    DynamicRegistryManager.of(Registries.REGISTRIES),
                    RegistryLoader.DYNAMIC_REGISTRIES
                );
            }
            RegistryEntryLookup.RegistryLookup lookup = worldgenRegistries.createRegistryLookup();
            NoiseConfig noise = NoiseConfig.create(lookup, ChunkGeneratorSettings.OVERWORLD, seed);

            RegistryEntryLookup<MultiNoiseBiomeSourceParameterList> listLookup = lookup.getOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
            RegistryKey<MultiNoiseBiomeSourceParameterList> key = RegistryKey.of(
                RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST,
                MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD.id()
            );
            RegistryEntry.Reference<MultiNoiseBiomeSourceParameterList> entry = listLookup.getOrThrow(key);
            MultiNoiseBiomeSource source = MultiNoiseBiomeSource.create(entry);

            Session created = new Session(noise, source);
            SESSIONS.put(seed, created);
            return created;
        }
    }

    /** Biome id at the given block coordinates (surface biome for the given y). */
    public static String biomeAt(DefaultResourcePack pack, long seed, int blockX, int blockY, int blockZ) {
        Session s = session(seed, pack);
        RegistryEntry<Biome> biome = s.source.getBiome(blockX >> 2, blockY >> 2, blockZ >> 2, s.sampler);
        return biome.getKey().map(k -> k.getValue().toString()).orElse("unknown");
    }

    public static boolean isDesertAt(DefaultResourcePack pack, long seed, int blockX, int blockY, int blockZ) {
        return DESERT.equals(biomeAt(pack, seed, blockX, blockY, blockZ));
    }

    private static long pack(int gx, int gz) {
        return ((long) gx << 32) ^ (gz & 0xFFFFFFFFL);
    }

    /**
     * Finds the connected desert region around a point on a coarse grid. Desert cells within
     * {@code connectDistance} blocks of each other (including across thin non-desert gaps) are
     * treated as one connected region, matching the "deserts within a certain distance are
     * connected" rule used by the script cache and search planner.
     *
     * <p>Sample at block Y=256 (or 316) for surface biomes; sampling at Y=64 can pick deep-cave
     * biomes under high terrain (e.g. dripstone caves) that are not the surface desert.</p>
     */
    public static Map<String, Object> desertRegion(DefaultResourcePack pack, long seed, int blockX, int blockZ, int y, int cellSize, int connectDistance, int maxCells) {
        if (cellSize < 8 || cellSize > 256) throw new ScriptRuntimeError("desertRegion: cellSize must be 8..256");
        if (connectDistance < 0 || connectDistance > 1024) throw new ScriptRuntimeError("desertRegion: connectDistance must be 0..1024");
        if (maxCells < 1 || maxCells > 20000) throw new ScriptRuntimeError("desertRegion: maxCells must be 1..20000");

        int gx0 = Math.floorDiv(blockX, cellSize);
        int gz0 = Math.floorDiv(blockZ, cellSize);
        String baseKey = seed + "|" + y + "|" + cellSize + "|" + connectDistance + "|" + maxCells;
        synchronized (REGION_CACHE) {
            List<Map<String, Object>> cached = REGION_CACHE.get(baseKey);
            if (cached != null) {
                for (Map<String, Object> result : cached) {
                    if (regionContainsCell(result, gx0, gz0)) return result;
                }
            }
        }

        long startNanos = System.nanoTime();
        Session s = session(seed, pack);
        Map<Long, Boolean> desertCache = new HashMap<>();
        java.util.function.BiPredicate<Integer, Integer> isDesertCell = (gx, gz) -> desertCache.computeIfAbsent(pack(gx, gz), k -> {
            int cx = gx * cellSize + cellSize / 2;
            int cz = gz * cellSize + cellSize / 2;
            return isDesertAt(pack, seed, cx, y, cz);
        });

        boolean playerDesert = isDesertAt(pack, seed, blockX, y, blockZ);
        boolean startIsDesert = isDesertCell.test(gx0, gz0) || playerDesert;
        if (!startIsDesert) {
            // Player may be standing in a desert sliver whose cell centre falls outside; look for a
            // nearby desert cell centre before giving up.
            boolean found = false;
            for (int r = 1; r <= 4 && !found; r++) {
                for (int dx = -r; dx <= r && !found; dx++) {
                    for (int dz = -r; dz <= r && !found; dz++) {
                        if (isDesertCell.test(gx0 + dx, gz0 + dz)) found = true;
                    }
                }
            }
            if (!found) throw new ScriptRuntimeError("No desert biome found around (" + blockX + ", " + blockZ + ") for seed " + seed + " (y=" + y + ")");
        }

        // Bridge gaps up to connectDistance blocks: cells within this many grid steps can connect.
        int bridge = Math.max(1, (int) Math.ceil((connectDistance + cellSize) / (double) cellSize));
        if (bridge > 16) bridge = 16;

        ArrayDeque<long[]> queue = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        List<long[]> cells = new ArrayList<>();
        long startKey = pack(gx0, gz0);
        visited.add(startKey);
        queue.add(new long[]{gx0, gz0});
        boolean truncated = false;

        while (!queue.isEmpty()) {
            long[] cur = queue.poll();
            int gx = (int) cur[0];
            int gz = (int) cur[1];
            cells.add(cur);

            if (cells.size() >= maxCells) {
                truncated = !queue.isEmpty();
                break;
            }

            for (int dx = -bridge; dx <= bridge; dx++) {
                for (int dz = -bridge; dz <= bridge; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    int nx = gx + dx;
                    int nz = gz + dz;
                    long nk = pack(nx, nz);
                    if (visited.contains(nk)) continue;

                    // The start cell is always included (player actually stands in desert there).
                    boolean ok = (nx == gx0 && nz == gz0) || isDesertCell.test(nx, nz);
                    if (!ok) continue;

                    visited.add(nk);
                    queue.add(new long[]{nx, nz});
                }
            }
        }

        cells.sort(Comparator.<long[]>comparingLong(c -> c[0]).thenComparingLong(c -> c[1]));
        int minGx = Integer.MAX_VALUE, maxGx = Integer.MIN_VALUE, minGz = Integer.MAX_VALUE, maxGz = Integer.MIN_VALUE;
        List<Object> cellList = new ArrayList<>(cells.size());
        for (long[] c : cells) {
            int gx = (int) c[0];
            int gz = (int) c[1];
            minGx = Math.min(minGx, gx);
            maxGx = Math.max(maxGx, gx);
            minGz = Math.min(minGz, gz);
            maxGz = Math.max(maxGz, gz);
            List<Object> pair = new ArrayList<>(2);
            pair.add((long) gx);
            pair.add((long) gz);
            cellList.add(pair);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("key", "ds" + seed + "_c" + cellSize + "_g" + connectDistance + "_" + minGx + "_" + minGz);
        result.put("seed", seed);
        result.put("cellSize", (long) cellSize);
        result.put("connectDistance", (long) connectDistance);
        result.put("y", (long) y);
        result.put("minGx", (long) minGx);
        result.put("maxGx", (long) maxGx);
        result.put("minGz", (long) minGz);
        result.put("maxGz", (long) maxGz);
        result.put("minX", (long) minGx * cellSize);
        result.put("maxX", (long) (maxGx + 1) * cellSize);
        result.put("minZ", (long) minGz * cellSize);
        result.put("maxZ", (long) (maxGz + 1) * cellSize);
        result.put("cells", cellList);
        result.put("truncated", truncated);
        synchronized (REGION_CACHE) {
            REGION_CACHE.computeIfAbsent(baseKey, k -> new ArrayList<>()).add(result);
        }
        if (Boolean.getBoolean("traversal.debug")) {
            long ms = (System.nanoTime() - startNanos) / 1_000_000L;
            System.out.println("[SeedBiomeMap] desertRegion computed " + cells.size() + " cells, biome samples=" + desertCache.size() + " in " + ms + " ms on " + Thread.currentThread().getName());
        }
        return result;
    }

    private static boolean regionContainsCell(Map<String, Object> region, int gx, int gz) {
        Object cellsObj = region.get("cells");
        if (!(cellsObj instanceof List<?> cells)) return false;
        for (Object cell : cells) {
            if (cell instanceof List<?> pair && pair.size() == 2) {
                if (pair.get(0) instanceof Number nx && pair.get(1) instanceof Number nz && nx.intValue() == gx && nz.intValue() == gz) return true;
            }
        }
        return false;
    }

    /**
     * Minimal data-only {@link ResourceManager} over the vanilla client jar's SERVER_DATA
     * resources (the client's regular resource manager only exposes client assets, so its worldgen
     * registries load empty). Used once to load the 1.20.1 worldgen registries.
     */
    private static final class VanillaDataResourceManager implements ResourceManager {
        private final DefaultResourcePack pack;
        private final ResourcePack wrapper;

        VanillaDataResourceManager(DefaultResourcePack pack) {
            this.pack = pack;
            this.wrapper = new ResourcePack() {
                @Override public InputSupplier<InputStream> openRoot(String... segments) { return pack.openRoot(segments); }
                @Override public InputSupplier<InputStream> open(ResourceType type, Identifier id) { return pack.open(ResourceType.SERVER_DATA, id); }
                @Override public void findResources(ResourceType type, String namespace, String path, ResultConsumer consumer) { pack.findResources(ResourceType.SERVER_DATA, namespace, path, consumer); }
                @Override public Set<String> getNamespaces(ResourceType type) { return pack.getNamespaces(ResourceType.SERVER_DATA); }
                @Override public <T> T parseMetadata(net.minecraft.resource.metadata.ResourceMetadataReader<T> metaReader) { return pack.parseMetadata(metaReader); }
                @Override public String getName() { return pack.getName(); }
                @Override public void close() {}
            };
        }

        @Override
        public Set<String> getAllNamespaces() {
            return pack.getNamespaces(ResourceType.SERVER_DATA);
        }

        @Override
        public Optional<Resource> getResource(Identifier id) {
            InputSupplier<InputStream> supplier = pack.open(ResourceType.SERVER_DATA, id);
            return supplier == null ? Optional.empty() : Optional.of(new Resource(wrapper, supplier));
        }

        @Override
        public List<Resource> getAllResources(Identifier id) {
            List<Resource> result = new ArrayList<>();
            for (String ns : getAllNamespaces()) {
                pack.findResources(ResourceType.SERVER_DATA, ns, id.getPath(), (found, supplier) -> {
                    if (found.equals(id)) result.add(new Resource(wrapper, supplier));
                });
            }
            return result;
        }

        @Override
        public Map<Identifier, Resource> findResources(String startPath, Predicate<Identifier> allowedPathPredicate) {
            Map<Identifier, Resource> result = new LinkedHashMap<>();
            for (String ns : getAllNamespaces()) {
                pack.findResources(ResourceType.SERVER_DATA, ns, startPath, (id, supplier) -> {
                    if (allowedPathPredicate.test(id) && !result.containsKey(id)) result.put(id, new Resource(wrapper, supplier));
                });
            }
            return result;
        }

        @Override
        public Map<Identifier, List<Resource>> findAllResources(String startPath, Predicate<Identifier> allowedPathPredicate) {
            Map<Identifier, List<Resource>> result = new LinkedHashMap<>();
            for (String ns : getAllNamespaces()) {
                pack.findResources(ResourceType.SERVER_DATA, ns, startPath, (id, supplier) -> {
                    if (allowedPathPredicate.test(id)) result.computeIfAbsent(id, k -> new ArrayList<>()).add(new Resource(wrapper, supplier));
                });
            }
            return result;
        }

        @Override
        public Stream<ResourcePack> streamResourcePacks() {
            return Stream.of(wrapper);
        }
    }
}
