package com.mcqmh.fileshare;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class Approval {
    public enum State {
        PENDING,
        ALLOWED,
        DENIED
    }

    private static final Map<String, State> STATES = new ConcurrentHashMap<>();
    private static final Map<String, Long> STAMP = new ConcurrentHashMap<>();

    private Approval() {
    }

    private static String key(long id, String who) {
        return id + "|" + who;
    }

    public static State state(long id, String who) {
        State state = STATES.get(key(id, who));
        return state == null ? State.PENDING : state;
    }

    public static boolean pending(long id, String who) {
        String key = key(id, who);
        if (!STATES.containsKey(key)) {
            STATES.put(key, State.PENDING);
            STAMP.put(key, System.currentTimeMillis());
            return true;
        }
        return false;
    }

    public static void allow(long id, String who) {
        String key = key(id, who);
        STATES.put(key, State.ALLOWED);
        STAMP.remove(key);
    }

    public static void deny(long id, String who) {
        String key = key(id, who);
        STATES.put(key, State.DENIED);
        STAMP.remove(key);
    }

    public static boolean expired(long id, String who, long millis) {
        Long stamp = STAMP.get(key(id, who));
        return stamp != null && System.currentTimeMillis() - stamp > millis;
    }

    public static void clear(long id) {
        String prefix = id + "|";
        STATES.entrySet().removeIf(entry -> entry.getKey().startsWith(prefix));
        STAMP.entrySet().removeIf(entry -> entry.getKey().startsWith(prefix));
    }

    public static void clear(long id, String who) {
        STATES.remove(key(id, who));
        STAMP.remove(key(id, who));
    }
}
