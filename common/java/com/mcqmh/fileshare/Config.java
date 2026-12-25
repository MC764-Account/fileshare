package com.mcqmh.fileshare;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path file;
    public static boolean paused = false;
    public static int port = 8720;
    public static String advertiseIp = "";
    public static String downloadDir = "";
    public static boolean hudVisible = true;

    private Config() {
    }

    public static void load(Path dir) {
        file = dir.resolve("config.json");
        try {
            if (Files.isRegularFile(file)) {
                JsonObject object = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
                if (object != null) {
                    if (object.has("port")) {
                        port = object.get("port").getAsInt();
                    }
                    if (object.has("advertiseIp")) {
                        advertiseIp = object.get("advertiseIp").getAsString();
                    }
                    if (object.has("downloadDir")) {
                        downloadDir = object.get("downloadDir").getAsString();
                    }
                    if (object.has("hudVisible")) {
                        hudVisible = object.get("hudVisible").getAsBoolean();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (port < 1024 || port > 65535) {
            port = 8720;
        }
        save();
    }

    public static void save() {
        if (file == null) {
            return;
        }
        JsonObject object = new JsonObject();
        object.addProperty("port", port);
        object.addProperty("advertiseIp", advertiseIp);
        object.addProperty("downloadDir", downloadDir);
        object.addProperty("hudVisible", hudVisible);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(object), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
