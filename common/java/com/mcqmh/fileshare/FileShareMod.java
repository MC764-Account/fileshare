package com.mcqmh.fileshare;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

public class FileShareMod implements ClientModInitializer {
    public static final String MOD_ID = "sharefiles";

    private static Path base;

    @Override
    public void onInitializeClient() {
        base = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        Config.load(base);
        ShareRegistry.load(base);
        if (!Config.paused) {
            HttpFileServer.start();
            Upnp.prewarm(HttpFileServer.port());
        }
        Runtime.getRuntime().addShutdownHook(new Thread(Upnp::removeAll, "fileshare-shutdown"));
        Invite.register();
        Keys.register();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> FileShareCommand.register(dispatcher));
    }

    public static Path base() {
        return base;
    }

    public static Path defaultDownloadDir() {
        String configured = Config.downloadDir == null ? "" : Config.downloadDir.trim();
        if (!configured.isEmpty()) {
            Path resolved = ShareRegistry.resolve(configured);
            if (resolved != null) {
                return resolved;
            }
        }
        return Minecraft.getInstance().gameDirectory.toPath().resolve(MOD_ID);
    }
}
