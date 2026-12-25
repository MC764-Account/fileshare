package com.mcqmh.fileshare;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class Keys {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("sharefiles", "main"));
    private static KeyMapping toggle;
    private static KeyMapping peek;

    private Keys() {
    }

    public static void register() {
        toggle = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sharefiles.hud", 292, CATEGORY));
        peek = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sharefiles.hud_hold", 293, CATEGORY));
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    private static void tick() {
        if (toggle != null && toggle.consumeClick()) {
            Config.hudVisible = !Config.hudVisible;
            Config.save();
            Msg.chat(Config.hudVisible ? "HUD on." : "HUD off.");
        }
    }

    public static boolean peek() {
        return !Config.hudVisible && peek != null && peek.isDown();
    }
}
