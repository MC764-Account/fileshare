package com.mcqmh.fileshare;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;

public final class ShareRegistry {
    public static final long MAX_SIZE = 10L * 1024L * 1024L * 1024L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<Long, Entry> BY_ID = new ConcurrentHashMap<>();

    private static Path file;

    private ShareRegistry() {
    }

    public static final class Entry {
        public final long id;
        public final String path;
        public final long size;
        public final long addedAt;
        public final String host;
        public final int port;
        public final boolean paused;

        public Entry(long id, String path, long size, long addedAt, String host, int port) {
            this(id, path, size, addedAt, host, port, false);
        }

        public Entry(long id, String path, long size, long addedAt, String host, int port, boolean paused) {
            this.id = id;
            this.path = path;
            this.size = size;
            this.addedAt = addedAt;
            this.host = host;
            this.port = port;
            this.paused = paused;
        }

        public Path file() {
            return Path.of(path);
        }

        public String name() {
            Path value = Path.of(path).getFileName();
            return value == null ? path : value.toString();
        }
    }

    public static final class TooBigException extends Exception {
        public TooBigException() {
            super();
        }
    }

    public static void load(Path dir) {
        file = dir.resolve("shares.json");
        BY_ID.clear();
        try {
            if (Files.isRegularFile(file)) {
                JsonElement root = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonElement.class);
                if (root != null && root.isJsonArray()) {
                    for (JsonElement item : root.getAsJsonArray()) {
                        if (!item.isJsonObject()) {
                            continue;
                        }
                        JsonObject object = item.getAsJsonObject();
                        long id = object.get("id").getAsLong();
                        String path = object.get("path").getAsString();
                        if (!Files.isRegularFile(Path.of(path))) {
                            continue;
                        }
                        String host = object.has("host") ? object.get("host").getAsString() : "";
                        int port = object.has("port") ? object.get("port").getAsInt() : 0;
                        boolean paused = object.has("paused") && object.get("paused").getAsBoolean();
                        BY_ID.put(id, new Entry(id, path, object.get("size").getAsLong(),
                                object.get("addedAt").getAsLong(), host, port, paused));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        save();
    }

    public static synchronized Entry add(String rawPath, String host, int port) throws IOException, TooBigException {
        Path target = resolve(rawPath);
        if (target == null || !Files.isRegularFile(target)) {
            return null;
        }
        long size = Files.size(target);
        if (size > MAX_SIZE) {
            throw new TooBigException();
        }
        String canonical = target.toString();
        for (Entry entry : BY_ID.values()) {
            if (entry.path.equals(canonical)) {
                return entry;
            }
        }
        long id = 0L;
        for (int i = 0; i < 64; i++) {
            long candidate = RANDOM.nextLong() & 0xFFFFFFFFFFL;
            if (candidate != 0L && !BY_ID.containsKey(candidate)) {
                id = candidate;
                break;
            }
        }
        if (id == 0L) {
            return null;
        }
        Entry entry = new Entry(id, canonical, size, System.currentTimeMillis(), host, port);
        BY_ID.put(id, entry);
        save();
        return entry;
    }

    public static synchronized void retarget(Entry entry, String host, int port) {
        if (entry == null) {
            return;
        }
        BY_ID.put(entry.id, new Entry(entry.id, entry.path, entry.size, entry.addedAt, host, port, entry.paused));
        save();
    }

    public static synchronized void retargetAll(String host, int port) {
        for (Entry entry : new ArrayList<>(BY_ID.values())) {
            BY_ID.put(entry.id, new Entry(entry.id, entry.path, entry.size, entry.addedAt, host, port, entry.paused));
        }
        save();
    }

    public static synchronized Entry setPaused(Entry entry, boolean paused) {
        if (entry == null) {
            return null;
        }
        Entry updated = new Entry(entry.id, entry.path, entry.size, entry.addedAt, entry.host, entry.port, paused);
        BY_ID.put(entry.id, updated);
        save();
        return updated;
    }

    public static Entry byId(long id) {
        return BY_ID.get(id);
    }

    public static Entry byTarget(String target) {
        if (target == null) {
            return null;
        }
        ShareCode.Info info = ShareCode.decode(target);
        if (info != null) {
            return BY_ID.get(info.id);
        }
        Path resolved = resolve(target);
        if (resolved == null) {
            return null;
        }
        String canonical = resolved.toString();
        for (Entry entry : BY_ID.values()) {
            if (entry.path.equals(canonical)) {
                return entry;
            }
        }
        return null;
    }

    public static synchronized boolean remove(Entry entry) {
        if (entry == null) {
            return false;
        }
        boolean removed = BY_ID.remove(entry.id) != null;
        if (removed) {
            Approval.clear(entry.id);
            save();
        }
        return removed;
    }

    public static Collection<Entry> all() {
        return new ArrayList<>(BY_ID.values());
    }

    public static String codeOf(Entry entry) {
        if (entry == null) {
            return "";
        }
        byte[] ip = Net.parse(entry.host);
        if (ip == null) {
            ip = Net.parse(Net.pick());
        }
        if (ip == null) {
            ip = new byte[]{127, 0, 0, 1};
        }
        int port = entry.port > 0 ? entry.port : HttpFileServer.port();
        return ShareCode.encode(ip, port, entry.id);
    }

    public static Path resolve(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.isEmpty()) {
            return null;
        }
        try {
            Path path;
            if (value.equals("~")) {
                path = Path.of(System.getProperty("user.home"));
            } else if (value.startsWith("~/")) {
                path = Path.of(System.getProperty("user.home"), value.substring(2));
            } else {
                path = Path.of(value);
            }
            if (!path.isAbsolute()) {
                path = Minecraft.getInstance().gameDirectory.toPath().resolve(path);
            }
            return path.toAbsolutePath().normalize();
        } catch (Exception e) {
            return null;
        }
    }

    private static void save() {
        if (file == null) {
            return;
        }
        JsonArray array = new JsonArray();
        List<Entry> list = new ArrayList<>(BY_ID.values());
        list.sort((left, right) -> Long.compare(left.addedAt, right.addedAt));
        for (Entry entry : list) {
            JsonObject object = new JsonObject();
            object.addProperty("id", entry.id);
            object.addProperty("path", entry.path);
            object.addProperty("size", entry.size);
            object.addProperty("addedAt", entry.addedAt);
            object.addProperty("host", entry.host);
            object.addProperty("port", entry.port);
            object.addProperty("paused", entry.paused);
            array.add(object);
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(array), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
