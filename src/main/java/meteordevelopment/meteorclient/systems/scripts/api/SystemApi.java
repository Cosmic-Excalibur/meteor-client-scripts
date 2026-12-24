/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptCancelledException;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/** System-level namespaces: {@code os}, {@code http}, {@code json}, {@code items}. */
public final class SystemApi {
    private final ScriptApi api;

    public SystemApi(ScriptApi api) {
        this.api = api;
    }

    // ------------------------------------------------------------------
    // Paths
    // ------------------------------------------------------------------

    private static Path resolvePath(String raw) {
        Path p = Paths.get(raw);
        if (!p.isAbsolute()) {
            p = FabricLoader.getInstance().getGameDir().resolve(p);
        }
        return p.normalize();
    }

    private static Path gameDir() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
    }

    // ------------------------------------------------------------------
    // os namespace
    // ------------------------------------------------------------------

    private Object osMember(String name, List<Object> args) {
        return switch (name) {
            case "time", "now" -> System.currentTimeMillis();
            case "timeNanos" -> System.nanoTime();
            case "sleep" -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("os.sleep(milliseconds) expects milliseconds");
                api.runtime().sleepMillis(ScriptValues.toLong(args.get(0), "os.sleep(ms)"));
                yield null;
            }
            case "env", "getenv" -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("os.env(name) expects a variable name");
                yield System.getenv(String.valueOf(args.get(0)));
            }
            case "cwd", "gameDir" -> gameDir().toString();
            case "home" -> System.getProperty("user.home");
            case "platform", "osName" -> System.getProperty("os.name");
            case "exists" -> {
                req(args, 1, "os.exists(path)");
                yield Files.exists(resolvePath(String.valueOf(args.get(0))));
            }
            case "isFile" -> {
                req(args, 1, "os.isFile(path)");
                yield Files.isRegularFile(resolvePath(String.valueOf(args.get(0))));
            }
            case "isDir" -> {
                req(args, 1, "os.isDir(path)");
                yield Files.isDirectory(resolvePath(String.valueOf(args.get(0))));
            }
            case "readFile" -> {
                req(args, 1, "os.readFile(path)");
                try {
                    yield Files.readString(resolvePath(String.valueOf(args.get(0))), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.readFile failed: " + e.getMessage());
                }
            }
            case "writeFile" -> {
                req(args, 2, "os.writeFile(path, text)");
                try {
                    Path p = resolvePath(String.valueOf(args.get(0)));
                    if (p.getParent() != null) Files.createDirectories(p.getParent());
                    Files.writeString(p, ScriptValues.toStr(args.get(1)), StandardCharsets.UTF_8);
                    yield true;
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.writeFile failed: " + e.getMessage());
                }
            }
            case "appendFile" -> {
                req(args, 2, "os.appendFile(path, text)");
                try {
                    Path p = resolvePath(String.valueOf(args.get(0)));
                    if (p.getParent() != null) Files.createDirectories(p.getParent());
                    Files.writeString(p, ScriptValues.toStr(args.get(1)), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                    yield true;
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.appendFile failed: " + e.getMessage());
                }
            }
            case "mkdirs" -> {
                req(args, 1, "os.mkdirs(path)");
                try {
                    Files.createDirectories(resolvePath(String.valueOf(args.get(0))));
                    yield true;
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.mkdirs failed: " + e.getMessage());
                }
            }
            case "delete", "remove" -> {
                req(args, 1, "os.delete(path)");
                try {
                    yield Files.deleteIfExists(resolvePath(String.valueOf(args.get(0))));
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.delete failed: " + e.getMessage());
                }
            }
            case "listDir" -> {
                req(args, 1, "os.listDir(path)");
                Path p = resolvePath(String.valueOf(args.get(0)));
                if (!Files.isDirectory(p)) throw new ScriptRuntimeError("os.listDir: not a directory: " + p);
                try (var stream = Files.list(p)) {
                    List<Object> names = new ArrayList<>();
                    stream.forEach(child -> names.add(child.getFileName().toString()));
                    names.sort((a, b) -> String.valueOf(a).compareToIgnoreCase(String.valueOf(b)));
                    yield names;
                } catch (IOException e) {
                    throw new ScriptRuntimeError("os.listDir failed: " + e.getMessage());
                }
            }
            case "exec", "shell" -> {
                req(args, 1, "os.exec(command, timeoutMs?)");
                long timeout = args.size() > 1 ? ScriptValues.toLong(args.get(1), "timeoutMs") : 30_000L;
                yield exec(String.valueOf(args.get(0)), timeout);
            }
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on os (available: time(), timeNanos(), sleep(), env(), cwd(), gameDir(), home(), platform(), exists(), isFile(), isDir(), readFile(), writeFile(), appendFile(), mkdirs(), delete(), listDir(), exec())");
        };
    }

    private Map<String, Object> exec(String command, long timeoutMs) {
        api.runtime().checkCancelled();
        Process process;
        try {
            process = new ProcessBuilder("/bin/sh", "-c", command)
                .directory(gameDir().toFile())
                .redirectErrorStream(false)
                .start();
        } catch (IOException e) {
            throw new ScriptRuntimeError("os.exec failed to start: " + e.getMessage());
        }

        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        Thread outThread = drain(process.getInputStream(), stdout);
        Thread errThread = drain(process.getErrorStream(), stderr);

        boolean timedOut = false;
        try {
            long deadline = System.nanoTime() + Math.max(1, timeoutMs) * 1_000_000L;
            while (true) {
                api.runtime().checkCancelled();
                if (process.waitFor(50, TimeUnit.MILLISECONDS)) break;
                if (System.nanoTime() >= deadline) {
                    timedOut = true;
                    process.destroyForcibly();
                    break;
                }
            }
            process.waitFor(2, TimeUnit.SECONDS);
            outThread.join(1000);
            errThread.join(1000);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            if (api.runtime().isCancelled()) throw new ScriptCancelledException();
            throw new ScriptRuntimeError("os.exec interrupted");
        } catch (ScriptCancelledException e) {
            process.destroyForcibly();
            throw e;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("exitCode", (long) (timedOut ? -1 : process.exitValue()));
        result.put("stdout", stripBom(stdout.toString(StandardCharsets.UTF_8)));
        result.put("stderr", stripBom(stderr.toString(StandardCharsets.UTF_8)));
        result.put("timedOut", timedOut);
        return result;
    }

    private static String stripBom(String s) {
        return s != null && s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    private static Thread drain(InputStream in, ByteArrayOutputStream out) {
        Thread t = new Thread(() -> {
            try (in) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            } catch (IOException ignored) {
            }
        }, "Meteor-Script-ProcessDrain");
        t.setDaemon(true);
        t.start();
        return t;
    }

    // ------------------------------------------------------------------
    // http namespace
    // ------------------------------------------------------------------

    private Object httpGet(List<Object> args) {
        req(args, 1, "http.get(url, opts?)");
        Map<String, Object> opts = args.size() > 1 ? ScriptValues.toMap(args.get(1), "http.get(opts)") : Map.of();
        return httpRequest("GET", String.valueOf(args.get(0)), null, opts);
    }

    private Object httpPost(List<Object> args) {
        req(args, 1, "http.post(url, body?, opts?)");
        Object body = args.size() > 1 ? args.get(1) : null;
        Map<String, Object> opts = args.size() > 2 ? ScriptValues.toMap(args.get(2), "http.post(opts)") : Map.of();
        return httpRequest("POST", String.valueOf(args.get(0)), body, opts);
    }

    private Object httpRequestApi(List<Object> args) {
        req(args, 2, "http.request(method, url, body?, opts?)");
        String method = String.valueOf(args.get(0)).toUpperCase();
        String url = String.valueOf(args.get(1));
        Object body = null;
        Map<String, Object> opts = Map.of();
        if (args.size() >= 3) {
            Object third = args.get(2);
            if (third instanceof Map<?, ?>) {
                opts = ScriptValues.toMap(third, "http.request(opts)");
                if (opts.containsKey("body")) body = opts.get("body");
            } else {
                body = third;
                if (args.size() >= 4) opts = ScriptValues.toMap(args.get(3), "http.request(opts)");
            }
        }
        return httpRequest(method, url, body, opts);
    }

    private HttpResponseValue httpRequest(String method, String url, Object body, Map<String, Object> opts) {
        api.runtime().checkCancelled();

        long timeoutMs = opts.get("timeoutMs") instanceof Number n ? n.longValue() : 15000L;
        timeoutMs = Math.max(100, Math.min(timeoutMs, 600_000));

        Map<String, String> headerMap = new LinkedHashMap<>();
        if (opts.get("headers") instanceof Map<?, ?> hm) {
            for (Map.Entry<?, ?> e : hm.entrySet()) headerMap.put(String.valueOf(e.getKey()), ScriptValues.toStr(e.getValue()));
        }

        String contentType = null;
        if (opts.get("contentType") != null) contentType = ScriptValues.toStr(opts.get("contentType"));

        String requestBody = null;
        if (opts.containsKey("body") && body == null) body = opts.get("body");
        if (body != null) {
            if (body instanceof Map<?, ?> || body instanceof List<?>) {
                requestBody = jsonStringify(body, false);
                if (contentType == null) contentType = "application/json";
            } else {
                requestBody = ScriptValues.toStr(body);
            }
        }

        HttpClient.Builder clientBuilder = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(Math.min(timeoutMs, 30_000)))
            .followRedirects(HttpClient.Redirect.NORMAL);
        if (opts.get("proxy") instanceof String proxyStr && !proxyStr.isBlank()) {
            try {
                URI proxyUri = URI.create(proxyStr.contains("://") ? proxyStr : "http://" + proxyStr);
                int port = proxyUri.getPort() > 0 ? proxyUri.getPort() : 8080;
                clientBuilder.proxy(ProxySelector.of(new InetSocketAddress(proxyUri.getHost(), port)));
            } catch (Exception e) {
                throw new ScriptRuntimeError("Invalid proxy '" + proxyStr + "': " + e.getMessage());
            }
        }
        HttpClient client = clientBuilder.build();

        HttpRequest.Builder reqBuilder;
        try {
            reqBuilder = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofMillis(timeoutMs));
        } catch (Exception e) {
            throw new ScriptRuntimeError("Invalid URL '" + url + "': " + e.getMessage());
        }

        for (Map.Entry<String, String> e : headerMap.entrySet()) {
            try {
                reqBuilder.header(e.getKey(), e.getValue());
            } catch (IllegalArgumentException ignored) {
                // Restricted header (Host/Content-Length etc.); let the HTTP client set it.
            }
        }
        if (contentType != null) reqBuilder.header("Content-Type", contentType);
        if (opts.get("userAgent") instanceof String ua) reqBuilder.header("User-Agent", ua);
        else reqBuilder.header("User-Agent", "MeteorScripts/1.0");

        HttpRequest.BodyPublisher publisher = requestBody == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8);
        reqBuilder.method(method, publisher);

        HttpRequest request = reqBuilder.build();
        CompletableFuture<HttpResponse<String>> future = client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        long deadline = System.nanoTime() + (timeoutMs + 2000) * 1_000_000L;
        try {
            while (true) {
                api.runtime().checkCancelled();
                try {
                    HttpResponse<String> response = future.get(50, TimeUnit.MILLISECONDS);
                    Map<String, String> respHeaders = new LinkedHashMap<>();
                    response.headers().map().forEach((k, v) -> respHeaders.put(k, v.isEmpty() ? "" : v.get(0)));
                    return new HttpResponseValue(response.statusCode(), response.body(), respHeaders);
                } catch (TimeoutException ignored) {
                    if (System.nanoTime() >= deadline) {
                        future.cancel(true);
                        throw new ScriptRuntimeError("HTTP " + method + " " + url + " timed out after " + timeoutMs + " ms");
                    }
                }
            }
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            if (api.runtime().isCancelled()) throw new ScriptCancelledException();
            throw new ScriptRuntimeError("HTTP request interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new ScriptRuntimeError("HTTP " + method + " " + url + " failed: " + cause);
        } catch (ScriptCancelledException e) {
            future.cancel(true);
            throw e;
        }
    }

    // ------------------------------------------------------------------
    // json namespace
    // ------------------------------------------------------------------

    public static Object parseJson(String text) {
        JsonElement element = JsonParser.parseString(text);
        return jsonToValue(element);
    }

    private static Object jsonToValue(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (element.isJsonObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : element.getAsJsonObject().entrySet()) map.put(e.getKey(), jsonToValue(e.getValue()));
            return map;
        }
        if (element.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement e : element.getAsJsonArray()) list.add(jsonToValue(e));
            return list;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isString()) return primitive.getAsString();
        if (primitive.isNumber()) {
            try {
                String raw = primitive.getAsString();
                if (raw.matches("-?\\d+")) return Long.parseLong(raw);
            } catch (Exception ignored) {
            }
            return primitive.getAsDouble();
        }
        return primitive.getAsString();
    }

    private static Object normalizeForJson(Object value) {
        if (value == null) return JsonNull.INSTANCE;
        if (value instanceof Boolean || value instanceof Number || value instanceof String) return value;
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object o : list) out.add(normalizeForJson(o));
            return out;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) out.put(String.valueOf(e.getKey()), normalizeForJson(e.getValue()));
            return out;
        }
        if (value instanceof ScriptHostValue host) return host.scriptDisplay();
        return String.valueOf(value);
    }

    public static String jsonStringify(Object value, boolean pretty) {
        Gson gson = pretty ? new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create() : new GsonBuilder().disableHtmlEscaping().create();
        return gson.toJson(normalizeForJson(value));
    }

    // ------------------------------------------------------------------
    // items namespace
    // ------------------------------------------------------------------

    private Object itemsMember(String name, List<Object> args) {
        return switch (name) {
            case "exists" -> {
                req(args, 1, "items.exists(id)");
                String raw = String.valueOf(args.get(0));
                var id = ScriptValues.identifier(raw);
                yield id != null && Registries.ITEM.containsId(id);
            }
            case "id", "normalize" -> {
                req(args, 1, "items.id(id)");
                yield ScriptValues.normalizeId(String.valueOf(args.get(0)));
            }
            case "name" -> {
                req(args, 1, "items.name(id)");
                Item item = ScriptValues.parseItem(String.valueOf(args.get(0)), "items.name");
                yield new ItemStack(item).getName().getString();
            }
            case "maxCount" -> {
                req(args, 1, "items.maxCount(id)");
                Item item = ScriptValues.parseItem(String.valueOf(args.get(0)), "items.maxCount");
                yield (long) item.getMaxCount();
            }
            case "maxDurability" -> {
                req(args, 1, "items.maxDurability(id)");
                Item item = ScriptValues.parseItem(String.valueOf(args.get(0)), "items.maxDurability");
                yield (long) item.getMaxDamage();
            }
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on items (available: exists(), id(), name(), maxCount(), maxDurability())");
        };
    }

    private static void req(List<Object> args, int min, String usage) {
        if (args.size() < min) throw new ScriptRuntimeError("Expected arguments: " + usage);
    }

    // ------------------------------------------------------------------
    // Namespace host values
    // ------------------------------------------------------------------

    public ScriptHostValue os() {
        return new Namespace("os", this::osMember);
    }

    public ScriptHostValue items() {
        return new Namespace("items", this::itemsMember);
    }

    public ScriptHostValue http() {
        return new Namespace("http", (name, args) -> switch (name) {
            case "get" -> httpGet(args);
            case "post" -> httpPost(args);
            case "request" -> httpRequestApi(args);
            case "download" -> {
                req(args, 2, "http.download(url, path, opts?)");
                Map<String, Object> opts = args.size() > 2 ? ScriptValues.toMap(args.get(2), "http.download(opts)") : Map.of();
                HttpResponseValue response = httpRequest("GET", String.valueOf(args.get(0)), null, opts);
                if (!Boolean.TRUE.equals(response.getMember("ok", null))) throw new ScriptRuntimeError("http.download failed with HTTP status " + response.getMember("status", null));
                try {
                    Path p = resolvePath(String.valueOf(args.get(1)));
                    if (p.getParent() != null) Files.createDirectories(p.getParent());
                    Files.writeString(p, String.valueOf(response.getMember("body", null)), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new ScriptRuntimeError("http.download could not write file: " + e.getMessage());
                }
                yield true;
            }
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on http (available: get(), post(), request(), download())");
        });
    }

    public ScriptHostValue json() {
        return new Namespace("json", (name, args) -> switch (name) {
            case "parse" -> {
                req(args, 1, "json.parse(text)");
                if (!(args.get(0) instanceof String s)) throw new ScriptRuntimeError("json.parse: expected a string");
                try {
                    yield parseJson(s);
                } catch (Exception e) {
                    throw new ScriptRuntimeError("json.parse failed: " + e.getMessage());
                }
            }
            case "stringify" -> {
                req(args, 1, "json.stringify(value, pretty?)");
                boolean pretty = args.size() > 1 && ScriptValues.truthy(args.get(1));
                yield jsonStringify(args.get(0), pretty);
            }
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on json (available: parse(), stringify())");
        });
    }

    @FunctionalInterface
    private interface MemberHandler {
        Object get(String name, List<Object> args);
    }

    private static final class Namespace implements ScriptHostValue {
        private final String name;
        private final MemberHandler handler;

        Namespace(String name, MemberHandler handler) {
            this.name = name;
            this.handler = handler;
        }

        @Override
        public Object getMember(String member, ScriptContext ctx) {
            return (ScriptNativeFunction) (args, c) -> handler.get(member, args);
        }

        @Override
        public String scriptType() {
            return name;
        }

        @Override
        public String scriptDisplay() {
            return name;
        }
    }
}
