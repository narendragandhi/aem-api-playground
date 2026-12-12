package com.aemtools.aem.emulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Stores an ordered set of content paths and their JSON properties. */
final class ContentStore {
    private final ObjectMapper mapper;
    private final Path stateFile;
    private TreeMap<String, ObjectNode> nodes = new TreeMap<>();

    ContentStore(ObjectMapper mapper, Path stateFile, Path seed) throws IOException {
        this.mapper = mapper;
        this.stateFile = stateFile;
        if (stateFile != null && Files.exists(stateFile)) {
            load(stateFile);
        } else {
            if (seed != null) {
                load(seed);
            } else {
                nodes.put("/content", properties("sling:Folder", null));
                nodes.put("/content/demo", properties("cq:Page", null));
                nodes.put("/content/demo/jcr:content", properties("cq:PageContent", "Demo"));
            }
            commit(nodes);
        }
    }

    private void load(Path source) throws IOException {
        JsonNode document = mapper.readTree(source.toFile());
        JsonNode contents = document == null ? null : document.get("nodes");
        if (contents == null || !contents.isObject()) {
            throw new IOException("Expected a nodes object in " + source);
        }
        var fields = contents.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            String path = field.getKey();
            if (!validPath(path) || !validProperties(field.getValue())) {
                throw new IOException("Invalid content node in " + source + " at " + path);
            }
            nodes.put(path, (ObjectNode) field.getValue());
        }
        if (!nodes.containsKey("/content") || nodes.keySet().stream()
            .anyMatch(path -> !path.equals("/content") && !nodes.containsKey(parent(path)))) {
            throw new IOException("Content must include /content and all parent nodes in " + source);
        }
        for (String path : nodes.keySet()) {
            if (!path.equals("/content") && nodes.get(parent(path)).has(name(path))) {
                throw new IOException("A property shares the name of a child node at " + path);
            }
        }
    }

    static boolean validPath(String path) {
        if (path == null || !(path.equals("/content") || path.startsWith("/content/"))) {
            return false;
        }
        String[] segments = path.substring(1).split("/", -1);
        return segments.length <= 64 && Stream.of(segments).allMatch(ContentStore::validName);
    }

    private static boolean validName(String name) {
        return !name.isBlank() && !name.equals(".") && !name.equals("..")
            && name.chars().noneMatch(c -> c < 32 || c == 127 || "/\\?#".indexOf(c) >= 0);
    }

    private static boolean validProperties(JsonNode props) {
        if (!props.isObject()) {
            return false;
        }
        var fields = props.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            JsonNode value = field.getValue();
            if (!validName(field.getKey()) || field.getKey().contains("@")
                || !(value.isValueNode() || value.isArray())) {
                return false;
            }
            for (JsonNode item : value) {
                if (!item.isValueNode()) {
                    return false;
                }
            }
        }
        return true;
    }

    private ObjectNode properties(String type, String title) {
        ObjectNode props = mapper.createObjectNode().put("jcr:primaryType", type);
        if (title != null) {
            props.put("jcr:title", title);
        }
        return props;
    }

    static String parent(String path) {
        return path.substring(0, path.lastIndexOf('/'));
    }

    static String name(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static boolean below(String path, String root) {
        return path.startsWith(root + "/");
    }

    ObjectNode get(String path) {
        return nodes.get(path);
    }

    Stream<String> descendants(String path) {
        String prefix = path + "/";
        return nodes.tailMap(prefix).keySet().stream().takeWhile(key -> key.startsWith(prefix));
    }

    Stream<String> children(String path) {
        return descendants(path).filter(child -> parent(child).equals(path));
    }

    ObjectNode render(String path, int depth) {
        ObjectNode props = get(path);
        if (props == null) {
            throw new RequestException(404, "Content node not found");
        }
        ObjectNode tree = props.deepCopy();
        if (depth != 0) {
            children(path)
                .forEach(child -> tree.set(name(child), render(child, depth < 0 ? -1 : depth - 1)));
        }
        return tree;
    }

    boolean save(String path, ObjectNode changes) throws IOException {
        boolean created = get(path) == null;
        TreeMap<String, ObjectNode> updated = new TreeMap<>(nodes);
        if (created) {
            requireDestination(path);
        }
        ObjectNode properties = created ? properties("nt:unstructured", null) : get(path).deepCopy();
        var fields = changes.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            String key = field.getKey();
            if (key.endsWith("@Delete")) {
                properties.remove(key.substring(0, key.length() - "@Delete".length()));
            } else if (key.contains("@")) {
                throw new RequestException(400, "Only the @Delete Sling operator is supported");
            }
        }
        changes.fields().forEachRemaining(field -> {
            if (!field.getKey().endsWith("@Delete")) {
                properties.set(field.getKey(), field.getValue());
            }
        });
        if (!validProperties(properties) || descendants(path).anyMatch(child -> parent(child).equals(path)
            && properties.has(name(child)))) {
            throw new RequestException(400, "Invalid properties or property name conflicts with a child");
        }
        updated.put(path, properties);
        commit(updated);
        return created;
    }

    void delete(String path) throws IOException {
        requireExistingSubtree(path);
        TreeMap<String, ObjectNode> updated = new TreeMap<>(nodes);
        updated.keySet().removeIf(key -> key.equals(path) || below(key, path));
        commit(updated);
    }

    void transfer(String source, String destination, boolean move) throws IOException {
        requireExistingSubtree(source);
        requireDestination(destination);
        if (below(destination, source)) {
            throw new RequestException(409, "Destination is inside the source subtree");
        }
        TreeMap<String, ObjectNode> updated = new TreeMap<>(nodes);
        updated.put(destination, get(source));
        descendants(source).forEach(path -> {
            String target = destination + path.substring(source.length());
            if (!validPath(target)) {
                throw new RequestException(400, "Destination subtree exceeds the path depth limit");
            }
            updated.put(target, get(path));
        });
        if (move) {
            updated.keySet().removeIf(key -> key.equals(source) || below(key, source));
        }
        commit(updated);
    }

    private void requireDestination(String destination) {
        if (nodes.containsKey(destination)) {
            throw new RequestException(409, "Destination already exists");
        }
        ObjectNode parent = get(parent(destination));
        if (parent == null || parent.has(name(destination))) {
            throw new RequestException(409, "Destination needs an existing parent and an unused name");
        }
    }

    private void requireExistingSubtree(String path) {
        if (path.equals("/content")) {
            throw new RequestException(409, "The content root cannot be deleted or transferred");
        }
        if (!nodes.containsKey(path)) {
            throw new RequestException(404, "Content node not found");
        }
    }

    private void commit(TreeMap<String, ObjectNode> updated) throws IOException {
        if (stateFile != null) {
            Path temporary = Files.createTempFile(stateFile.getParent(), ".aem-state-", ".tmp");
            try {
                mapper.writeValue(temporary.toFile(), Map.of("nodes", updated));
                Files.move(temporary, stateFile, ATOMIC_MOVE, REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        nodes = updated;
    }
}
