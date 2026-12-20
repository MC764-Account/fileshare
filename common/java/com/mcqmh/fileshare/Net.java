package com.mcqmh.fileshare;

import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

public final class Net {
    private Net() {
    }

    public static final class Candidate {
        public final String name;
        public final String ip;

        public Candidate(String name, String ip) {
            this.name = name;
            this.ip = ip;
        }
    }

    public static List<Candidate> candidates() {
        List<Candidate> list = new ArrayList<>();
        try {
            for (NetworkInterface card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!card.isUp() || card.isLoopback() || ignored(card)) {
                    continue;
                }
                for (InetAddress address : Collections.list(card.getInetAddresses())) {
                    if (address instanceof Inet4Address && isPrivate(address)
                            && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                        String display = card.getDisplayName();
                        String label = display == null || display.isEmpty() || display.equals(card.getName())
                                ? card.getName() : card.getName() + "/" + display;
                        list.add(new Candidate(label, address.getHostAddress()));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static String pick() {
        String override = Config.advertiseIp == null ? "" : Config.advertiseIp.trim();
        if (isIpv4(override)) {
            return override;
        }
        SocketAddress remote = null;
        try {
            remote = remoteAddress();
        } catch (Throwable ignored) {
        }
        if (remote instanceof InetSocketAddress address && isPrivate(address.getAddress())) {
            String local = localFor(address.getAddress());
            if (local != null) {
                return local;
            }
        }
        String tunnel = tunnel();
        if (tunnel != null) {
            return tunnel;
        }
        String external = Upnp.externalIp(HttpFileServer.port());
        if (external != null) {
            return external;
        }
        String route = defaultRoute();
        if (route != null) {
            return route;
        }
        List<Candidate> list = candidates();
        if (!list.isEmpty()) {
            return list.get(0).ip;
        }
        return "127.0.0.1";
    }

    public static String tunnel() {
        try {
            for (NetworkInterface card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!card.isUp() || card.isLoopback() || ignored(card) || !isTunnel(card)) {
                    continue;
                }
                for (InetAddress address : Collections.list(card.getInetAddresses())) {
                    if (address instanceof Inet4Address && isPrivate(address)
                            && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        List<Candidate> list = candidates();
        if (list.size() < 2) {
            return null;
        }
        Set<String> subnets = new HashSet<>();
        for (Candidate candidate : list) {
            subnets.add(subnet(candidate.ip));
        }
        if (subnets.size() < 2) {
            return null;
        }
        for (Candidate candidate : list) {
            byte[] bytes = parse(candidate.ip);
            if (bytes == null) {
                continue;
            }
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            if (first == 172 && second >= 16 && second <= 31) {
                return candidate.ip;
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return candidate.ip;
            }
        }
        return null;
    }

    private static boolean ignored(NetworkInterface card) {
        String text = card.getName().toLowerCase(Locale.ROOT);
        String[] keys = {"docker", "br-", "veth", "virbr", "vmnet", "vboxnet", "lxc", "cni", "flannel", "kube"};
        for (String key : keys) {
            if (text.startsWith(key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTunnel(NetworkInterface card) {
        String text = (card.getName() + " " + card.getDisplayName()).toLowerCase(Locale.ROOT);
        String[] keys = {"easytier", "terracotta", "tailscale", "zerotier", "radmin", "hamachi",
                "wireguard", "wintun", "openvpn", "tun", "tap", "vpn"};
        for (String key : keys) {
            if (text.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static String subnet(String ip) {
        byte[] bytes = parse(ip);
        if (bytes == null) {
            return ip;
        }
        return (bytes[0] & 0xFF) + "." + (bytes[1] & 0xFF);
    }

    public static SocketAddress remoteAddress() {
        try {
            Minecraft client = Minecraft.getInstance();
            ClientPacketListener listener = client.getConnection();
            if (listener == null) {
                return null;
            }
            return listener.getConnection().getRemoteAddress();
        } catch (Throwable e) {
            return null;
        }
    }

    public static String localFor(InetAddress remote) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(remote, 53);
            InetAddress local = socket.getLocalAddress();
            if (local != null && !local.isAnyLocalAddress()) {
                return local.getHostAddress();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String defaultRoute() {
        try {
            return localFor(InetAddress.getByName("1.1.1.1"));
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isPrivate(InetAddress address) {
        if (address == null) {
            return false;
        }
        if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
        }
        return false;
    }

    public static boolean isIpv4(String text) {
        if (text == null) {
            return false;
        }
        String[] parts = text.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            try {
                int value = Integer.parseInt(part);
                if (value < 0 || value > 255) {
                    return false;
                }
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    public static byte[] parse(String text) {
        if (!isIpv4(text)) {
            return null;
        }
        String[] parts = text.split("\\.");
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            out[i] = (byte) Integer.parseInt(parts[i]);
        }
        return out;
    }
}
