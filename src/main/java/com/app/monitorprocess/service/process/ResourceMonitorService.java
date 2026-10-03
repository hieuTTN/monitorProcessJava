package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.ResourceUsage;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

/**
 * CPU/RAM per-process monitor,
 * giữ mẫu giữa các lần quét.
 */
public final class ResourceMonitorService {

    private static final long HZ = 100;

    private record Sample(
            long ticks,
            long nanoTime
    ) {}

    private final Map<Integer, Sample> previous =
            new HashMap<>();

    private long totalMemoryKb = -1;

    private long memoryLoadedAt;

    public synchronized ResourceUsage measure(
            int pid
    ) {

        Path stat =
                Path.of(
                        "/proc",
                        String.valueOf(pid),
                        "stat"
                );

        Path status =
                Path.of(
                        "/proc",
                        String.valueOf(pid),
                        "status"
                );

        try {

            String s =
                    Files.readString(stat);

            int close =
                    s.lastIndexOf(')');

            String[] f =
                    s.substring(close + 2)
                            .trim()
                            .split("\\s+");

            long ticks =
                    Long.parseLong(f[11])
                            + Long.parseLong(f[12]);

            long now =
                    System.nanoTime();

            double cpu = 0;

            Sample old =
                    previous.put(
                            pid,
                            new Sample(
                                    ticks,
                                    now
                            )
                    );

            if (old != null) {

                double elapsed =
                        (now - old.nanoTime())
                                / 1_000_000_000.0;

                long delta =
                        ticks - old.ticks();

                if (elapsed > 0
                        && delta >= 0) {

                    cpu =
                            delta
                                    / (double) HZ
                                    / elapsed
                                    * 100.0;
                }
            }

            long mem =
                    readValue(
                            status,
                            "VmRSS:"
                    );

            long total =
                    getTotalMemoryKb();

            double memPct =
                    total > 0
                            ? mem * 100.0 / total
                            : 0;

            ResourceUsage r =
                    new ResourceUsage();

            r.setPid(pid);

            r.setCpuPercent(
                    round(cpu)
            );

            r.setMemoryKb(mem);

            r.setMemoryPercent(
                    round(memPct)
            );

            r.setSampledAt(
                    LocalDateTime.now()
            );

            return r;

        } catch (Exception e) {

            return null;
        }
    }

    public synchronized void forgetDeadProcesses(
            Collection<Integer> alive
    ) {

        previous.keySet()
                .removeIf(
                        pid -> !alive.contains(pid)
                );
    }

    private long getTotalMemoryKb() {

        if (totalMemoryKb > 0
                && System.currentTimeMillis()
                - memoryLoadedAt
                < 300_000) {

            return totalMemoryKb;
        }

        totalMemoryKb =
                readValue(
                        Path.of("/proc/meminfo"),
                        "MemTotal:"
                );

        memoryLoadedAt =
                System.currentTimeMillis();

        return totalMemoryKb > 0
                ? totalMemoryKb
                : 1;
    }

    private static long readValue(
            Path path,
            String key
    ) {

        try {

            for (String line :
                    Files.readAllLines(path)) {

                if (line.startsWith(key)) {

                    return Long.parseLong(
                            line.substring(
                                            key.length()
                                    )
                                    .trim()
                                    .split("\\s+")[0]
                    );
                }
            }

        } catch (IOException ignored) {
        }

        return 0;
    }

    private static double round(
            double value
    ) {

        return Math.round(
                value * 10.0
        ) / 10.0;
    }
}