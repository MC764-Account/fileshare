package com.mcqmh.fileshare;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

public final class Invite {
    private static final String MARKER = "[fs:";

    private Invite() {
    }

    public static void register() {
        ClientReceiveMessageEvents.MODIFY_GAME.register(Invite::modify);
    }

    public static boolean send(String target, ShareRegistry.Entry entry) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || entry == null || target == null || target.isEmpty()) {
            return false;
        }
        String owner = Compat.name(player);
        String code = ShareRegistry.codeOf(entry);
        if (code.isEmpty()) {
            return false;
        }
        String text = owner + " want to share " + entry.name() + " with you. " + MARKER + code + "]";
        try {
            player.connection.sendCommand("msg " + target + " " + text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static Component modify(Component message, boolean overlay) {
        if (overlay || message == null) {
            return message;
        }
        String text = message.getString();
        int start = text.indexOf(MARKER);
        if (start < 0) {
            return message;
        }
        int end = text.indexOf(']', start);
        if (end < 0) {
            return message;
        }
        String code = text.substring(start + MARKER.length(), end).trim();
        if (ShareCode.decode(code) == null) {
            return message;
        }
        String visible = (text.substring(0, start) + text.substring(end + 1)).trim();
        return Component.literal(visible).append(Component.literal("[Agree]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN)
                .withClickEvent(Compat.run("/fileshare get " + code))
                .withHoverEvent(Compat.tip(Component.literal("Download this file")))));
    }
}
