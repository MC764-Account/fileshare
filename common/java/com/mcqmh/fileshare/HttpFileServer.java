package com.mcqmh.fileshare;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class HttpFileServer {
    private static final Map<Long, Set<HttpExchange>> ACTIVE = new ConcurrentHashMap<>();

    private static HttpServer server;
    private static ExecutorService pool;
    private static int bound = -1;

    private HttpFileServer() {
    }

    public static synchronized boolean start() {
        if (server != null) {
            return true;
        }
        for (int offset = 0; offset < 12; offset++) {
            int candidate = Config.port + offset;
            if (candidate > 65535) {
                break;
            }
            try {
                HttpServer created = HttpServer.create(new java.net.InetSocketAddress(candidate), 64);
                ExecutorService executor = Executors.newFixedThreadPool(4);
                created.setExecutor(executor);
                created.createContext("/", HttpFileServer::handle);
                created.start();
                server = created;
                pool = executor;
                bound = candidate;
                return true;
            } catch (IOException ignored) {
            }
        }
        return false;
    }

    public static synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            bound = -1;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        ACTIVE.clear();
    }

    public static boolean running() {
        return server != null;
    }

    public static int port() {
        return bound > 0 ? bound : Config.port;
    }

    public static void abort(long id) {
        Set<HttpExchange> live = ACTIVE.remove(id);
        if (live == null) {
            return;
        }
        for (HttpExchange exchange : live) {
            try {
                exchange.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static byte[] localIp() {
        String override = Config.advertiseIp == null ? "" : Config.advertiseIp.trim();
        byte[] parsed = Net.parse(override);
        if (parsed != null) {
            return parsed;
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface card : Collections.list(interfaces)) {
                if (!card.isUp() || card.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(card.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        return address.getAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new byte[]{127, 0, 0, 1};
    }

    private static void handle(HttpExchange exchange) throws IOException {
        Long tracked = null;
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            exchange.getResponseHeaders().add("Connection", "close");
            if (path.equals("/ping")) {
                byte[] body = "fileshare/1".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
                exchange.sendResponseHeaders(200, method.equals("HEAD") ? -1 : body.length);
                if (!method.equals("HEAD")) {
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                }
                return;
            }
            if (!path.startsWith("/fs/")) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            long id;
            try {
                id = Long.parseUnsignedLong(path.substring(4), 16);
            } catch (NumberFormatException e) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            ShareRegistry.Entry entry = ShareRegistry.byId(id);
            if (entry == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            Path source = entry.file();
            if (!Files.isRegularFile(source)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (entry.paused) {
                byte[] body = Msg.PAUSE_SERVER.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
                exchange.getResponseHeaders().add("X-File-Name", URLEncoder.encode(entry.name(), StandardCharsets.UTF_8));
                exchange.getResponseHeaders().add("X-Owner", URLEncoder.encode(owner(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(503, method.equals("HEAD") ? -1 : body.length);
                if (!method.equals("HEAD")) {
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                }
                return;
            }
            long total = Files.size(source);
            long start = 0L;
            long end = total - 1L;
            boolean partial = false;
            String range = exchange.getRequestHeaders().getFirst("Range");
            if (range != null && range.startsWith("bytes=")) {
                String spec = range.substring(6).trim();
                int dash = spec.indexOf('-');
                if (dash > 0) {
                    try {
                        start = Long.parseLong(spec.substring(0, dash).trim());
                        if (dash + 1 < spec.length()) {
                            end = Long.parseLong(spec.substring(dash + 1).trim());
                        }
                        partial = true;
                    } catch (NumberFormatException e) {
                        start = 0L;
                        end = total - 1L;
                        partial = false;
                    }
                }
                if (partial && (start < 0L || start > end)) {
                    start = 0L;
                    end = total - 1L;
                    partial = false;
                }
                if (end >= total) {
                    end = total - 1L;
                }
            }
            long length = end - start + 1L;
            if (length <= 0L) {
                exchange.sendResponseHeaders(416, -1);
                return;
            }
            Headers headers = exchange.getResponseHeaders();
            headers.add("Content-Type", "application/octet-stream");
            headers.add("Accept-Ranges", "bytes");
            headers.add("X-File-Name", URLEncoder.encode(entry.name(), StandardCharsets.UTF_8));
            headers.add("X-File-Size", Long.toString(total));
            headers.add("X-Owner", URLEncoder.encode(owner(), StandardCharsets.UTF_8));
            if (partial) {
                headers.add("Content-Range", "bytes " + start + "-" + end + "/" + total);
            }
            if (method.equals("HEAD")) {
                exchange.sendResponseHeaders(partial ? 206 : 200, -1);
                return;
            }
            tracked = id;
            ACTIVE.computeIfAbsent(id, key -> ConcurrentHashMap.newKeySet()).add(exchange);
            Msg.chat(Component.literal(String.format(Msg.GETTING, who(exchange), entry.name()))
                    .append(Component.literal("[Deny]").withStyle(style -> style
                            .withColor(ChatFormatting.RED)
                            .withClickEvent(Compat.run("/sharefiles deny " + entry.name()))
                            .withHoverEvent(Compat.tip(Component.literal("Stop this transfer"))))));
            exchange.sendResponseHeaders(partial ? 206 : 200, length);
            try (OutputStream out = exchange.getResponseBody();
                 FileChannel channel = FileChannel.open(source, StandardOpenOption.READ)) {
                channel.position(start);
                byte[] buffer = new byte[262144];
                long remaining = length;
                while (remaining > 0L) {
                    int want = (int) Math.min((long) buffer.length, remaining);
                    ByteBuffer slice = ByteBuffer.wrap(buffer, 0, want);
                    int read = channel.read(slice);
                    if (read <= 0) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    remaining -= read;
                }
                out.flush();
            }
        } catch (Exception ignored) {
        } finally {
            if (tracked != null) {
                Set<HttpExchange> live = ACTIVE.get(tracked);
                if (live != null) {
                    live.remove(exchange);
                    if (live.isEmpty()) {
                        ACTIVE.remove(tracked);
                    }
                }
            }
            exchange.close();
        }
    }

    private static String owner() {
        try {
            Minecraft client = Minecraft.getInstance();
            return client.player == null ? "" : Compat.name(client.player);
        } catch (Throwable e) {
            return "";
        }
    }

    private static String who(HttpExchange exchange) {
        String as = param(exchange.getRequestURI().getQuery(), "as");
        if (!as.isEmpty()) {
            return as;
        }
        InetAddress address = exchange.getRemoteAddress().getAddress();
        return address == null ? "Someone" : address.getHostAddress();
    }

    private static String param(String query, String key) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        for (String part : query.split("&")) {
            int index = part.indexOf('=');
            if (index <= 0) {
                continue;
            }
            if (!part.substring(0, index).equals(key)) {
                continue;
            }
            try {
                return URLDecoder.decode(part.substring(index + 1), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }
        return "";
    }
}
