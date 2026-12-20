package com.mcqmh.fileshare;

import java.util.Locale;

public final class Wild {
    private Wild() {
    }

    public static boolean match(String pattern, String text) {
        if (pattern == null || text == null) {
            return false;
        }
        String value = pattern.trim();
        if (value.isEmpty() || value.equals("*")) {
            return true;
        }
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else if (c == '?') {
                regex.append('.');
            } else {
                regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return text.matches("(?is)" + regex);
    }

    public static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
