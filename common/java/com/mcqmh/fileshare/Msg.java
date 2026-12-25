package com.mcqmh.fileshare;

import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

public final class Msg {
    public static final String SUCCESS_HEAD = "File is public. Here's the share code:";
    public static final String FAIL = "Sharing Failed!";
    public static final String TOO_BIG = "You can not share this file because it is bigger than 10 GB.";
    public static final String PAUSE = "Pause. Shares are kept.";
    public static final String STOP = "Stop. Shares are cleared.";
    public static final String BAD_CODE = "Invalid share code.";
    public static final String NOT_SHARED = "Cannot find the share.";
    public static final String NO_FILE = "File not found.";
    public static final String CONNECTING = "Connecting...";
    public static final String DOWNLOAD_FAIL = "Download Failed!";
    public static final String DOWNLOAD_DONE = "File saved: %s";
    public static final String BAD_DIR = "Invalid directory.";
    public static final String SERVER_FAIL = "File transfer assistant is unavailable.";
    public static final String NO_PLAYER = "Could not send the invite.";
    public static final String SENT = "Invite sent to %s.";
    public static final String GETTING = "%s is getting %s from you.";
    public static final String DOWNLOADING = "Downloading \"%s\"...";
    public static final String CANCELLED = "%s cancelled the share of %s.";
    public static final String WAITING = "Waiting for %s's agree...";
    public static final String DECLINED = "%s declined to send you %s.";
    public static final String TIMEOUT = "%s didn't respond to your request for %s.";
    public static final String OWNER = "The owner";
    public static final String RESUME = "Resume. Shares are served again.";
    public static final String IP_SET = "Advertised address: %s:%s";
    public static final String IP_AUTO = "Automatic address. Advertised: %s:%s";
    public static final String IP_BAD = "Invalid IPv4 address.";
    public static final String PAUSE_ONE = "Pause. %s is not served now.";
    public static final String RESUME_ONE = "Resume. %s is served again.";
    public static final String STOP_ONE = "Stop. %s is no longer shared.";
    public static final String PAUSE_IN = "Pause. %s stopped at %s.";
    public static final String RESUME_IN = "Resume. %s continues.";
    public static final String STOP_IN = "Stop. %s cancelled.";
    public static final String NO_TASK = "Nothing matches %s.";
    public static final String NO_TASK_NUMBER = "No task %s.";
    public static final String NO_TASKS = "No tasks are being downloaded.";
    public static final String DENIED = "You denied %s.";
    public static final String NOTHING_DOWNLOADING = "Nothing is downloading.";
    public static final String ALL_PAUSED = "All tasks paused.";
    public static final String ALL_RESUMED = "All tasks resumed.";
    public static final String ALL_CANCELLED = "All tasks cancelled.";
    public static final String BAD_SELECTOR = "Use <player> in:<file>, @a or @task <number>.";
    public static final String PAUSE_ALREADY = "%s is already paused.";
    public static final String BAD_TASK = "Use out:<file> or <player> in:<file>.";
    public static final String PAUSED_OWNER = "%s paused the share.";
    public static final String PAUSE_SERVER = "paused";

    private Msg() {
    }

    public static void chat(String text) {
        chat(Component.literal(text));
    }

    public static void chat(Component text) {
        try {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.player != null) {
                    Compat.chat(mc.player, text);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    public static void bar(String text) {
        bar(Component.literal(text));
    }

    public static void bar(Component text) {
        if (!Config.hudVisible && !Keys.peek()) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.player != null) {
                    Compat.bar(mc.player, text);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    public static Component boldRed(String text) {
        return Component.literal(text).withStyle(style -> style
                .withColor(ChatFormatting.RED)
                .withBold(true));
    }

    public static Component green(String text) {
        return Component.literal(text).withStyle(style -> style.withColor(ChatFormatting.GREEN));
    }

    public static Component code(String value) {
        return Component.literal(value).withStyle(style -> style
                .withColor(ChatFormatting.AQUA)
                .withClickEvent(Compat.copy(value))
                .withHoverEvent(Compat.tip(Component.literal("Click to copy"))));
    }

    public static String compactSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + "B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024.0 && unit < units.length - 1) {
            value /= 1024.0;
            unit++;
        }
        String pattern = value >= 100.0 ? "%.0f%s" : value >= 10.0 ? "%.1f%s" : "%.2f%s";
        return String.format(Locale.ROOT, pattern, value, units[unit]);
    }

    public static String size(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024.0 && unit < units.length - 1) {
            value /= 1024.0;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}
