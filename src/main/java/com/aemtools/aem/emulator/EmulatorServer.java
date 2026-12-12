package com.aemtools.aem.emulator;

import com.aemtools.aem.api.GuidesApi;
import com.aemtools.aem.api.ScreensApi;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

/** Loopback HTTP service that emulates a subset of AEM content APIs. */
public final class EmulatorServer implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(EmulatorServer.class);
    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private static final Pattern SLING_JSON = Pattern.compile("(.+?)(?:\\.(-?\\d+|infinity))?\\.json");

    private final ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final ContentStore store;
    private final HttpServer http;
    private final ExecutorService executor;
    private final FileChannel stateLock;

    public EmulatorServer(int port, Path stateDirectory, Path seed) throws IOException {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }
        Path directory = stateDirectory == null ? null : Files.createDirectories(stateDirectory).toRealPath();
        stateLock = directory == null ? null : lock(directory);
        try {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        } catch (IOException | RuntimeException e) {
            releaseLockAfterFailure(e);
            throw e;
        }
        try {
            store = new ContentStore(mapper, directory == null ? null : directory.resolve("state.json"), seed);
        } catch (IOException | RuntimeException e) {
            http.stop(0);
            releaseLockAfterFailure(e);
            throw e;
        }
        executor = Executors.newVirtualThreadPerTaskExecutor();
        http.setExecutor(executor);
        http.createContext("/", this::handle);
        http.start();
    }

    private static FileChannel lock(Path directory) throws IOException {
        FileChannel channel = FileChannel.open(directory.resolve(".lock"), CREATE, WRITE);
        try {
            if (channel.tryLock() != null) {
                return channel;
            }
        } catch (OverlappingFileLockException e) {
            // The directory is already open by another emulator in this JVM.
        } catch (IOException | RuntimeException e) {
            try {
                channel.close();
            } catch (IOException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
        channel.close();
        throw new IOException("State directory is already in use: " + directory);
    }

    private void releaseLockAfterFailure(Exception failure) {
        if (stateLock != null) {
            try {
                stateLock.close();
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + http.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Response response;
            try {
                checkOrigin(exchange);
                response = route(exchange);
            } catch (RequestException e) {
                response = error(e.status(), e.getMessage());
            } catch (JsonProcessingException | IllegalArgumentException e) {
                response = error(400, "Malformed JSON or URL encoding");
            } catch (IOException | RuntimeException e) {
                logger.error("Emulator request failed", e);
                response = error(500, "Emulator could not complete the request");
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            byte[] body = response.body() == null ? null : mapper.writeValueAsBytes(response.body());
            exchange.sendResponseHeaders(response.status(), body == null ? -1 : body.length);
            if (body != null) {
                exchange.getResponseBody().write(body);
            }
        }
    }

    private void checkOrigin(HttpExchange exchange) {
        int port = http.getAddress().getPort();
        String host = exchange.getRequestHeaders().getFirst("Host");
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (!(("127.0.0.1:" + port).equals(host) || ("localhost:" + port).equalsIgnoreCase(host))
            || (origin != null && !("http://" + host).equalsIgnoreCase(origin))) {
            throw new RequestException(403, "Emulator accepts local requests only");
        }
        if ("cross-site".equalsIgnoreCase(exchange.getRequestHeaders().getFirst("Sec-Fetch-Site"))) {
            throw new RequestException(403, "Emulator rejects cross-site requests");
        }
    }

    private Response route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (path.equals("/_aem/health")) {
            requireGet(method);
            return new Response(200, mapper.createObjectNode().put("status", "ready")
                .put("storage", stateLock == null ? "memory" : "persistent"));
        }
        if (path.equals("/_aem/capabilities")) {
            requireGet(method);
            ObjectNode body = mapper.createObjectNode();
            body.putArray("services").add("sling-json").add("content-nodes").add("sites-read").add("query-builder")
                .add("screens-inventory").add("guides-output-presets");
            body.put("root", "/content");
            return new Response(200, body);
        }
        if (path.equals("/bin/querybuilder.json")) {
            requireGet(method);
            Map<String, String> parameters = queryParams(exchange.getRequestURI().getRawQuery());
            synchronized (store) {
                return new Response(200, EmulatorQuery.search(store, parameters, mapper));
            }
        }
        if (path.equals(ScreensApi.ENDPOINT + ".json") || path.startsWith(ScreensApi.ENDPOINT + "/")) {
            requireGet(method);
            return screensInventory(path);
        }
        if (path.equals(GuidesApi.OUTPUT_ENDPOINT)) {
            if (!method.equals("POST")) {
                return error(405, "Only Guides preset discovery by POST is supported");
            }
            return guidesPresets(readProperties(exchange));
        }
        if (method.equals("GET")) {
            return readContent(path);
        }
        requireContentPath(path);
        ObjectNode body = method.equals("POST") ? readProperties(exchange) : null;
        String destination = exchange.getRequestHeaders().getFirst("X-Destination");
        synchronized (store) {
            return switch (method) {
                case "POST" -> post(path, body);
                case "DELETE" -> delete(path);
                case "COPY", "MOVE" -> transfer(path, destination, method.equals("MOVE"));
                default -> error(405, "Method is not supported");
            };
        }
    }

    private Response screensInventory(String path) {
        if (!path.endsWith(".json")) {
            return error(404, "Expected a Screens JSON resource");
        }
        String resource = path.equals(ScreensApi.ENDPOINT + ".json") ? "/content/screens"
            : path.substring(ScreensApi.ENDPOINT.length(), path.length() - ".json".length());
        if (!resource.equals("/content/screens") && !resource.startsWith("/content/screens/")) {
            return error(404, "Screens resource not found");
        }
        requireContentPath(resource);
        synchronized (store) {
            ObjectNode node = store.get(resource);
            if (node == null || !node.hasNonNull("emulator:sirenClass")) {
                return error(404, "Screens resource not found in the fixture");
            }
            ObjectNode response = screensEntity(resource);
            ArrayNode entities = response.putArray("entities");
            store.children(resource).filter(child -> store.get(child).hasNonNull("emulator:sirenClass"))
                .forEach(child -> {
                    ObjectNode entity = screensEntity(child);
                    entity.putArray("rel").add("child");
                    entities.add(entity);
                });
            return new Response(200, response);
        }
    }

    private ObjectNode screensEntity(String resource) {
        ObjectNode properties = store.get(resource).deepCopy();
        String resourceClass = properties.remove("emulator:sirenClass").asText();
        ObjectNode entity = mapper.createObjectNode();
        entity.putArray("class").add(resourceClass);
        entity.set("properties", properties);
        ObjectNode link = entity.putArray("links").addObject();
        link.put("href", baseUrl() + ScreensApi.resourcePath(resource));
        link.putArray("rel").add("self");
        return entity;
    }

    private Response guidesPresets(ObjectNode request) {
        if (!"getalloutputs".equalsIgnoreCase(request.path(":operation").asText())) {
            return error(400, "Only Guides preset discovery is supported");
        }
        String map = request.path("sourcePath").asText();
        if (!map.startsWith("/content/dam/") || !map.endsWith(".ditamap")) {
            return error(400, "Expected a DITA map path under /content/dam");
        }
        requireContentPath(map);
        synchronized (store) {
            if (store.get(map) == null) {
                return error(404, "DITA map not found in the fixture");
            }
            ArrayNode presets = mapper.createArrayNode();
            store.children(map + "/output-presets").map(store::get).filter(preset -> preset.has("outputName"))
                .forEach(presets::add);
            return new Response(200, presets);
        }
    }

    private Response readContent(String path) {
        var selector = SLING_JSON.matcher(path);
        if (!selector.matches()) {
            throw new RequestException(404, "No emulated route for this path");
        }
        String node = selector.group(1);
        requireContentPath(node);
        String selectedDepth = selector.group(2);
        int depth = selectedDepth == null ? 0 : selectedDepth.equals("infinity")
            ? -1 : EmulatorQuery.number(selectedDepth, "depth selector");
        if (depth < -1) {
            throw new RequestException(400, "Depth must be -1 or non-negative");
        }
        synchronized (store) {
            return new Response(200, store.render(node, depth));
        }
    }

    private Response post(String path, ObjectNode body) throws IOException {
        JsonNode operation = body.remove(":operation");
        if (operation == null) {
            boolean created = store.save(path, body);
            return new Response(created ? 201 : 200, mapper.createObjectNode().put("path", path));
        }
        return switch (operation.asText()) {
            case "delete" -> delete(path);
            case "copy", "move" -> transfer(path, body.path(":dest").asText(null), operation.asText().equals("move"));
            default -> error(400, "Unsupported Sling POST operation");
        };
    }

    private Response transfer(String source, String destination, boolean move) throws IOException {
        requireContentPath(destination);
        store.transfer(source, destination, move);
        return new Response(201, mapper.createObjectNode().put("path", destination));
    }

    private Response delete(String path) throws IOException {
        store.delete(path);
        return new Response(204, null);
    }

    private ObjectNode readProperties(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new RequestException(413, "Request body exceeds 1 MiB");
        }
        String header = exchange.getRequestHeaders().getFirst("Content-Type");
        String type = header == null ? "" : header.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "application/json" -> {
                if (!(mapper.readTree(body) instanceof ObjectNode properties)) {
                    throw new RequestException(400, "Expected a JSON object");
                }
                yield properties;
            }
            case "application/x-www-form-urlencoded" -> formProperties(new String(body, StandardCharsets.UTF_8));
            default -> throw new RequestException(415, "Expected JSON or a URL-encoded form");
        };
    }

    private ObjectNode formProperties(String body) {
        ObjectNode properties = mapper.createObjectNode();
        for (String param : body.split("&")) {
            String[] pair = param.split("=", 2);
            String key = decode(pair[0]);
            if (key.startsWith("./")) {
                key = key.substring(2);
            }
            String value = pair.length == 2 ? decode(pair[1]) : "";
            JsonNode previous = properties.get(key);
            if (previous instanceof ArrayNode array) {
                array.add(value);
            } else if (previous != null) {
                properties.putArray(key).add(previous).add(value);
            } else {
                properties.put(key, value);
            }
        }
        return properties;
    }

    private static Map<String, String> queryParams(String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery != null && !rawQuery.isEmpty()) {
            for (String param : rawQuery.split("&")) {
                String[] pair = param.split("=", 2);
                String key = decode(pair[0]);
                // QueryApi allows the caller to override defaults by appending parameters.
                params.put(key, pair.length == 2 ? decode(pair[1]) : "");
            }
        }
        return params;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static void requireContentPath(String path) {
        if (!ContentStore.validPath(path)) {
            throw new RequestException(404, "No emulated route for this content path");
        }
    }

    private static void requireGet(String method) {
        if (!method.equals("GET")) {
            throw new RequestException(405, "This endpoint only supports GET");
        }
    }

    private Response error(int status, String message) {
        return new Response(status, mapper.createObjectNode().put("status", status).put("message", message));
    }

    @Override
    public void close() throws IOException {
        http.stop(0);
        executor.shutdownNow();
        executor.close();
        if (stateLock != null) {
            stateLock.close();
        }
    }

    private record Response(int status, JsonNode body) {
    }
}
