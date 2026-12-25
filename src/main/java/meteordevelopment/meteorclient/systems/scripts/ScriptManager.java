/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.ModuleBorrow;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptClientTasks;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptSpeedControl;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptParseException;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptParser;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Discovers {@code .mcs} files, imports/enables/disables/removes scripts and keeps their script
 * modules in sync. A script module exists in the {@code Scripts} category exactly while its script
 * is imported and enabled.
 */
public class ScriptManager extends System<ScriptManager> {
    private static final String[] BUNDLED_SCRIPTS = {
        "string_duper_repair.mcs",
        "loot_collector.mcs",
        "desert_sand_collector.mcs",
        "demo_module_borrow.mcs"
    };

    /** Shared helper libraries installed under {@code scripts/libs/} (not listed as scripts). */
    private static final String[] BUNDLED_LIBS = {
        "libs/common.mcs"
    };

    private File scriptsDir;
    private boolean loaded;

    /** All known scripts: files found on disk plus missing-but-imported placeholders. */
    private final Map<String, ScriptDefinition> definitions = new LinkedHashMap<>();

    /** Imported scripts in import order: id -> enabled. */
    private final LinkedHashMap<String, Boolean> imported = new LinkedHashMap<>();

    /** Saved module state (settings/keybinds/active) for disabled or temporarily missing scripts. */
    private final Map<String, NbtCompound> savedTags = new HashMap<>();

    private final Set<ScriptRuntime> runtimes = new LinkedHashSet<>();

    private volatile long clientTicks;
    private volatile double clientTps = 20.0;
    private final long[] tickSamples = new long[100];
    private int tickSampleIndex;
    private int tickSampleCount;
    private boolean scriptsPaused;

    public ScriptManager() {
        super("scripts");
    }

    public static ScriptManager get() {
        return Systems.get(ScriptManager.class);
    }

    // ------------------------------------------------------------------
    // System lifecycle
    // ------------------------------------------------------------------

    @Override
    public void init() {
        scriptsDir = resolveScriptsDir();
        if (!scriptsDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            scriptsDir.mkdirs();
        }

        installBundledScripts();
        loadOwnState();

        scanFiles(false);
        for (String id : imported.keySet()) {
            if (Boolean.TRUE.equals(imported.get(id))) {
                ScriptDefinition def = definitions.get(id);
                if (def != null && def.isValid()) registerModule(def, null);
            }
        }

        loaded = true;
        ScriptBaritoneControl.init();
        ScriptSpeedControl.init();
        MeteorClient.LOG.info("Scripts folder: {}", scriptsDir.getAbsolutePath());
    }

    @Override
    public void load(File folder) {
        // State is loaded in init() so that script modules can be registered before
        // Systems.load() restores module settings/active flags. Profiles may call load(folder)
        // explicitly; in that case reload our state from that folder.
        if (folder == null || !loaded) return;

        File file = new File(folder, getFile().getName());
        if (!file.exists()) return;

        try {
            fromTag(NbtIo.read(file));
            refreshFromDisk();
        } catch (IOException e) {
            MeteorClient.LOG.error("Failed to load scripts from profile folder {}", folder, e);
        }
    }

    @Override
    public NbtCompound toTag() {
        NbtCompound tag = new NbtCompound();

        NbtList list = new NbtList();
        for (Map.Entry<String, Boolean> entry : imported.entrySet()) {
            NbtCompound script = new NbtCompound();
            script.putString("file", entry.getKey() + ".mcs");
            script.putBoolean("enabled", entry.getValue());
            list.add(script);
        }
        tag.put("scripts", list);

        NbtList tags = new NbtList();
        for (Map.Entry<String, NbtCompound> entry : savedTags.entrySet()) {
            if (entry.getValue() == null) continue;
            NbtCompound t = new NbtCompound();
            t.putString("file", entry.getKey() + ".mcs");
            t.put("tag", entry.getValue());
            tags.add(t);
        }
        tag.put("tags", tags);

        return tag;
    }

    @Override
    public ScriptManager fromTag(NbtCompound tag) {
        imported.clear();
        savedTags.clear();

        NbtList scripts = tag.getList("scripts", 10);
        for (NbtElement e : scripts) {
            if (!(e instanceof NbtCompound c)) continue;
            String fileName = c.getString("file");
            String id = stripSuffix(fileName);
            if (id.isEmpty()) continue;
            imported.put(id, c.getBoolean("enabled"));
        }

        NbtList tags = tag.getList("tags", 10);
        for (NbtElement e : tags) {
            if (!(e instanceof NbtCompound c)) continue;
            String id = stripSuffix(c.getString("file"));
            NbtCompound moduleTag = c.getCompound("tag");
            if (!id.isEmpty() && !moduleTag.isEmpty()) savedTags.put(id, moduleTag);
        }

        return this;
    }

    private void loadOwnState() {
        File file = getFile();
        if (file == null || !file.exists()) return;

        try {
            fromTag(NbtIo.read(file));
        } catch (Exception e) {
            MeteorClient.LOG.error("Failed to read scripts.nbt", e);
        }
    }

    // ------------------------------------------------------------------
    // Paths / scanning
    // ------------------------------------------------------------------

    public File getScriptsDir() {
        if (scriptsDir == null) scriptsDir = resolveScriptsDir();
        return scriptsDir;
    }

    private static File resolveScriptsDir() {
        File gameDir = FabricLoader.getInstance().getGameDir().toFile();
        String version = FabricLoader.getInstance().getModContainer("minecraft")
            .map(c -> c.getMetadata().getVersion().getFriendlyString())
            .orElse("1.20.1");

        File versionDir = new File(new File(gameDir, "versions"), version);
        File versionScripts = new File(new File(versionDir, "meteor-client"), "scripts");
        File plainScripts = new File(MeteorClient.FOLDER, "scripts");

        // Requested layout: <game dir>/versions/<version>/meteor-client/scripts.
        // When a launcher runs with version isolation the game dir already is versions/<version>,
        // in which case MeteorClient.FOLDER/scripts resolves to the same place.
        if (versionScripts.isDirectory()) return versionScripts;
        if (plainScripts.isDirectory()) return plainScripts;
        return versionDir.isDirectory() ? versionScripts : plainScripts;
    }

    private void installBundledScripts() {
        for (String name : BUNDLED_SCRIPTS) installBundled(name);
        for (String name : BUNDLED_LIBS) installBundled(name);
    }

    private void installBundled(String name) {
        ClassLoader cl = ScriptManager.class.getClassLoader();
        File target = new File(scriptsDir, name);
        if (target.exists()) return;

        try (InputStream in = cl.getResourceAsStream("assets/meteor-client/scripts/" + name)) {
            if (in == null) return;
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            Files.write(target.toPath(), in.readAllBytes());
        } catch (IOException e) {
            MeteorClient.LOG.warn("Failed to install bundled script {}", name, e);
        }
    }

    private static String stripSuffix(String fileName) {
        if (fileName == null) return "";
        return fileName.endsWith(".mcs") ? fileName.substring(0, fileName.length() - 4) : fileName;
    }

    private List<File> listScriptFiles() {
        List<File> result = new ArrayList<>();
        File dir = getScriptsDir();
        if (!dir.isDirectory()) return result;

        try (Stream<Path> stream = Files.list(dir.toPath())) {
            stream.filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().endsWith(".mcs"))
                .forEach(p -> result.add(p.toFile()));
        } catch (IOException e) {
            MeteorClient.LOG.error("Failed to list scripts folder {}", dir, e);
        }

        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    private ScriptDefinition parseDefinition(File file) {
        String id = stripSuffix(file.getName());
        ScriptDefinition def = new ScriptDefinition(file, id);

        try {
            ScriptImports.Result imported = ScriptImports.expand(file, getScriptsDir());
            ScriptProgram program;
            try {
                program = ScriptParser.parse(imported.source, file.getName());
            } catch (ScriptParseException e) {
                throw imported.lineMap.remap(e);
            }
            ScriptParams.validateProgram(program);
            def.program = program;
            def.importLineMap = imported.lineMap.hasImports() ? imported.lineMap : null;
        } catch (ScriptParseException e) {
            def.error = e.getMessage();
        } catch (IllegalArgumentException e) {
            def.error = e.getMessage();
        } catch (IOException e) {
            def.error = "Cannot read file: " + e.getMessage();
        } catch (Throwable t) {
            def.error = "Failed to parse: " + t;
            MeteorClient.LOG.error("Failed to parse script {}", file.getName(), t);
        }

        return def;
    }

    /**
     * Rescans the scripts folder.
     *
     * @param preserveModules when true, existing modules are left untouched (used at init and for
     *                        light rescans). When false, callers must have already stopped modules.
     */
    private void scanFiles(boolean preserveModules) {
        Map<String, ScriptDefinition> previous = new HashMap<>(definitions);
        definitions.clear();

        for (File file : listScriptFiles()) {
            ScriptDefinition def = parseDefinition(file);
            ScriptDefinition old = previous.get(def.id);
            if (old != null) {
                def.imported = old.imported;
                def.enabled = old.enabled;
                def.module = preserveModules ? old.module : null;
            }
            definitions.put(def.id, def);
        }

        // Keep placeholders for imported scripts whose file is gone.
        for (String id : imported.keySet()) {
            if (definitions.containsKey(id)) continue;
            File missing = new File(getScriptsDir(), id + ".mcs");
            ScriptDefinition def = new ScriptDefinition(missing, id);
            def.error = "File not found: " + missing.getName();
            def.imported = true;
            def.enabled = Boolean.TRUE.equals(imported.get(id));
            def.module = preserveModules && previous.get(id) != null ? previous.get(id).module : null;
            definitions.put(id, def);
        }

        // Keep unimported missing placeholders out.
        definitions.entrySet().removeIf(e -> !e.getValue().file.isFile() && !imported.containsKey(e.getKey()));

        for (ScriptDefinition def : definitions.values()) {
            def.imported = imported.containsKey(def.id);
            def.enabled = Boolean.TRUE.equals(imported.get(def.id));
        }
    }

    // ------------------------------------------------------------------
    // Module lifecycle
    // ------------------------------------------------------------------

    private void registerModule(ScriptDefinition def, NbtCompound tag) {
        if (def == null || !def.isValid()) return;
        if (def.module != null) return;

        ScriptModule module = new ScriptModule(def);
        Modules.get().add(module);
        def.module = module;
        def.imported = true;
        def.enabled = true;

        if (tag != null) {
            try {
                module.fromTag(tag);
            } catch (Exception e) {
                MeteorClient.LOG.error("Failed to restore settings for script {}", def.id, e);
            }
        }
    }

    private void unregisterModule(ScriptDefinition def, boolean saveTag) {
        if (def == null || def.module == null) return;

        ScriptModule module = def.module;
        def.module = null;

        if (saveTag) {
            try {
                NbtCompound tag = module.toTag();
                if (tag != null) {
                    // Disabling is not the same as activating: re-enabling the script should restore
                    // its parameters and bindings, but not restart an active script on its own.
                    tag.putBoolean("active", false);
                    savedTags.put(def.id, tag);
                }
            } catch (Exception e) {
                MeteorClient.LOG.error("Failed to save state for script {}", def.id, e);
            }
        }

        Modules.get().remove(module);
    }

    private void stopAllModules() {
        for (ScriptDefinition def : definitions.values()) {
            if (def.module != null) {
                unregisterModule(def, false);
            }
        }
    }

    // ------------------------------------------------------------------
    // Public operations (client thread)
    // ------------------------------------------------------------------

    public List<ScriptDefinition> getImported() {
        List<ScriptDefinition> list = new ArrayList<>();
        for (String id : imported.keySet()) {
            ScriptDefinition def = definitions.get(id);
            if (def != null) list.add(def);
        }
        return list;
    }

    public List<ScriptDefinition> getAvailable() {
        List<ScriptDefinition> list = new ArrayList<>();
        for (ScriptDefinition def : definitions.values()) {
            if (!imported.containsKey(def.id)) list.add(def);
        }
        list.sort((a, b) -> a.fileName.compareToIgnoreCase(b.fileName));
        return list;
    }

    public ScriptDefinition getDefinition(String id) {
        return definitions.get(id);
    }

    public Collection<ScriptDefinition> getAllDefinitions() {
        return Collections.unmodifiableCollection(definitions.values());
    }

    /**
     * Imports (and enables) a script. If the script has errors, it is not imported and the returned
     * definition carries the error message.
     */
    public ScriptDefinition importScript(String fileName) {
        String id = stripSuffix(fileName);
        if (id.isEmpty()) return null;

        File file = new File(getScriptsDir(), fileName);
        ScriptDefinition def = definitions.get(id);
        if (def == null || !def.file.equals(file)) {
            def = parseDefinition(file);
            definitions.put(id, def);
        }

        if (!def.isValid()) return def;

        if (imported.containsKey(id)) {
            if (!Boolean.TRUE.equals(imported.get(id))) enableScript(id);
            return def;
        }

        imported.put(id, true);
        def.imported = true;
        def.enabled = true;

        NbtCompound tag = savedTags.remove(id);
        registerModule(def, tag);
        save();

        return def;
    }

    /** Disables an imported script: its module is deactivated and removed from the Scripts category. */
    public boolean disableScript(String id) {
        ScriptDefinition def = definitions.get(id);
        if (def == null || !imported.containsKey(id)) return false;

        unregisterModule(def, true);
        imported.put(id, false);
        def.enabled = false;

        save();
        return true;
    }

    /** Re-enables an imported script, restoring its previous module settings. */
    public boolean enableScript(String id) {
        ScriptDefinition def = definitions.get(id);
        if (def == null || !imported.containsKey(id)) return false;
        if (def.module != null) return true;
        if (!def.isValid()) return false;

        imported.put(id, true);
        def.enabled = true;

        NbtCompound tag = savedTags.remove(id);
        registerModule(def, tag);
        save();

        return true;
    }

    /** Removes a script's import record and module without deleting the file. */
    public boolean removeScript(String id) {
        ScriptDefinition def = definitions.get(id);
        if (def == null || !imported.containsKey(id)) return false;

        unregisterModule(def, false);
        imported.remove(id);
        savedTags.remove(id);
        def.imported = false;
        def.enabled = false;

        save();
        return true;
    }

    /** Reloads the scripts folder from disk, preserving imported scripts and their settings. */
    public void refresh() {
        refreshFromDisk();
        save();
    }

    private void refreshFromDisk() {
        // Snapshot settings of current modules, then stop and unregister them.
        Map<String, NbtCompound> liveTags = new HashMap<>();
        for (ScriptDefinition def : definitions.values()) {
            if (def.module != null) {
                try {
                    NbtCompound tag = def.module.toTag();
                    if (tag != null) liveTags.put(def.id, tag);
                } catch (Exception e) {
                    MeteorClient.LOG.error("Failed to snapshot script module {}", def.id, e);
                }
            }
        }
        stopAllModules();

        // Rescan files (imported flags come from the imported map).
        scanFiles(false);

        // Recreate modules for imported + enabled scripts.
        for (String id : new ArrayList<>(imported.keySet())) {
            ScriptDefinition def = definitions.get(id);
            if (def == null) continue;
            def.imported = true;
            boolean enabled = Boolean.TRUE.equals(imported.get(id));
            def.enabled = enabled;

            if (!enabled) continue;

            if (!def.isValid()) {
                // Keep settings around so they can be restored once the script is fixed.
                NbtCompound tag = liveTags.get(id);
                if (tag == null) tag = savedTags.get(id);
                if (tag != null) savedTags.put(id, tag);
                continue;
            }

            NbtCompound tag = liveTags.get(id);
            if (tag == null) tag = savedTags.remove(id);
            else savedTags.remove(id);
            registerModule(def, tag);
        }

    }

    // ------------------------------------------------------------------
    // Queries / lookup
    // ------------------------------------------------------------------

    public ScriptModule getModule(String id) {
        ScriptDefinition def = definitions.get(id);
        return def == null ? null : def.module;
    }

    public Module findModule(String query) {
        if (query == null) return null;
        String q = query.trim();
        if (q.isEmpty()) return null;

        // Direct script id / file name
        String id = q.endsWith(".mcs") ? stripSuffix(q) : q;
        ScriptDefinition def = definitions.get(id);
        if (def != null && def.module != null) return def.module;

        // Module name (e.g. script:foo or auto-eat)
        Module byName = Modules.get().get(q);
        if (byName != null) return byName;

        // Script title / module title, case-insensitive
        for (ScriptDefinition d : definitions.values()) {
            if (d.module != null && (d.displayTitle().equalsIgnoreCase(q) || d.fileName.equalsIgnoreCase(q))) return d.module;
        }
        for (Module module : Modules.get().getAll()) {
            if (module.title.equalsIgnoreCase(q)) {
                if (module instanceof ScriptModule sm) return sm;
            }
        }

        return null;
    }

    public List<Module> findModules(String query) {
        // Exact match preferred, otherwise list every module whose name or title contains the query.
        List<Module> result = new ArrayList<>();
        if (query == null) return result;
        String q = query.trim().toLowerCase();

        Module exact = findModule(query);
        if (exact != null) {
            result.add(exact);
            return result;
        }

        for (Module module : Modules.get().getAll()) {
            if (module.name.toLowerCase().contains(q) || module.title.toLowerCase().contains(q)) result.add(module);
        }
        return result;
    }

    public long getClientTicks() {
        return clientTicks;
    }

    /** Estimated client tick rate over the last ~5 seconds. */
    public double getClientTps() {
        return clientTps;
    }

    void registerRuntime(ScriptRuntime runtime) {
        synchronized (runtimes) {
            runtimes.add(runtime);
        }
    }

    void unregisterRuntime(ScriptRuntime runtime) {
        synchronized (runtimes) {
            runtimes.remove(runtime);
        }
    }

    // ------------------------------------------------------------------
    // Events
    // ------------------------------------------------------------------

    @EventHandler
    private void onTick(TickEvent.Post event) {
        clientTicks++;
        trackTps(java.lang.System.nanoTime());

        // Scripts obey Baritone: when Baritone is paused (by #pause, #p, #paws, chat control or
        // another module pausing Baritone), all script threads freeze and their timeouts stop
        // advancing; they resume when Baritone resumes. This is polled every tick so any route
        // into Baritone's pause state is honored.
        syncBaritonePause();

        // Tick tasks (batch mining / fast Air-Jump) must run even if no runtime remains, so a
        // cancelled task can clean up its block breaking / velocity.
        ScriptClientTasks.tick();

        List<ScriptRuntime> snapshot;
        synchronized (runtimes) {
            if (runtimes.isEmpty()) return;
            snapshot = new ArrayList<>(runtimes);
        }

        for (ScriptRuntime runtime : snapshot) {
            if (runtime.isPaused() != scriptsPaused) runtime.setPaused(scriptsPaused);
            runtime.onClientTick();
        }

        if (mc.player != null && mc.player.isDead()) {
            for (ScriptRuntime runtime : snapshot) {
                if (!runtime.isFinished()) runtime.abort("Player died.");
            }
        }
    }

    private void syncBaritonePause() {
        boolean paused = ScriptBaritoneControl.isBaritonePaused();
        if (paused == scriptsPaused) return;

        scriptsPaused = paused;
        List<ScriptRuntime> snapshot;
        synchronized (runtimes) {
            snapshot = new ArrayList<>(runtimes);
        }
        for (ScriptRuntime runtime : snapshot) runtime.setPaused(paused);

        if (!snapshot.isEmpty()) {
            MeteorClient.LOG.info("Baritone {}: {} running script(s) {}.", paused ? "paused" : "resumed", snapshot.size(), paused ? "paused" : "resumed");
            ChatUtils.info("Scripts %s (Baritone %s).", paused ? "paused" : "resumed", paused ? "paused" : "resumed");
        }
    }

    /**
     * True when at least one active/running script has its own {@code debug} parameter enabled.
     * Used to gate verbose host-side task logs (AirJump pickup, movement diagnostics, ...) so a
     * normal run with debug off does not flood the client log.
     */
    public boolean isDebugLoggingEnabled() {
        for (ScriptDefinition def : definitions.values()) {
            ScriptModule module = def.module;
            if (module != null && module.isActiveRaw() && module.isDebugEnabled()) return true;
        }
        synchronized (runtimes) {
            for (ScriptRuntime runtime : runtimes) {
                if (runtime.isDebugEnabled()) return true;
            }
        }
        return false;
    }

    /** True when at least one script module is currently active (running, paused or not). */
    public boolean hasRunningScripts() {
        for (ScriptDefinition def : definitions.values()) {
            ScriptModule module = def.module;
            if (module != null && module.isActiveRaw()) return true;
        }
        return false;
    }

    /** Stops every running script (used by Baritone's #stop / #cancel chat commands). */
    public void stopAllForBaritone(String command) {
        List<ScriptDefinition> defs = new ArrayList<>(definitions.values());
        int count = 0;
        for (ScriptDefinition def : defs) {
            ScriptModule module = def.module;
            if (module != null && module.isActiveRaw()) {
                try {
                    module.toggle();
                    count++;
                } catch (Throwable t) {
                    MeteorClient.LOG.warn("Failed to stop script {} for Baritone #{}", def.id, command, t);
                }
            }
        }
        if (count > 0) {
            MeteorClient.LOG.info("Baritone #{}: stopped {} running script(s).", command, count);
            ChatUtils.info("Stopped %d running script(s) (Baritone #%s).", count, command);
        } else {
            MeteorClient.LOG.info("Baritone #{}: no running scripts.", command);
        }
    }

    private void trackTps(long now) {
        tickSamples[tickSampleIndex] = now;
        tickSampleIndex = (tickSampleIndex + 1) % tickSamples.length;
        if (tickSampleCount < tickSamples.length) tickSampleCount++;

        if (tickSampleCount >= 20) {
            long oldest = tickSamples[tickSampleCount == tickSamples.length ? tickSampleIndex : 0];
            double seconds = (now - oldest) / 1_000_000_000.0;
            if (seconds > 0.05) {
                double sample = (tickSampleCount - 1) / seconds;
                if (sample > 20.0) sample = 20.0;
                clientTps = clientTps * 0.7 + sample * 0.3;
            }
        }
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        ScriptClientTasks.clear();
        ScriptSpeedControl.clear();
        scriptsPaused = false;
        ModuleBorrow.detachAll();
    }
}
