package com.app.monitorprocess.service.process;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.NetworkConnection;
import com.app.monitorprocess.models.ProcessInfo;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiPredicate;

/**
 * Phát hiện các cổng liên quan đến SSH:
 * 1) Cổng SSH (đọc từ sshd_config) bị tiến trình khác chiếm.
 * 2) Server SSH "ẩn": cổng LISTEN trả về banner "SSH-" nhưng không phải sshd/dropbear hệ thống.
 * 3) sshd nghe cổng ngoài cấu hình, hoặc ssh client mở cổng (tunnel -L / -D).
 * 4) Kết nối SSH đến từ địa chỉ công cộng.
 */
public final class SshPortDetectionService {

    private static final Set<String> SERVERS = Set.of("sshd", "sshd-session", "sshd-auth", "dropbear");
    private static final int TIMEOUT_MS = 300;

    private final Set<Integer> sshPorts;
    private final BiPredicate<InetAddress, Integer> bannerProbe;
    /** Kết quả dò banner theo "pid:port" - chỉ dò 1 lần, tránh kết nối lại mỗi 3 giây. */
    private final Map<String, Boolean> probeCache = new HashMap<>();

    public SshPortDetectionService() {
        this(readSshPorts(Path.of("/etc/ssh")), SshPortDetectionService::hasSshBanner);
    }

    SshPortDetectionService(Set<Integer> sshPorts, BiPredicate<InetAddress, Integer> bannerProbe) {
        this.sshPorts = sshPorts;
        this.bannerProbe = bannerProbe;
    }

    public Set<Integer> getSshPorts() {
        return sshPorts;
    }

    public synchronized List<AlertLog> check(ProcessInfo process, List<NetworkConnection> connections) {
        // Khóa theo nội dung để IPv4/IPv6 cùng 1 cổng không tạo 2 cảnh báo.
        Map<String, AlertLog> alerts = new LinkedHashMap<>();
        boolean server = isSystemBinary(process) && SERVERS.contains(process.getName());
        boolean client = isSystemBinary(process) && "ssh".equals(process.getName());

        for (NetworkConnection c : connections) {
            int port = c.getLocalPort();

            if ("LISTEN".equals(c.getState())) {
                if (server) {
                    if (!sshPorts.contains(port) && !isX11Forwarding(c)) {
                        add(alerts, process, AlertSeverity.WARNING, "sshd đang nghe cổng " + port
                                + " ngoài cấu hình (port forwarding hoặc sshd chạy riêng)");
                    }
                } else if (client) {
                    add(alerts, process, AlertSeverity.WARNING,
                            "SSH tunnel: ssh client đang mở cổng " + port + " (-L/-D)");
                } else if (process.getPid() != 1) { // PID 1: systemd socket activation (ssh.socket)
                    if (sshPorts.contains(port)) {
                        add(alerts, process, AlertSeverity.CRITICAL, "Cổng SSH " + port
                                + " đang bị tiến trình không phải sshd hệ thống chiếm giữ");
                    } else if (probe(process.getPid(), c)) {
                        add(alerts, process, AlertSeverity.CRITICAL,
                                "Phát hiện server SSH ẩn/không chuẩn ở cổng " + port);
                    }
                }
            } else if (server && "ESTABLISHED".equals(c.getState())
                    && sshPorts.contains(port) && isPublic(c.getRemoteAddress())) {
                add(alerts, process, AlertSeverity.WARNING,
                        "Kết nối SSH từ địa chỉ công cộng " + c.getRemoteAddress() + " vào cổng " + port);
            }
        }
        return new ArrayList<>(alerts.values());
    }

    public synchronized void forgetDeadProcesses(Set<Integer> alivePids) {
        probeCache.keySet().removeIf(
                key -> !alivePids.contains(Integer.parseInt(key.substring(0, key.indexOf(':')))));
    }

    private boolean probe(int pid, NetworkConnection c) {
        return probeCache.computeIfAbsent(pid + ":" + c.getLocalPort(), key -> {
            InetAddress address = parse(c.getLocalAddress());
            if (address == null) {
                return false;
            }
            if (address.isAnyLocalAddress()) {
                address = parse(c.getLocalAddress().contains(":") ? "::1" : "127.0.0.1");
            }
            return bannerProbe.test(address, c.getLocalPort());
        });
    }

    private static void add(Map<String, AlertLog> alerts, ProcessInfo p, AlertSeverity severity, String message) {
        AlertLog alert = new AlertLog();
        alert.setPid(p.getPid());
        alert.setProcessName(p.getName());
        alert.setExePath(p.getExePath());
        alert.setUserName(p.getUserName());
        alert.setType(AlertType.SSH_PORT);
        alert.setSeverity(severity);
        alert.setMessage(message);
        alerts.putIfAbsent(message, alert);
    }

    /** Tên tiến trình dễ giả mạo nên kiểm tra thêm đường dẫn (rỗng = không đủ quyền đọc). */
    private static boolean isSystemBinary(ProcessInfo p) {
        String exe = p.getExePath();
        return exe == null || exe.isBlank()
                || exe.startsWith("/usr/") || exe.startsWith("/bin/") || exe.startsWith("/sbin/");
    }

    /** ssh -X: sshd mở cổng 60xx trên loopback, là hành vi bình thường. */
    private static boolean isX11Forwarding(NetworkConnection c) {
        InetAddress address = parse(c.getLocalAddress());
        return address != null && address.isLoopbackAddress()
                && c.getLocalPort() >= 6010 && c.getLocalPort() < 6100;
    }

    private static boolean isPublic(String ip) {
        InetAddress a = parse(ip);
        if (a == null || a.isAnyLocalAddress() || a.isLoopbackAddress()
                || a.isSiteLocalAddress() || a.isLinkLocalAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        return !(b.length == 16 && (b[0] & 0xfe) == 0xfc); // IPv6 nội bộ fc00::/7
    }

    /** Chuỗi ở đây luôn là địa chỉ IP dạng số nên không phát sinh tra cứu DNS. */
    private static InetAddress parse(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        try {
            return InetAddress.getByName(ip);
        } catch (IOException e) {
            return null;
        }
    }

    /** Server SSH tự gửi "SSH-2.0-..." ngay khi có kết nối. */
    static boolean hasSshBanner(InetAddress address, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            byte[] head = socket.getInputStream().readNBytes(4);
            return "SSH-".equals(new String(head, StandardCharsets.US_ASCII));
        } catch (IOException e) {
            return false;
        }
    }

    /** Đọc các cổng khai báo trong sshd_config và sshd_config.d; không có thì mặc định 22. */
    static Set<Integer> readSshPorts(Path sshDir) {
        List<Path> files = new ArrayList<>();
        files.add(sshDir.resolve("sshd_config"));
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(sshDir.resolve("sshd_config.d"), "*.conf")) {
            ds.forEach(files::add);
        } catch (IOException ignored) {
        }

        Set<Integer> ports = new HashSet<>();
        for (Path file : files) {
            try {
                for (String line : Files.readAllLines(file)) {
                    String[] parts = line.trim().split("[\\s=]+");
                    if (parts.length < 2) {
                        continue;
                    }
                    if (parts[0].equalsIgnoreCase("Port")) {
                        addPort(ports, parts[1]);
                    } else if (parts[0].equalsIgnoreCase("ListenAddress")
                            && parts[1].matches("(\\[.+]|[^:]+):\\d+")) {
                        addPort(ports, parts[1].substring(parts[1].lastIndexOf(':') + 1));
                    }
                }
            } catch (IOException ignored) {
                // Không đọc được file này thì bỏ qua.
            }
        }
        return ports.isEmpty() ? Set.of(22) : ports;
    }

    private static void addPort(Set<Integer> ports, String value) {
        try {
            ports.add(Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
        }
    }
}