package com.app.monitorprocess.services;

import com.app.monitorprocess.models.SystemSnapshot;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/**
 * Thu thập thông tin tổng quan của TOÀN HỆ THỐNG (không phải theo từng tiến
 * trình) - phục vụ khối "System Health Overview" trên Dashboard.
 * Không cần quyền sudo vì các file /proc này đều world-readable.
 *
 * Port từ services/SystemInfoService.cs (bản C#) - giữ nguyên thuật toán
 * delta-sampling cho CPU/Disk/Network.
 */
public class SystemInfoService {

    private CpuSample prevCpu;
    private DiskSample prevDisk;
    private NetSample prevNet;

    private record CpuSample(long idle, long total) {}
    private record DiskSample(long readSectors, long writeSectors, Instant timestamp) {}
    private record NetSample(long rxBytes, long txBytes, Instant timestamp) {}

    public String getHostname() {
        try {
            Path path = Path.of("/proc/sys/kernel/hostname");
            if (Files.exists(path)) {
                return Files.readString(path, StandardCharsets.UTF_8).strip();
            }
        } catch (IOException ignored) {
        }
        try {
            return java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
            return "Không xác định";
        }
    }

    public String getOsVersion() {
        Path path = Path.of("/etc/os-release");
        if (!Files.exists(path)) return "Không xác định";

        try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
            return lines
                    .filter(l -> l.startsWith("PRETTY_NAME="))
                    .map(l -> l.substring("PRETTY_NAME=".length()).replace("\"", "").strip())
                    .findFirst()
                    .orElse("Không xác định");
        } catch (IOException e) {
            return "Không xác định";
        }
    }

    public String getKernelVersion() {
        Path path = Path.of("/proc/sys/kernel/osrelease");
        try {
            return Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8).strip() : "Không xác định";
        } catch (IOException e) {
            return "Không xác định";
        }
    }

    public String getUptime() {
        Path path = Path.of("/proc/uptime");
        if (!Files.exists(path)) return "-";

        try {
            String content = Files.readString(path, StandardCharsets.UTF_8);
            double seconds = Double.parseDouble(content.split(" ")[0]);
            Duration d = Duration.ofSeconds((long) seconds);

            long days = d.toDays();
            long hours = d.toHoursPart();
            long minutes = d.toMinutesPart();

            if (days >= 1) return days + " ngày " + hours + " giờ " + minutes + " phút";
            if (hours >= 1) return hours + " giờ " + minutes + " phút";
            return minutes + " phút";
        } catch (IOException | NumberFormatException e) {
            return "-";
        }
    }

    /** Đọc tên đầy đủ của CPU (vd "Intel(R) Core(TM) i5-10210U CPU @ 1.60GHz") từ /proc/cpuinfo. */
    public String getCpuModelName() {
        Path path = Path.of("/proc/cpuinfo");
        if (!Files.exists(path)) return "Không xác định";

        try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
            return lines
                    .filter(l -> l.startsWith("model name"))
                    .map(l -> {
                        int idx = l.indexOf(':');
                        return idx >= 0 ? l.substring(idx + 1).strip() : "Không xác định";
                    })
                    .findFirst()
                    .orElse("Không xác định");
        } catch (IOException e) {
            return "Không xác định";
        }
    }

    /** Số nhân vật lý (cores) và số luồng logic (logical processors) của CPU. */
    public CpuCoreInfo getCpuCoreInfo() {
        Path path = Path.of("/proc/cpuinfo");
        if (!Files.exists(path)) return new CpuCoreInfo(0, 0);

        int logical = 0;
        int cores = 0;

        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("processor")) {
                    logical++;
                } else if (line.startsWith("cpu cores") && cores == 0) {
                    int idx = line.indexOf(':');
                    if (idx >= 0) {
                        try {
                            cores = Integer.parseInt(line.substring(idx + 1).strip());
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        }

        // Một số máy ảo không có field "cpu cores" -> fallback dùng luôn số luồng logic.
        if (cores == 0) cores = logical;

        return new CpuCoreInfo(cores, logical);
    }

    public record CpuCoreInfo(int cores, int logicalProcessors) {}

    /** Đếm nhanh tổng số tiến trình đang chạy (số thư mục PID trong /proc). */
    public int getProcessCount() {
        try (Stream<Path> entries = Files.list(Path.of("/proc"))) {
            return (int) entries
                    .filter(p -> p.getFileName().toString().chars().allMatch(Character::isDigit))
                    .filter(p -> !p.getFileName().toString().isEmpty())
                    .count();
        } catch (IOException e) {
            return 0;
        }
    }

    /** Đo tất cả chỉ số động (CPU/RAM/Disk/Network) tại thời điểm hiện tại. */
    public SystemSnapshot measure() {
        SystemSnapshot snapshot = new SystemSnapshot();
        snapshot.setSampledAt(java.time.LocalDateTime.now());

        measureCpu(snapshot);
        measureMemory(snapshot);
        measureDisk(snapshot);
        measureNetwork(snapshot);

        return snapshot;
    }

    private void measureCpu(SystemSnapshot snapshot) {
        Path path = Path.of("/proc/stat");
        if (!Files.exists(path)) return;

        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            // Dòng đầu tiên "cpu  ..." là tổng cộng dồn của TẤT CẢ lõi CPU.
            String firstLine = reader.readLine();
            if (firstLine == null) return;

            String[] parts = firstLine.trim().split("\\s+");
            // parts[0] = "cpu", các phần tử tiếp theo là số liệu.
            long[] values = new long[parts.length - 1];
            long total = 0;
            for (int i = 1; i < parts.length; i++) {
                values[i - 1] = Long.parseLong(parts[i]);
                total += values[i - 1];
            }

            long idle = values[3] + (values.length > 4 ? values[4] : 0); // idle + iowait

            if (prevCpu != null) {
                long deltaTotal = total - prevCpu.total();
                long deltaIdle = idle - prevCpu.idle();

                if (deltaTotal > 0) {
                    double cpuPercent = (1.0 - (double) deltaIdle / deltaTotal) * 100.0;
                    snapshot.setCpuPercent(Math.round(cpuPercent * 10.0) / 10.0);
                }
            }

            prevCpu = new CpuSample(idle, total);
        } catch (IOException | NumberFormatException ignored) {
        }
    }

    private void measureMemory(SystemSnapshot snapshot) {
        Path path = Path.of("/proc/meminfo");
        if (!Files.exists(path)) return;

        long memTotal = 0;
        long memAvailable = 0;

        try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.startsWith("MemTotal:")) {
                    memTotal = parseKb(line);
                } else if (line.startsWith("MemAvailable:")) {
                    memAvailable = parseKb(line);
                }
            }
        } catch (IOException ignored) {
            return;
        }

        long usedKb = memTotal - memAvailable;

        snapshot.setMemoryTotalMb(Math.round(memTotal / 1024.0));
        snapshot.setMemoryUsedMb(Math.round(usedKb / 1024.0));
        snapshot.setMemoryPercent(memTotal > 0 ? Math.round(usedKb / (double) memTotal * 1000.0) / 10.0 : 0);
    }

    private void measureDisk(SystemSnapshot snapshot) {
        Path path = Path.of("/proc/diskstats");
        if (!Files.exists(path)) return;

        long totalReadSectors = 0;
        long totalWriteSectors = 0;

        try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                String[] fields = line.trim().split("\\s+");
                if (fields.length < 10) continue;

                String deviceName = fields[2];

                // Chỉ cộng ổ đĩa vật lý gốc, bỏ qua loop/ram device và partition
                // con (vd "sda1") để tránh cộng dồn trùng I/O.
                if (deviceName.startsWith("loop") || deviceName.startsWith("ram") || isPartition(deviceName)) {
                    continue;
                }

                totalReadSectors += Long.parseLong(fields[5]);
                totalWriteSectors += Long.parseLong(fields[9]);
            }
        } catch (IOException | NumberFormatException e) {
            return;
        }

        Instant now = Instant.now();

        if (prevDisk != null) {
            double elapsed = Duration.between(prevDisk.timestamp(), now).toMillis() / 1000.0;
            if (elapsed > 0) {
                double deltaRead = (totalReadSectors - prevDisk.readSectors()) * 512.0;
                double deltaWrite = (totalWriteSectors - prevDisk.writeSectors()) * 512.0;

                snapshot.setDiskReadBps(deltaRead > 0 ? Math.round(deltaRead / elapsed) : 0);
                snapshot.setDiskWriteBps(deltaWrite > 0 ? Math.round(deltaWrite / elapsed) : 0);
            }
        }

        prevDisk = new DiskSample(totalReadSectors, totalWriteSectors, now);
    }

    private void measureNetwork(SystemSnapshot snapshot) {
        Path path = Path.of("/proc/net/dev");
        if (!Files.exists(path)) return;

        long totalRx = 0;
        long totalTx = 0;

        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            // 2 dòng đầu là header.
            for (int i = 2; i < lines.size(); i++) {
                String line = lines.get(i);
                int colonIndex = line.indexOf(':');
                if (colonIndex < 0) continue;

                String ifaceName = line.substring(0, colonIndex).trim();
                if (ifaceName.equals("lo")) continue; // Bỏ qua loopback

                String[] fields = line.substring(colonIndex + 1).trim().split("\\s+");
                if (fields.length < 9) continue;

                totalRx += Long.parseLong(fields[0]); // bytes received
                totalTx += Long.parseLong(fields[8]); // bytes transmitted
            }
        } catch (IOException | NumberFormatException e) {
            return;
        }

        Instant now = Instant.now();

        if (prevNet != null) {
            double elapsed = Duration.between(prevNet.timestamp(), now).toMillis() / 1000.0;
            if (elapsed > 0) {
                double deltaRx = totalRx - prevNet.rxBytes();
                double deltaTx = totalTx - prevNet.txBytes();

                snapshot.setNetRxBps(deltaRx > 0 ? Math.round(deltaRx / elapsed) : 0);
                snapshot.setNetTxBps(deltaTx > 0 ? Math.round(deltaTx / elapsed) : 0);
            }
        }

        prevNet = new NetSample(totalRx, totalTx, now);
    }

    private static long parseKb(String line) {
        String value = line.substring(line.indexOf(':') + 1).trim();
        String numPart = value.split("\\s+")[0];
        try {
            return Long.parseLong(numPart);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Heuristic đơn giản để nhận diện partition (vd "sda1") thay vì ổ đĩa vật
     * lý gốc (vd "sda"). Không xử lý hoàn hảo mọi trường hợp (ví dụ "mmcblk0"
     * của thẻ SD sẽ bị nhận nhầm là partition do kết thúc bằng số) - chấp
     * nhận được cho mục đích giám sát tổng quan.
     */
    private static boolean isPartition(String deviceName) {
        if (deviceName.isEmpty() || !Character.isDigit(deviceName.charAt(deviceName.length() - 1))) {
            return false;
        }

        if (deviceName.startsWith("nvme")) {
            return deviceName.contains("p"); // "nvme0n1p1" có 'p' -> partition
        }

        return true; // "sda1", "vda1"... kết thúc bằng số -> coi là partition
    }
}