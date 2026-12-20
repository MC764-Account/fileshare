package com.mcqmh.fileshare;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

public final class FileShareCommand {
    private FileShareCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(Compat.lit("fileshare")
                .then(Compat.lit("share")
                        .then(Compat.arg("path", StringArgumentType.greedyString())
                                .executes(FileShareCommand::share)))
                .then(Compat.lit("get")
                        .then(Compat.arg("code", StringArgumentType.string())
                                .executes(FileShareCommand::getDefault)
                                .then(Compat.arg("dir", StringArgumentType.greedyString())
                                        .executes(FileShareCommand::getTo))))
                .then(Compat.lit("tell")
                        .then(Compat.arg("player", StringArgumentType.string())
                                .executes(FileShareCommand::tellLatest)
                                .then(Compat.arg("target", StringArgumentType.greedyString())
                                        .executes(FileShareCommand::tellTarget))))
                .then(Compat.lit("ip")
                        .then(Compat.lit("auto").executes(context -> setIp(context, "")))
                        .then(Compat.arg("address", StringArgumentType.word())
                                .executes(context -> setIp(context, StringArgumentType.getString(context, "address")))))
                .then(Compat.lit("status").executes(FileShareCommand::status))
                .then(Compat.lit("pause")
                        .executes(FileShareCommand::pause)
                        .then(task().executes(FileShareCommand::pauseTask)))
                .then(Compat.lit("resume")
                        .executes(FileShareCommand::resume)
                        .then(task().executes(FileShareCommand::resumeTask)))
                .then(Compat.lit("stop")
                        .executes(FileShareCommand::stop)
                        .then(task().executes(FileShareCommand::stopTask))));
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, String> task() {
        return Compat.arg("task", StringArgumentType.greedyString())
                .suggests(FileShareCommand::suggestTask);
    }

    private static CompletableFuture<Suggestions> suggestTask(CommandContext<FabricClientCommandSource> context,
                                                              SuggestionsBuilder builder) {
        for (String option : taskOptions(builder.getRemaining())) {
            builder.suggest(option);
        }
        return builder.buildFuture();
    }

    static List<String> taskOptions(String rest) {
        List<String> options = new ArrayList<>();
        String text = rest;
        int space = text.indexOf(' ');
        if (space < 0) {
            if (starts("out:", text) && !text.equalsIgnoreCase("out:")) {
                options.add("out:");
            }
            if (text.toLowerCase(Locale.ROOT).startsWith("out:")) {
                String prefix = text.substring(4);
                for (ShareRegistry.Entry entry : ShareRegistry.all()) {
                    if (starts(entry.name(), prefix)) {
                        options.add("out:" + entry.name());
                    }
                }
                return options;
            }
            for (String player : players()) {
                if (starts(player, text)) {
                    options.add(player);
                }
            }
            return options;
        }
        String player = text.substring(0, space);
        String tail = text.substring(space + 1);
        if (tail.isEmpty()) {
            options.add(player + " in:");
            return options;
        }
        String lower = tail.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("in:")) {
            if (starts("in:", tail)) {
                options.add(player + " in:");
            }
            return options;
        }
        String prefix = tail.substring(3).trim();
        for (String name : TransferClient.names(player)) {
            if (starts(name, prefix)) {
                options.add(player + " in:" + name);
            }
        }
        return options;
    }

    private static boolean starts(String value, String prefix) {
        return prefix.isEmpty() || value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static List<String> players() {
        List<String> list = new ArrayList<>();
        try {
            Minecraft client = Minecraft.getInstance();
            ClientPacketListener listener = client.getConnection();
            if (listener == null) {
                return list;
            }
            for (String name : Compat.online(listener)) {
                if (!name.isEmpty() && !list.contains(name)) {
                    list.add(name);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            LocalPlayer self = Minecraft.getInstance().player;
            if (self != null) {
                String name = Compat.gameName(self);
                if (!name.isEmpty() && !list.contains(name)) {
                    list.add(name);
                }
            }
        } catch (Throwable ignored) {
        }
        for (String owner : TransferClient.owners()) {
            if (!list.contains(owner)) {
                list.add(owner);
            }
        }
        return list;
    }

    private static int share(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        if (Config.paused) {
            source.sendFeedback(Component.literal(Msg.PAUSE));
            return 0;
        }
        String raw = StringArgumentType.getString(context, "path");
        Path target = ShareRegistry.resolve(raw);
        if (target == null || !Files.isRegularFile(target)) {
            source.sendFeedback(Component.literal(Msg.NO_FILE));
            return 0;
        }
        if (!HttpFileServer.running() && !HttpFileServer.start()) {
            source.sendFeedback(Component.literal(Msg.SERVER_FAIL));
            return 0;
        }
        try {
            ShareRegistry.Entry entry = ShareRegistry.add(raw, "", HttpFileServer.port());
            if (entry == null) {
                source.sendFeedback(Component.literal(Msg.FAIL));
                return 0;
            }
            ShareRegistry.retarget(entry, Net.pick(), HttpFileServer.port());
            ShareRegistry.setPaused(ShareRegistry.byId(entry.id), false);
            source.sendFeedback(Component.literal(Msg.SUCCESS_HEAD)
                    .append(Component.literal("\n"))
                    .append(Msg.code(ShareRegistry.codeOf(entry))));
            return 1;
        } catch (ShareRegistry.TooBigException e) {
            source.sendFeedback(Component.literal(Msg.TOO_BIG));
        } catch (Exception e) {
            source.sendFeedback(Component.literal(Msg.FAIL));
        }
        return 0;
    }

    private static int getDefault(CommandContext<FabricClientCommandSource> context) {
        return runGet(context, FileShareMod.defaultDownloadDir());
    }

    private static int getTo(CommandContext<FabricClientCommandSource> context) {
        Path dir = ShareRegistry.resolve(StringArgumentType.getString(context, "dir"));
        if (dir == null) {
            context.getSource().sendFeedback(Component.literal(Msg.BAD_DIR));
            return 0;
        }
        return runGet(context, dir);
    }

    private static int runGet(CommandContext<FabricClientCommandSource> context, Path dir) {
        FabricClientCommandSource source = context.getSource();
        ShareCode.Info info = ShareCode.decode(StringArgumentType.getString(context, "code"));
        if (info == null) {
            source.sendFeedback(Msg.boldRed(Msg.BAD_CODE));
            return 0;
        }
        TransferClient.start(info, dir);
        return 1;
    }

    private static int tellLatest(CommandContext<FabricClientCommandSource> context) {
        return tell(context, newest());
    }

    private static int tellTarget(CommandContext<FabricClientCommandSource> context) {
        return tell(context, ShareRegistry.byTarget(StringArgumentType.getString(context, "target")));
    }

    private static int tell(CommandContext<FabricClientCommandSource> context, ShareRegistry.Entry entry) {
        FabricClientCommandSource source = context.getSource();
        if (entry == null) {
            source.sendFeedback(Component.literal(Msg.NOT_SHARED));
            return 0;
        }
        String player = StringArgumentType.getString(context, "player");
        if (!Invite.send(player, entry)) {
            source.sendFeedback(Component.literal(Msg.NO_PLAYER));
            return 0;
        }
        source.sendFeedback(Component.literal(String.format(Msg.SENT, player)));
        return 1;
    }

    private static ShareRegistry.Entry newest() {
        ShareRegistry.Entry latest = null;
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            if (latest == null || entry.addedAt > latest.addedAt) {
                latest = entry;
            }
        }
        return latest;
    }

    private static int setIp(CommandContext<FabricClientCommandSource> context, String value) {
        FabricClientCommandSource source = context.getSource();
        if (!value.isEmpty() && !Net.isIpv4(value)) {
            source.sendFeedback(Component.literal(Msg.IP_BAD));
            return 0;
        }
        Config.advertiseIp = value;
        Config.save();
        String host = Net.pick();
        ShareRegistry.retargetAll(host, HttpFileServer.port());
        source.sendFeedback(Component.literal(String.format(value.isEmpty() ? Msg.IP_AUTO : Msg.IP_SET,
                host, HttpFileServer.port())));
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            source.sendFeedback(Component.literal(entry.name() + "  ")
                    .append(Msg.code(ShareRegistry.codeOf(entry))));
        }
        return 1;
    }

    private static int status(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        int port = HttpFileServer.port();
        int pausedCount = 0;
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            if (entry.paused) {
                pausedCount++;
            }
        }
        List<Net.Candidate> candidates = Net.candidates();
        StringBuilder list = new StringBuilder();
        for (Net.Candidate candidate : candidates) {
            if (list.length() > 0) {
                list.append(", ");
            }
            list.append(candidate.name).append(' ').append(candidate.ip);
        }
        String game = Upnp.gameServerAddress();
        String report = "Shared files: " + ShareRegistry.all().size()
                + (pausedCount == 0 ? "" : " (" + pausedCount + " paused)")
                + (Config.paused ? ", serving paused" : "")
                + "\nPort: " + port + ", router mapping: " + (Upnp.isMapped(port) ? "yes" : "no")
                + "\nAdvertised: " + Net.pick() + ":" + port
                + "\nGame link: " + (game.isEmpty() ? "single player" : game)
                + "\nCandidates: " + (list.length() == 0 ? "none" : list.toString());
        source.sendFeedback(Component.literal(report));
        return 1;
    }

    private static final class Task {
        final boolean out;
        final String player;
        final String file;

        Task(boolean out, String player, String file) {
            this.out = out;
            this.player = player;
            this.file = file;
        }
    }

    private static Task task(String raw) {
        String value = raw == null ? "" : raw.trim();
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("out:")) {
            String file = value.substring(4).trim();
            return file.isEmpty() ? null : new Task(true, "", file);
        }
        int marker = lower.indexOf(" in:");
        if (marker > 0) {
            String player = value.substring(0, marker).trim();
            String file = value.substring(marker + 4).trim();
            if (player.isEmpty() || file.isEmpty()) {
                return null;
            }
            return new Task(false, player, file);
        }
        return null;
    }

    private static List<ShareRegistry.Entry> owned(String file) {
        List<ShareRegistry.Entry> list = new java.util.ArrayList<>();
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            if (Wild.match(file, entry.name()) || Wild.match(file, entry.path)) {
                list.add(entry);
            }
        }
        return list;
    }

    private static int pause(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Config.paused = true;
        HttpFileServer.stop();
        Upnp.removeAll();
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            HttpFileServer.abort(entry.id);
        }
        source.sendFeedback(Component.literal(Msg.PAUSE));
        return 1;
    }

    private static int resume(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Config.paused = false;
        if (!HttpFileServer.start()) {
            Config.paused = true;
            source.sendFeedback(Component.literal(Msg.SERVER_FAIL));
            return 0;
        }
        Upnp.prewarm(HttpFileServer.port());
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            if (entry.paused) {
                ShareRegistry.setPaused(entry, false);
            }
        }
        TransferClient.resumeIn("*", "*");
        source.sendFeedback(Component.literal(Msg.RESUME));
        return 1;
    }

    private static int stop(CommandContext<FabricClientCommandSource> context) {
        Config.paused = true;
        HttpFileServer.stop();
        Upnp.removeAll();
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            ShareRegistry.remove(entry);
            HttpFileServer.abort(entry.id);
        }
        context.getSource().sendFeedback(Component.literal(Msg.STOP));
        return 1;
    }

    private static int pauseTask(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Task task = task(StringArgumentType.getString(context, "task"));
        if (task == null) {
            source.sendFeedback(Component.literal(Msg.BAD_TASK));
            return 0;
        }
        if (!task.out) {
            int state = TransferClient.pauseIn(task.player, task.file);
            if (state == 0) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, task.player + " in:" + task.file)));
                return 0;
            }
            if (state == 2) {
                source.sendFeedback(Component.literal(String.format(Msg.PAUSE_ALREADY, task.file)));
                return 1;
            }
            return 1;
        }
        List<ShareRegistry.Entry> matches = owned(task.file);
        if (matches.isEmpty()) {
            source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, "out:" + task.file)));
            return 0;
        }
        for (ShareRegistry.Entry entry : matches) {
            if (entry.paused) {
                source.sendFeedback(Component.literal(String.format(Msg.PAUSE_ALREADY, entry.name())));
                continue;
            }
            ShareRegistry.setPaused(entry, true);
            HttpFileServer.abort(entry.id);
            source.sendFeedback(Component.literal(String.format(Msg.PAUSE_ONE, entry.name())));
        }
        return 1;
    }

    private static int resumeTask(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Task task = task(StringArgumentType.getString(context, "task"));
        if (task == null) {
            source.sendFeedback(Component.literal(Msg.BAD_TASK));
            return 0;
        }
        if (!task.out) {
            if (TransferClient.resumeIn(task.player, task.file) == 0) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, task.player + " in:" + task.file)));
                return 0;
            }
            return 1;
        }
        List<ShareRegistry.Entry> matches = owned(task.file);
        if (matches.isEmpty()) {
            source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, "out:" + task.file)));
            return 0;
        }
        for (ShareRegistry.Entry entry : matches) {
            ShareRegistry.setPaused(entry, false);
            source.sendFeedback(Component.literal(String.format(Msg.RESUME_ONE, entry.name())));
        }
        return 1;
    }

    private static int stopTask(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Task task = task(StringArgumentType.getString(context, "task"));
        if (task == null) {
            source.sendFeedback(Component.literal(Msg.BAD_TASK));
            return 0;
        }
        if (!task.out) {
            if (TransferClient.stopIn(task.player, task.file) == 0) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, task.player + " in:" + task.file)));
                return 0;
            }
            return 1;
        }
        List<ShareRegistry.Entry> matches = owned(task.file);
        if (matches.isEmpty()) {
            source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, "out:" + task.file)));
            return 0;
        }
        for (ShareRegistry.Entry entry : matches) {
            String name = entry.name();
            ShareRegistry.remove(entry);
            HttpFileServer.abort(entry.id);
            source.sendFeedback(Component.literal(String.format(Msg.STOP_ONE, name)));
        }
        return 1;
    }
}
