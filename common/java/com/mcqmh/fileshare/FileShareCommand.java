package com.mcqmh.fileshare;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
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
        dispatcher.register(Compat.lit("sharefiles")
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
                .then(Compat.lit("list").executes(FileShareCommand::list))
                .then(Compat.lit("deny")
                        .then(Compat.arg("player", StringArgumentType.word())
                                .then(Compat.arg("file", StringArgumentType.greedyString())
                                        .executes(context -> policy(context, false)))))
                .then(Compat.lit("allow")
                        .then(Compat.arg("player", StringArgumentType.word())
                                .then(Compat.arg("file", StringArgumentType.greedyString())
                                        .executes(context -> policy(context, true)))))
                .then(action("pause"))
                .then(action("resume"))
                .then(action("cancel")));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> action(String name) {
        return Compat.lit(name)
                .then(Compat.arg("target", StringArgumentType.word())
                        .suggests(FileShareCommand::suggestTarget)
                        .executes(context -> run(context, name))
                        .then(Compat.arg("rest", StringArgumentType.greedyString())
                                .suggests(FileShareCommand::suggestRest)
                                .executes(context -> run(context, name))));
    }

    private static CompletableFuture<Suggestions> suggestTarget(CommandContext<FabricClientCommandSource> context,
                                                                SuggestionsBuilder builder) {
        String text = builder.getRemaining();
        for (String option : targetOptions(text)) {
            builder.suggest(option);
        }
        return builder.buildFuture();
    }

    static List<String> targetOptions(String text) {
        List<String> options = new ArrayList<>();
        for (String fixed : new String[]{"@a", "@task"}) {
            if (starts(fixed, text)) {
                options.add(fixed);
            }
        }
        for (String player : players()) {
            if (starts(player, text)) {
                options.add(player);
            }
        }
        return options;
    }

    private static CompletableFuture<Suggestions> suggestRest(CommandContext<FabricClientCommandSource> context,
                                                              SuggestionsBuilder builder) {
        String target = StringArgumentType.getString(context, "target");
        String text = builder.getRemaining();
        List<String> options = new ArrayList<>();
        if (!target.equalsIgnoreCase("@a") && !target.equalsIgnoreCase("@task")) {
            if (starts("in:", text)) {
                options.add("in:");
            }
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.startsWith("in:")) {
                String prefix = text.substring(3).trim();
                for (String name : TransferClient.names(target)) {
                    if (starts(name, prefix)) {
                        options.add("in:" + name);
                    }
                }
            }
        }
        for (String option : options) {
            builder.suggest(option);
        }
        return builder.buildFuture();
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
                list.remove(Compat.gameName(self));
                list.remove(Compat.name(self));
            }
        } catch (Throwable ignored) {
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
        String mode = null;
        String player = null;
        String[] tokens = raw.trim().split("\\s+");
        if (tokens.length >= 3) {
            String penultimate = tokens[tokens.length - 2];
            if (penultimate.equalsIgnoreCase("allow") || penultimate.equalsIgnoreCase("deny")) {
                mode = penultimate.toLowerCase(Locale.ROOT);
                player = tokens[tokens.length - 1];
                String[] pathTokens = java.util.Arrays.copyOfRange(tokens, 0, tokens.length - 2);
                raw = String.join(" ", pathTokens);
            }
        }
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
            if (mode != null && player != null) {
                if (mode.equals("allow")) {
                    Approval.allow(entry.id, player);
                } else {
                    Approval.deny(entry.id, player);
                    HttpFileServer.abort(entry.id, player);
                }
            }
            source.sendFeedback(Component.literal(entry.name() + " is shared.Key:")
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

    private static int list(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        List<Queue.Item> items = Queue.all();
        if (items.isEmpty()) {
            source.sendFeedback(Component.literal(Msg.NO_TASKS));
            return 0;
        }
        for (int i = items.size() - 1; i >= 0; i--) {
            Queue.Item item = items.get(i);
            String owner = item.owner.isEmpty() ? "?" : item.owner;
            String name = item.name.isEmpty() ? "?" : item.name;
            source.sendFeedback(Component.literal(item.number + ". " + owner + " : " + name
                    + "  " + (item.getting ? "getting" : "waiting")));
        }
        return 1;
    }

    private static int policy(CommandContext<FabricClientCommandSource> context, boolean allow) {
        FabricClientCommandSource source = context.getSource();
        String player = StringArgumentType.getString(context, "player");
        String file = StringArgumentType.getString(context, "file");
        ShareRegistry.Entry found = null;
        for (ShareRegistry.Entry entry : ShareRegistry.all()) {
            if (Wild.match(file, entry.name()) || Wild.match(file, entry.path)) {
                found = entry;
                break;
            }
        }
        if (found == null) {
            source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, file)));
            return 0;
        }
        if (allow) {
            Approval.allow(found.id, player);
            source.sendFeedback(Component.literal("Allowed " + player + " to get " + found.name() + "."));
        } else {
            Approval.deny(found.id, player);
            HttpFileServer.abort(found.id, player);
            source.sendFeedback(Component.literal("Denied " + player + " on " + found.name() + "."));
        }
        return 1;
    }

    private static int run(CommandContext<FabricClientCommandSource> context, String action) {
        FabricClientCommandSource source = context.getSource();
        String target = StringArgumentType.getString(context, "target");
        String rest = "";
        try {
            rest = StringArgumentType.getString(context, "rest").trim();
        } catch (Exception ignored) {
        }
        if (target.equalsIgnoreCase("@a")) {
            int count = 0;
            if (action.equals("pause")) {
                count = TransferClient.pauseAll();
            } else if (action.equals("resume")) {
                count = TransferClient.resumeAll();
            } else {
                count = TransferClient.stopAll();
            }
            if (count == 0) {
                source.sendFeedback(Component.literal(Msg.NOTHING_DOWNLOADING));
                return 0;
            }
            String message = action.equals("pause") ? Msg.ALL_PAUSED : action.equals("resume") ? Msg.ALL_RESUMED : Msg.ALL_CANCELLED;
            source.sendFeedback(Component.literal(message));
            return 1;
        }
        if (target.equalsIgnoreCase("@task")) {
            if (rest.isEmpty() || !rest.chars().allMatch(Character::isDigit)) {
                source.sendFeedback(Component.literal(Msg.BAD_SELECTOR));
                return 0;
            }
            Queue.Item item = Queue.byNumber(Integer.parseInt(rest));
            if (item == null || item.name.isEmpty()) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK_NUMBER, rest)));
                return 0;
            }
            String tag = item.number + " (" + item.name + ")";
            if (action.equals("pause")) {
                if (TransferClient.pauseIn(item.owner, item.name) == 0) {
                    source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, item.name)));
                    return 0;
                }
                source.sendFeedback(Component.literal("Task " + tag + " paused."));
                return 1;
            }
            if (action.equals("resume")) {
                if (TransferClient.resumeIn(item.owner, item.name) == 0) {
                    source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, item.name)));
                    return 0;
                }
                source.sendFeedback(Component.literal("Task " + tag + " resumed."));
                return 1;
            }
            item.cancelled = true;
            Queue.remove(item);
            TransferClient.stopIn(item.owner, item.name);
            source.sendFeedback(Component.literal("Task " + tag + " cancelled."));
            return 1;
        }
        if (!rest.toLowerCase(Locale.ROOT).startsWith("in:")) {
            source.sendFeedback(Component.literal(Msg.BAD_SELECTOR));
            return 0;
        }
        String file = rest.substring(3).trim();
        if (file.isEmpty()) {
            source.sendFeedback(Component.literal(Msg.BAD_SELECTOR));
            return 0;
        }
        if (action.equals("pause")) {
            int state = TransferClient.pauseIn(target, file);
            if (state == 0) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, target + " in:" + file)));
                return 0;
            }
            if (state == 2) {
                source.sendFeedback(Component.literal(String.format(Msg.PAUSE_ALREADY, file)));
                return 1;
            }
            return 1;
        }
        if (action.equals("resume")) {
            if (TransferClient.resumeIn(target, file) == 0) {
                source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, target + " in:" + file)));
                return 0;
            }
            return 1;
        }
        if (TransferClient.stopIn(target, file) == 0) {
            source.sendFeedback(Component.literal(String.format(Msg.NO_TASK, target + " in:" + file)));
            return 0;
        }
        return 1;
    }
}
