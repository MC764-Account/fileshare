package com.mcqmh.fileshare;

import java.math.BigInteger;
import java.util.Locale;

public final class ShareCode {
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int LENGTH = 20;
    private static final int VERSION = 1;

    private ShareCode() {
    }

    public static final class Info {
        public final int a;
        public final int b;
        public final int c;
        public final int d;
        public final int port;
        public final long id;

        public Info(int a, int b, int c, int d, int port, long id) {
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.port = port;
            this.id = id;
        }

        public String host() {
            return a + "." + b + "." + c + "." + d;
        }
    }

    public static String encode(byte[] ip, int port, long id) {
        byte[] data = new byte[12];
        data[0] = (byte) (VERSION << 4);
        data[1] = ip[0];
        data[2] = ip[1];
        data[3] = ip[2];
        data[4] = ip[3];
        data[5] = (byte) (port >>> 8);
        data[6] = (byte) port;
        long value = id & 0xFFFFFFFFFFL;
        data[7] = (byte) (value >>> 32);
        data[8] = (byte) (value >>> 24);
        data[9] = (byte) (value >>> 16);
        data[10] = (byte) (value >>> 8);
        data[11] = (byte) value;
        int sum = 0;
        for (byte item : data) {
            sum += item & 0xFF;
        }
        BigInteger bits = new BigInteger(1, data).shiftLeft(4).or(BigInteger.valueOf(sum & 0xF));
        char[] out = new char[LENGTH];
        BigInteger mask = BigInteger.valueOf(31L);
        for (int i = LENGTH - 1; i >= 0; i--) {
            out[i] = ALPHABET[bits.and(mask).intValue()];
            bits = bits.shiftRight(5);
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) {
            if (i > 0 && i % 5 == 0) {
                builder.append('-');
            }
            builder.append(out[i]);
        }
        return builder.toString();
    }

    public static Info decode(String code) {
        if (code == null) {
            return null;
        }
        String plain = code.replace("-", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
        if (plain.length() != LENGTH) {
            return null;
        }
        BigInteger bits = BigInteger.ZERO;
        for (int i = 0; i < LENGTH; i++) {
            int digit = digit(plain.charAt(i));
            if (digit < 0) {
                return null;
            }
            bits = bits.shiftLeft(5).or(BigInteger.valueOf(digit));
        }
        int sum = bits.and(BigInteger.valueOf(0xFL)).intValue();
        byte[] raw = bits.shiftRight(4).toByteArray();
        byte[] data = new byte[12];
        int copy = Math.min(raw.length, 12);
        System.arraycopy(raw, raw.length - copy, data, 12 - copy, copy);
        int calc = 0;
        for (byte item : data) {
            calc += item & 0xFF;
        }
        if ((calc & 0xF) != sum) {
            return null;
        }
        if (((data[0] & 0xFF) >> 4) != VERSION) {
            return null;
        }
        int port = ((data[5] & 0xFF) << 8) | (data[6] & 0xFF);
        long id = ((long) (data[7] & 0xFF) << 32)
                | ((long) (data[8] & 0xFF) << 24)
                | ((long) (data[9] & 0xFF) << 16)
                | ((long) (data[10] & 0xFF) << 8)
                | (long) (data[11] & 0xFF);
        return new Info(data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, data[4] & 0xFF, port, id);
    }

    private static int digit(char ch) {
        if (ch == 'O') {
            return 0;
        }
        if (ch == 'I' || ch == 'L') {
            return 1;
        }
        if (ch == 'U') {
            return 27;
        }
        for (int i = 0; i < ALPHABET.length; i++) {
            if (ALPHABET[i] == ch) {
                return i;
            }
        }
        return -1;
    }
}
