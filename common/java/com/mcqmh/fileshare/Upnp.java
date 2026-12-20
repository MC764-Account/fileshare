package com.mcqmh.fileshare;

import java.io.ByteArrayInputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.xml.parsers.DocumentBuilderFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class Upnp {
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "fileshare-upnp");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<Integer, Service> MAPPINGS = new ConcurrentHashMap<>();

    private static volatile String externalIp;
    private static volatile boolean done;
    private static volatile int requestedPort = -1;

    private Upnp() {
    }

    private static final class Service {
        final String type;
        final String control;

        Service(String type, String control) {
            this.type = type;
            this.control = control;
        }
    }

    private static final class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }

        boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    public static void prewarm(int port) {
        if (done && requestedPort == port) {
            return;
        }
        requestedPort = port;
        externalIp = null;
        done = false;
        POOL.submit(() -> run(port));
    }

    public static String externalIp(int port) {
        if (!done || requestedPort != port) {
            prewarm(port);
        }
        long deadline = System.currentTimeMillis() + 2000L;
        while (!done && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(40L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return externalIp;
    }

    public static boolean isMapped(int port) {
        return MAPPINGS.containsKey(port);
    }

    public static void removeAll() {
        for (Map.Entry<Integer, Service> entry : MAPPINGS.entrySet()) {
            Service service = entry.getValue();
            call(service, "DeletePortMapping",
                    "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + entry.getKey()
                            + "</NewExternalPort><NewProtocol>TCP</NewProtocol>");
        }
        MAPPINGS.clear();
    }

    private static void run(int port) {
        try {
            String internal = Net.defaultRoute();
            if (internal == null) {
                return;
            }
            for (String location : discover()) {
                Service service = describe(location);
                if (service == null) {
                    continue;
                }
                Reply address = call(service, "GetExternalIPAddress", "");
                if (!address.ok()) {
                    continue;
                }
                String ip = value(address.body, "NewExternalIPAddress");
                if (!Net.isIpv4(ip)) {
                    continue;
                }
                Reply mapping = call(service, "AddPortMapping",
                        "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + port
                                + "</NewExternalPort><NewProtocol>TCP</NewProtocol><NewInternalPort>" + port
                                + "</NewInternalPort><NewInternalClient>" + internal
                                + "</NewInternalClient><NewEnabled>1</NewEnabled>"
                                + "<NewPortMappingDescription>FileShare</NewPortMappingDescription>"
                                + "<NewLeaseDuration>0</NewLeaseDuration>");
                if (!mapping.ok()) {
                    continue;
                }
                MAPPINGS.put(port, service);
                externalIp = ip;
                return;
            }
        } catch (Exception ignored) {
        } finally {
            done = true;
        }
    }

    private static List<String> discover() {
        List<String> locations = new ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1100);
            String search = "M-SEARCH * HTTP/1.1\r\n"
                    + "HOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\n"
                    + "MX: 1\r\n"
                    + "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n";
            byte[] payload = search.getBytes(StandardCharsets.UTF_8);
            socket.send(new DatagramPacket(payload, payload.length, InetAddress.getByName("239.255.255.250"), 1900));
            long deadline = System.currentTimeMillis() + 1300L;
            byte[] buffer = new byte[4096];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String text = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                for (String line : text.split("\r\n")) {
                    if (!line.toLowerCase(Locale.ROOT).startsWith("location:")) {
                        continue;
                    }
                    String value = line.substring(9).trim();
                    if (acceptable(value) && !locations.contains(value)) {
                        locations.add(value);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return locations;
    }

    private static boolean acceptable(String location) {
        try {
            URI uri = URI.create(location);
            String host = uri.getHost();
            String scheme = uri.getScheme();
            return host != null && scheme != null && scheme.startsWith("http") && Net.isIpv4(host);
        } catch (Exception e) {
            return false;
        }
    }

    private static Service describe(String location) {
        try {
            String xml = get(location);
            if (xml == null) {
                return null;
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document document = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeList services = document.getElementsByTagName("service");
            Service fallback = null;
            for (int i = 0; i < services.getLength(); i++) {
                Element element = (Element) services.item(i);
                String type = child(element, "serviceType");
                String control = child(element, "controlURL");
                if (type.isEmpty() || control.isEmpty()) {
                    continue;
                }
                String resolved = URI.create(location).resolve(control).toString();
                if (type.contains("WANIPConnection")) {
                    return new Service(type, resolved);
                }
                if (fallback == null && type.contains("WANPPPConnection")) {
                    fallback = new Service(type, resolved);
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    private static String child(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        if (list.getLength() == 0) {
            return "";
        }
        String text = list.item(0).getTextContent();
        return text == null ? "" : text.trim();
    }

    private static Reply call(Service service, String action, String args) {
        String envelope = "<?xml version=\"1.0\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action
                + " xmlns:u=\"" + service.type + "\">" + args + "</u:" + action + "></s:Body></s:Envelope>";
        try {
            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(URI.create(service.control))
                    .timeout(Duration.ofSeconds(3L))
                    .header("Content-Type", "text/xml; charset=\"utf-8\"")
                    .header("SOAPAction", "\"" + service.type + "#" + action + "\"")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(envelope, StandardCharsets.UTF_8))
                    .build();
            java.net.http.HttpResponse<String> response = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2L))
                    .build()
                    .send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        } catch (Exception e) {
            return new Reply(-1, "");
        }
    }

    private static String get(String location) {
        try {
            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(URI.create(location))
                    .timeout(Duration.ofSeconds(3L))
                    .GET()
                    .build();
            java.net.http.HttpResponse<String> response = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2L))
                    .build()
                    .send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 ? response.body() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String value(String body, String tag) {
        if (body == null) {
            return "";
        }
        String open = "<" + tag + ">";
        String close = "</" + tag + ">";
        int start = body.indexOf(open);
        if (start < 0) {
            return "";
        }
        int from = start + open.length();
        int end = body.indexOf(close, from);
        if (end < 0) {
            return "";
        }
        return body.substring(from, end).trim();
    }

    public static String gameServerAddress() {
        try {
            Minecraft client = Minecraft.getInstance();
            ClientPacketListener listener = client.getConnection();
            if (listener == null) {
                return "";
            }
            ServerData data = listener.getServerData();
            return data == null ? "" : Compat.ip(data);
        } catch (Exception e) {
            return "";
        }
    }
}
