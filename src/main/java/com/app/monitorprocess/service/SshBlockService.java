package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.BlockedIp;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.AppPaths;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * CRUD danh sách IP bị chặn SSH và áp dụng bằng nftables (cần root).
 * Mọi luật nằm trong bảng riêng "inet monitor_ssh", không đụng tới ufw/iptables sẵn có.
 */
public final class SshBlockService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String filePath;
    private final Set<Integer> sshPorts;
    /** (nội dung stdin, lệnh) -> kết quả. */
    private final BiFunction<String, List<String>, ProcessActionResult> runner;

    public SshBlockService() {
        this(AppPaths.dataFile("blocked_ssh_ips.json"),
                new SshPortDetectionService().getSshPorts(),
                SshBlockService::exec);
    }

    SshBlockService(String filePath, Set<Integer> sshPorts,
                    BiFunction<String, List<String>, ProcessActionResult> runner) {
        this.filePath = filePath;
        this.sshPorts = sshPorts;
        this.runner = runner;
    }

    // ---------- CRUD ----------

    public synchronized List<BlockedIp> getAll() throws IOException {
        return JsonUtil.readList(filePath, BlockedIp.class);
    }

    public synchronized ProcessActionResult add(String ip, String note) {
        try {
            String address = normalize(ip);
            List<BlockedIp> list = getAll();
            if (indexOf(list, address) >= 0) {
                return ProcessActionResult.fail("IP " + address + " đã có trong danh sách.");
            }
            BlockedIp entry = new BlockedIp();
            entry.setIp(address);
            entry.setNote(note == null ? "" : note.trim());
            entry.setCreatedAt(LocalDateTime.now().format(TIME));
            list.add(entry);
            return commit(list, address, "Đã chặn " + address + ".");
        } catch (IOException | IllegalArgumentException e) {
            return ProcessActionResult.fail(e.getMessage());
        }
    }

    public synchronized ProcessActionResult update(String oldIp, String newIp, String note) {
        try {
            String address = normalize(newIp);
            List<BlockedIp> list = getAll();
            int index = indexOf(list, oldIp);
            if (index < 0) {
                return ProcessActionResult.fail("Không tìm thấy IP " + oldIp + ".");
            }
            int duplicate = indexOf(list, address);
            if (duplicate >= 0 && duplicate != index) {
                return ProcessActionResult.fail("IP " + address + " đã có trong danh sách.");
            }
            list.get(index).setIp(address);
            list.get(index).setNote(note == null ? "" : note.trim());
            return commit(list, address, "Đã cập nhật " + address + ".");
        } catch (IOException | IllegalArgumentException e) {
            return ProcessActionResult.fail(e.getMessage());
        }
    }

    public synchronized ProcessActionResult delete(String ip) {
        try {
            List<BlockedIp> list = getAll();
            if (!list.removeIf(e -> e.getIp().equals(ip))) {
                return ProcessActionResult.fail("Không tìm thấy IP " + ip + ".");
            }
            return commit(list, null, "Đã bỏ chặn " + ip + ".");
        } catch (IOException e) {
            return ProcessActionResult.fail(e.getMessage());
        }
    }

    /** Nạp lại toàn bộ luật (luật nftables mất sau khi khởi động lại máy). */
    public synchronized ProcessActionResult applyAll() {
        try {
            List<BlockedIp> list = getAll();
            ProcessActionResult result = applyRules(list);
            return result.isSuccess()
                    ? ProcessActionResult.ok("Đã áp dụng " + list.size() + " IP bị chặn.")
                    : result;
        } catch (IOException | IllegalArgumentException e) {
            return ProcessActionResult.fail(e.getMessage());
        }
    }

    // ---------- Firewall ----------

    /** Áp dụng luật trước, thành công mới lưu file để danh sách luôn khớp thực tế. */
    private ProcessActionResult commit(List<BlockedIp> list, String blockedIp, String message)
            throws IOException {
        ProcessActionResult applied = applyRules(list);
        if (!applied.isSuccess()) {
            return applied;
        }
        JsonUtil.writeValue(filePath, list);
        if (blockedIp != null) {
            // Đóng luôn các phiên SSH đang mở từ IP này.
            for (int port : sshPorts) {
                runner.apply("", List.of("ss", "-K", "-t", "dst", blockedIp, "sport", "=", ":" + port));
            }
        }
        return ProcessActionResult.ok(message);
    }

    private ProcessActionResult applyRules(List<BlockedIp> list) {
        return runner.apply(buildRules(list), List.of("nft", "-f", "-"));
    }

    /** Toàn bộ script được nft áp dụng nguyên khối: xóa bảng cũ rồi tạo lại. */
    String buildRules(List<BlockedIp> list) {
        // Kiểm tra lại IP đọc từ file, tránh chèn lệnh lạ vào script nft.
        List<String> ips = list.stream().map(e -> normalize(e.getIp())).toList();
        String v4 = ips.stream().filter(ip -> !ip.contains(":")).collect(Collectors.joining(", "));
        String v6 = ips.stream().filter(ip -> ip.contains(":")).collect(Collectors.joining(", "));
        String ports = new TreeSet<>(sshPorts).stream().map(String::valueOf).collect(Collectors.joining(", "));

        StringBuilder s = new StringBuilder("add table inet monitor_ssh\ndelete table inet monitor_ssh\n");
        if (ips.isEmpty()) {
            return s.toString();
        }
        s.append("table inet monitor_ssh {\n")
                .append("  chain input {\n")
                .append("    type filter hook input priority -10; policy accept;\n");
        if (!v4.isEmpty()) {
            s.append("    ip saddr { ").append(v4).append(" } tcp dport { ").append(ports).append(" } drop\n");
        }
        if (!v6.isEmpty()) {
            s.append("    ip6 saddr { ").append(v6).append(" } tcp dport { ").append(ports).append(" } drop\n");
        }
        return s.append("  }\n}\n").toString();
    }

    /** Chỉ nhận địa chỉ IP dạng số; từ chối IP của chính máy này. */
    static String normalize(String input) {
        String ip = input == null ? "" : input.trim();
        String octet = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
        boolean v4 = ip.matches(octet + "(\\." + octet + "){3}");
        boolean v6 = ip.contains(":") && ip.matches("[0-9a-fA-F:.]+");
        if (!v4 && !v6) {
            throw new IllegalArgumentException("Địa chỉ IP không hợp lệ: " + ip);
        }
        try {
            InetAddress a = InetAddress.getByName(ip);
            if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isMulticastAddress()
                    || NetworkInterface.getByInetAddress(a) != null) {
                throw new IllegalArgumentException("Không được chặn IP của chính máy này hoặc IP đặc biệt: " + ip);
            }
            return a.getHostAddress();
        } catch (IOException e) {
            throw new IllegalArgumentException("Địa chỉ IP không hợp lệ: " + ip);
        }
    }

    private static int indexOf(List<BlockedIp> list, String ip) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getIp().equals(ip)) {
                return i;
            }
        }
        return -1;
    }

    private static ProcessActionResult exec(String stdin, List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            try (var out = process.getOutputStream()) {
                out.write(stdin.getBytes(StandardCharsets.UTF_8));
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (process.waitFor() == 0) {
                return ProcessActionResult.ok(output);
            }
            return ProcessActionResult.fail("Lệnh " + command.getFirst() + " báo lỗi (cần chạy bằng root):\n" + output);
        } catch (IOException e) {
            return ProcessActionResult.fail("Không chạy được lệnh " + command.getFirst() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ProcessActionResult.fail("Thao tác bị gián đoạn.");
        }
    }
}