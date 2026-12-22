package com.mcqmh.fileshare;

import com.mojang.authlib.GameProfile;
import java.time.Instant;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;

public final class Invite {
    private static final String CODE = "Code:";

    private Invite() {
    }

    public static void register() {
        ClientReceiveMessageEvents.ALLOW_CHAT.register(Invite::allow);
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
        String text = owner + " wants to share " + entry.name() + " with you. " + CODE + " " + code;
        try {
            player.connection.sendCommand("msg " + target + " " + text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean allow(Component message, PlayerChatMessage signed, GameProfile sender, ChatType.Bound bound, Instant time) {
        if (message == null) {
            return true;
        }
        String text = message.getString();
        String code = codeIn(text);
        if (code == null) {
            return true;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return true;
        }
        player.sendSystemMessage(offer(text, code));
        return false;
    }

    private static Component modify(Component message, boolean overlay) {
        if (overlay || message == null) {
            return message;
        }
        String text = message.getString();
        String code = codeIn(text);
        if (code == null) {
            return message;
        }
        return offer(text, code);
    }

    private static String codeIn(String text) {
        int at = text.indexOf(CODE);
        if (at < 0) {
            return null;
        }
        String rest = text.substring(at + CODE.length()).trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '-') {
                sb.append(c);
            } else {
                break;
            }
        }
        String code = sb.toString();
        if (code.isEmpty() || ShareCode.decode(code) == null) {
            return null;
        }
        return code;
    }

    private static String clean(String text, String code) {
        int at = text.indexOf(CODE);
        if (at < 0) {
            return text.trim();
        }
        int end = text.indexOf(code, at);
        String head = text.substring(0, at).trim();
        String tail = end < 0 ? "" : text.substring(end + code.length()).trim();
        String joined = tail.isEmpty() ? head : head + " " + tail;
        return joined.isEmpty() ? text.trim() : joined;
    }

    private static Component offer(String text, String code) {
        return Component.literal(clean(text, code) + " ").append(Component.literal("[Agree]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN)
                .withClickEvent(Compat.run("/sharefiles get " + code))
                .withHoverEvent(Compat.tip(Component.literal("Download this file")))));
    }
}
