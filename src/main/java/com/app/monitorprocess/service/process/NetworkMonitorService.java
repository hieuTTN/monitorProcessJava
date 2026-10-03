package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.NetworkConnection;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

public final class NetworkMonitorService {

    private static final Map<String, String> TCP_STATES = Map.ofEntries(
            Map.entry("01", "ESTABLISHED"), Map.entry("02", "SYN_SENT"), Map.entry("03", "SYN_RECV"),
            Map.entry("04", "FIN_WAIT1"),   Map.entry("05", "FIN_WAIT2"), Map.entry("06", "TIME_WAIT"),
            Map.entry("07", "CLOSE"),       Map.entry("08", "CLOSE_WAIT"), Map.entry("09", "LAST_ACK"),
            Map.entry("0A", "LISTEN"),      Map.entry("0B", "CLOSING")
    );

    public List<NetworkConnection> getAllConnections() {
        System.out.println("=== Bắt đầu quét kết nối mạng ===");
        Map<Long, Integer> inodePid = buildInodeMap();
        System.out.println("===> Tổng số Socket Inode map được với PID: " + inodePid.size());

        List<NetworkConnection> result = new ArrayList<>();

        parse(Path.of("/proc/net/tcp"), "TCP", true, inodePid, result);
        parse(Path.of("/proc/net/tcp6"), "TCP6", true, inodePid, result);
        parse(Path.of("/proc/net/udp"), "UDP", false, inodePid, result);
        parse(Path.of("/proc/net/udp6"), "UDP6", false, inodePid, result);

        System.out.println("=== Quét hoàn tất. Tổng số kết nối thu được: " + result.size() + " ===");
        return result;
    }

    private Map<Long, Integer> buildInodeMap() {
        Map<Long, Integer> map = new HashMap<>();
        int processCount = 0;
        int permissionDeniedCount = 0;

        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Path.of("/proc"))) {
            for (Path dir : ds) {
                int pid;
                try {
                    pid = Integer.parseInt(dir.getFileName().toString());
                } catch (Exception e) {
                    continue;
                }

                processCount++;
                Path fd = dir.resolve("fd");

                try (DirectoryStream<Path> fds = Files.newDirectoryStream(fd)) {
                    for (Path entry : fds) {
                        try {
                            Path target = Files.readSymbolicLink(entry);
                            String t = target.toString();

                            if (t.startsWith("socket:[") && t.endsWith("]")) {
                                String inodeStr = t.substring(8, t.length() - 1);
                                map.put(Long.parseLong(inodeStr), pid);
                            }
                        } catch (Exception e) {
                            // Không đọc được symlink cụ thể
                        }
                    }
                } catch (Exception e) {
                    // Thiếu quyền truy cập vào thư mục /proc/[pid]/fd
                    permissionDeniedCount++;
                }
            }
        } catch (IOException e) {
            System.err.println("Lỗi đọc thư mục /proc: " + e.getMessage());
        }

        System.out.println("-> Quét được " + processCount + " tiến trình. Bị từ chối quyền truy cập (Permission Denied) tại " + permissionDeniedCount + " tiến trình.");
        return map;
    }

    private void parse(Path file, String protocol, boolean tcp, Map<Long, Integer> map, List<NetworkConnection> out) {
        if (!Files.exists(file)) {
            System.out.println("-> File không tồn tại: " + file);
            return;
        }

        try {
            List<String> lines = Files.readAllLines(file);
            System.out.println("-> Đọc " + file + ": tìm thấy " + (lines.size() - 1) + " dòng dữ liệu.");

            for (int i = 1; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (line.isEmpty()) continue;

                String[] f = line.split("\\s+");
                if (f.length < 10) {
                    System.out.println("Dòng " + i + " không đủ 10 trường: " + line);
                    continue;
                }

                try {
                    int localColonIdx = f[1].lastIndexOf(':');
                    int remoteColonIdx = f[2].lastIndexOf(':');

                    String localIpHex = f[1].substring(0, localColonIdx);
                    int localPort = Integer.parseInt(f[1].substring(localColonIdx + 1), 16);

                    String remoteIpHex = f[2].substring(0, remoteColonIdx);
                    int remotePort = Integer.parseInt(f[2].substring(remoteColonIdx + 1), 16);

                    long inode = Long.parseLong(f[9]);

                    NetworkConnection c = new NetworkConnection();
                    c.setPid(map.getOrDefault(inode, 0));
                    c.setProtocol(protocol);
                    c.setLocalAddress(parseIp(localIpHex));
                    c.setLocalPort(localPort);
                    c.setRemoteAddress(parseIp(remoteIpHex));
                    c.setRemotePort(remotePort);
                    c.setState(tcp ? TCP_STATES.getOrDefault(f[3].toUpperCase(Locale.ROOT), f[3]) : "");
                    c.setSampledAt(LocalDateTime.now());
                    System.out.println("--------------------------");
                    System.out.println("local port: "+ localPort);
                    System.out.println("remotePort : "+ remotePort);
                    System.out.println("pid : "+ c.getPid());
                    out.add(c);

                } catch (Exception e) {
                    System.err.println("❌ LỖI PARSE tại dòng " + i + " trong " + file + "!");
                    System.err.println("   Nội dung dòng: " + line);
                    System.err.println("   Chi tiết lỗi:");
                    e.printStackTrace();
                }
            }
        } catch (IOException e) {
            System.err.println("Lỗi đọc file " + file + ": " + e.getMessage());
        }
    }

    private String parseIp(String hex) throws Exception {
        if (hex.length() == 8) {
            byte[] b = new byte[4];
            for (int i = 0; i < 4; i++) {
                b[i] = (byte) Integer.parseInt(hex.substring((3 - i) * 2, (4 - i) * 2), 16);
            }
            return InetAddress.getByAddress(b).getHostAddress();
        }

        if (hex.length() == 32) {
            byte[] raw = new byte[16];
            for (int word = 0; word < 4; word++) {
                String w = hex.substring(word * 8, word * 8 + 8);
                for (int j = 0; j < 4; j++) {
                    String bytePair = w.substring(j * 2, j * 2 + 2);
                    raw[word * 4 + (3 - j)] = (byte) Integer.parseInt(bytePair, 16);
                }
            }
            return InetAddress.getByAddress(raw).getHostAddress();
        }

        return hex;
    }
}