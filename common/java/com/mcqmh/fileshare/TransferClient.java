package com.mcqmh.fileshare;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;

public final class TransferClient {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10L))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "fileshare-transfer");
        thread.setDaemon(true);
        return thread;
    });

    private static final Map<String, Handle> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<String, Handle> HELD = new ConcurrentHashMap<>();

    private TransferClient() {
    }

    private static final class Handle {
        final String name;
        final ShareCode.Info info;
        final Path dir;
        volatile String owner = "";
        volatile InputStream stream;
        volatile boolean pause;
        volatile boolean cancel;
        volatile long written;

        Handle(String name, ShareCode.Info info, Path dir, String owner) {
            this.name = name;
            this.info = info;
            this.dir = dir;
            this.owner = owner;
        }

        Path part() {
            return dir.resolve(name + ".part");
        }
    }

    public static void start(ShareCode.Info info, Path dir) {
        Queue.Item item = Queue.add();
        POOL.submit(() -> {
            try {
                download(info, dir, item);
            } finally {
                Queue.remove(item);
            }
        });
    }

    public static boolean running() {
        return !ACTIVE.isEmpty();
    }

    public static int pauseIn(String player, String file) {
        for (Handle handle : ACTIVE.values()) {
            if (!handle.pause && hit(handle, player, file)) {
                handle.pause = true;
                close(handle);
                return 1;
            }
        }
        for (Handle handle : HELD.values()) {
            if (hit(handle, player, file)) {
                return 2;
            }
        }
        return 0;
    }

    public static int resumeIn(String player, String file) {
        int count = 0;
        for (Handle handle : HELD.values()) {
            if (hit(handle, player, file)) {
                HELD.remove(handle.name);
                Msg.chat(String.format(Msg.RESUME_IN, handle.name));
                start(handle.info, handle.dir);
                count++;
            }
        }
        return count;
    }

    public static int stopIn(String player, String file) {
        int count = 0;
        for (Handle handle : ACTIVE.values()) {
            if (hit(handle, player, file)) {
                handle.cancel = true;
                close(handle);
                count++;
            }
        }
        for (Handle handle : HELD.values()) {
            if (hit(handle, player, file)) {
                HELD.remove(handle.name);
                drop(handle);
                count++;
            }
        }
        return count;
    }

    public static int pauseAll() {
        int count = 0;
        for (Handle handle : ACTIVE.values()) {
            if (!handle.pause) {
                handle.pause = true;
                close(handle);
                count++;
            }
        }
        return count;
    }

    public static int resumeAll() {
        return resumeIn("*", "*");
    }

    public static int stopAll() {
        int count = 0;
        for (Handle handle : ACTIVE.values()) {
            handle.cancel = true;
            close(handle);
            count++;
        }
        for (Handle handle : new java.util.ArrayList<>(HELD.values())) {
            HELD.remove(handle.name);
            drop(handle);
            count++;
        }
        return count;
    }

    public static java.util.List<String> names(String player) {
        java.util.List<String> list = new java.util.ArrayList<>();
        for (Handle handle : ACTIVE.values()) {
            if (Wild.match(player, handle.owner) && !list.contains(handle.name)) {
                list.add(handle.name);
            }
        }
        for (Handle handle : HELD.values()) {
            if (Wild.match(player, handle.owner) && !list.contains(handle.name)) {
                list.add(handle.name);
            }
        }
        return list;
    }

    public static java.util.List<String> owners() {
        java.util.List<String> list = new java.util.ArrayList<>();
        for (Handle handle : ACTIVE.values()) {
            if (!handle.owner.isEmpty() && !list.contains(handle.owner)) {
                list.add(handle.owner);
            }
        }
        for (Handle handle : HELD.values()) {
            if (!handle.owner.isEmpty() && !list.contains(handle.owner)) {
                list.add(handle.owner);
            }
        }
        return list;
    }

    private static boolean hit(Handle handle, String player, String file) {
        return Wild.match(player, handle.owner) && Wild.match(file, handle.name);
    }

    public static long heldSize(String pattern) {
        for (Handle handle : HELD.values()) {
            if (Wild.match(pattern, handle.name)) {
                return handle.written;
            }
        }
        return 0L;
    }

    private static void close(Handle handle) {
        try {
            InputStream stream = handle.stream;
            if (stream != null) {
                stream.close();
            }
        } catch (Exception ignored) {
        }
    }

    private static void drop(Handle handle) {
        try {
            Files.deleteIfExists(handle.part());
        } catch (Exception ignored) {
        }
    }

    private static String self() {
        try {
            Minecraft client = Minecraft.getInstance();
            return client.player == null ? "" : Compat.name(client.player);
        } catch (Throwable e) {
            return "";
        }
    }

    private static String owner(HttpResponse<?> response) {
        String value = response.headers().firstValue("X-Owner").orElse("");
        if (value.isEmpty()) {
            return Msg.OWNER;
        }
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    private static void download(ShareCode.Info info, Path dir, Queue.Item item) {
        if (item.cancelled) {
            return;
        }
        Msg.chat(Msg.CONNECTING);
        try {
            String who = URLEncoder.encode(self(), StandardCharsets.UTF_8);
            URI uri = URI.create("http://" + info.host() + ":" + info.port + "/fs/"
                    + Long.toHexString(info.id) + "?as=" + who);
            HttpResponse<Void> head = CLIENT.send(
                    HttpRequest.newBuilder(uri).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
            if (head.statusCode() == 404) {
                Msg.chat(Msg.NOT_SHARED);
                return;
            }
            if (head.statusCode() == 503) {
                Msg.chat(String.format(Msg.PAUSED_OWNER, owner(head)));
                return;
            }
            if (head.statusCode() == 403) {
                Msg.chat(String.format(Msg.DECLINED, owner(head), headerName(head, "the file")));
                return;
            }
            if (head.statusCode() == 425) {
                head = waitForAgreement(uri, head, item);
                if (head == null) {
                    return;
                }
            }
            if (head.statusCode() == 404) {
                Msg.chat(Msg.NOT_SHARED);
                return;
            }
            if (head.statusCode() == 503) {
                Msg.chat(String.format(Msg.PAUSED_OWNER, owner(head)));
                return;
            }
            if (head.statusCode() == 403) {
                Msg.chat(String.format(Msg.DECLINED, owner(head), headerName(head, "the file")));
                return;
            }
            if (head.statusCode() / 100 != 2) {
                Msg.chat(Msg.DOWNLOAD_FAIL);
                return;
            }
            String name = "shared-" + Long.toHexString(info.id) + ".bin";
            String header = head.headers().firstValue("X-File-Name").orElse("");
            if (!header.isEmpty()) {
                try {
                    name = URLDecoder.decode(header, StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
            name = sanitize(name);
            String owner = owner(head);
            long total = 0L;
            try {
                total = Long.parseLong(head.headers().firstValue("X-File-Size").orElse("0"));
            } catch (NumberFormatException ignored) {
            }
            item.name = name;
            item.owner = owner(head);
            Msg.chat(String.format(Msg.DOWNLOADING, name));
            Files.createDirectories(dir);
            Path target = dir.resolve(name);
            Path part = dir.resolve(name + ".part");
            long offset = Files.isRegularFile(part) ? Files.size(part) : 0L;
            if (total > 0L && offset >= total) {
                Files.deleteIfExists(part);
                offset = 0L;
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri).GET();
            if (offset > 0L) {
                builder.header("Range", "bytes=" + offset + "-");
            }
            HttpResponse<InputStream> response = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status == 404) {
                Msg.chat(Msg.NOT_SHARED);
                return;
            }
            if (status == 503) {
                Msg.chat(String.format(Msg.PAUSED_OWNER, owner));
                return;
            }
            if (status != 200 && status != 206) {
                Msg.chat(Msg.DOWNLOAD_FAIL);
                return;
            }
            if (status == 200) {
                offset = 0L;
            }
            Handle handle = new Handle(name, info, dir, owner);
            handle.written = offset;
            ACTIVE.put(name, handle);
            item.getting = true;
            long written = offset;
            long markTime = System.currentTimeMillis();
            long markBytes = written;
            try (InputStream in = response.body();
                 OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE,
                         StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                handle.stream = in;
                byte[] buffer = new byte[262144];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    if (handle.pause || handle.cancel) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    written += read;
                    handle.written = written;
                    long now = System.currentTimeMillis();
                    if (now - markTime >= 400L) {
                        double speed = (written - markBytes) * 1000.0 / Math.max(1L, now - markTime);
                        Msg.bar(Msg.green(progress(item, name, written, total, speed)));
                        markTime = now;
                        markBytes = written;
                    }
                }
                out.flush();
            } catch (Exception broken) {
            }
            if (handle.cancel) {
                drop(handle);
            }
            ACTIVE.remove(name);
            if (handle.cancel) {
                Msg.chat(String.format(Msg.STOP_IN, name));
                return;
            }
            if (handle.pause) {
                handle.written = written;
                HELD.put(name, handle);
                Msg.chat(String.format(Msg.PAUSE_IN, name, Msg.size(written)));
                return;
            }
            if (total > 0L && written < total) {
                int tail = status(uri);
                if (tail == 404) {
                    Files.deleteIfExists(part);
                    Msg.chat(String.format(Msg.CANCELLED, owner.isEmpty() ? Msg.OWNER : owner, name));
                    return;
                }
                if (tail == 503) {
                    Msg.chat(String.format(Msg.PAUSED_OWNER, owner.isEmpty() ? Msg.OWNER : owner));
                    return;
                }
                if (tail == 403) {
                    Msg.chat(String.format(Msg.DECLINED, owner.isEmpty() ? Msg.OWNER : owner, name));
                    return;
                }
                Msg.chat(Msg.DOWNLOAD_FAIL);
                return;
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            Msg.chat(String.format(Msg.DOWNLOAD_DONE, target));
        } catch (Exception e) {
            Msg.chat(Msg.DOWNLOAD_FAIL);
        }
    }

    private static HttpResponse<Void> waitForAgreement(URI uri, HttpResponse<Void> first, Queue.Item item) throws InterruptedException, java.io.IOException {
        long deadline = System.currentTimeMillis() + 180_000L;
        String owner = owner(first);
        String name = headerName(first, "");
        Msg.chat(String.format(Msg.WAITING, owner.isEmpty() ? Msg.OWNER : owner));
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(3000L);
            if (item.cancelled) {
                return null;
            }
            HttpResponse<Void> head = CLIENT.send(
                    HttpRequest.newBuilder(uri).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
            int status = head.statusCode();
            if (status == 200 || status == 206 || status == 403 || status == 404 || status == 503) {
                return head;
            }
        }
        Msg.chat(String.format(Msg.TIMEOUT, owner.isEmpty() ? Msg.OWNER : owner, name.isEmpty() ? "the file" : name));
        return null;
    }

    private static String headerName(HttpResponse<?> response, String fallback) {
        String value = response.headers().firstValue("X-File-Name").orElse("");
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    private static int status(URI uri) {        try {
            HttpResponse<Void> head = CLIENT.send(
                    HttpRequest.newBuilder(uri).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
            return head.statusCode();
        } catch (Exception e) {
            return -1;
        }
    }

    private static String progress(Queue.Item item, String name, long done, long total, double speed) {
        StringBuilder line = new StringBuilder(name).append("  ");
        if (total > 0L) {
            line.append(Msg.compactSize(done)).append('/').append(Msg.compactSize(total));
        } else {
            line.append(Msg.compactSize(done));
        }
        line.append("  ").append(String.format(Locale.ROOT, "%.0fMB/s", speed / 1048576.0));
        if (total > 0L) {
            long percent = Math.min(100L, done * 100L / total);
            line.append("  ").append(String.format(Locale.ROOT, "%d%%", percent));
        }
        int size = Queue.size();
        if (size > 1) {
            int rank = Queue.rank(item);
            line.append("  ").append(rank).append('-').append(size);
        }
        return line.toString();
    }

    private static String sanitize(String name) {
        String value = name.replace('/', '_').replace('\\', '_').replace(':', '_').replace("*", "_")
                .replace("?", "_").replace("\"", "_").replace("<", "_").replace(">", "_").replace("|", "_").trim();
        if (value.length() > 120) {
            value = value.substring(value.length() - 120);
        }
        if (value.isEmpty() || value.equals(".") || value.equals("..")) {
            value = "shared.bin";
        }
        return value;
    }
}
