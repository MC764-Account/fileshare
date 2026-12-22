package com.mcqmh.fileshare;

import java.util.ArrayList;
import java.util.List;

public final class Queue {
    public static final class Item {
        public final int number;
        public volatile String name = "";
        public volatile String owner = "";
        public volatile boolean getting;
        public volatile boolean cancelled;

        Item(int number) {
            this.number = number;
        }
    }

    private static final List<Item> ITEMS = new ArrayList<>();
    private static int seq;

    private Queue() {
    }

    public static synchronized Item add() {
        if (ITEMS.isEmpty()) {
            seq = 0;
        }
        Item item = new Item(++seq);
        ITEMS.add(item);
        return item;
    }

    public static synchronized void remove(Item item) {
        ITEMS.remove(item);
        if (ITEMS.isEmpty()) {
            seq = 0;
        }
    }

    public static synchronized List<Item> all() {
        return new ArrayList<>(ITEMS);
    }

    public static synchronized int size() {
        return ITEMS.size();
    }

    public static synchronized int rank(Item item) {
        int index = ITEMS.indexOf(item);
        return index < 0 ? 0 : index + 1;
    }

    public static synchronized Item byNumber(int number) {
        for (Item item : ITEMS) {
            if (item.number == number) {
                return item;
            }
        }
        return null;
    }
}
