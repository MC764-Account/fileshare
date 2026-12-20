package com.mcqmh.fileshare;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

public final class Compat {
    private Compat() {
    }

    public static LiteralArgumentBuilder<FabricClientCommandSource> lit(String name) {
        return ClientCommandManager.literal(name);
    }

    public static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> arg(String name, ArgumentType<T> type) {
        return ClientCommandManager.argument(name, type);
    }

    public static void chat(LocalPlayer player, Component text) {
        player.sendSystemMessage(text);
    }

    public static void bar(LocalPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    public static String name(LocalPlayer player) {
        return player.getScoreboardName();
    }

    public static String gameName(LocalPlayer player) {
        return player.getGameProfile().getName();
    }

    public static String profileName(PlayerInfo info) {
        return info.getProfile().getName();
    }

    public static Collection<String> online(ClientPacketListener listener) {
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : listener.getOnlinePlayers()) {
            names.add(profileName(info));
        }
        return names;
    }

    public static String ip(ServerData data) {
        return data.ip;
    }

    public static ClickEvent copy(String value) {
        return new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, value);
    }

    public static ClickEvent run(String command) {
        return new ClickEvent(ClickEvent.Action.RUN_COMMAND, command);
    }

    public static HoverEvent tip(Component text) {
        return new HoverEvent(HoverEvent.Action.SHOW_TEXT, text);
    }
}
