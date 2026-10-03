package com.app.monitorprocess.service.process;

import com.app.monitorprocess.models.IoStats;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Đo tốc độ đọc/ghi từ /proc/[pid]/io.
 */
public final class IoMonitorService {

    private record Sample(
            long read,
            long write,
            long nanoTime
    ) {}

    private final Map<Integer, Sample> previous =
            new HashMap<>();

    public synchronized IoStats measure(
            int pid
    ) {

        Path path =
                Path.of(
                        "/proc",
                        String.valueOf(pid),
                        "io"
                );

        try {

            long read = 0;
            long write = 0;

            for (String line :
                    Files.readAllLines(path)) {

                if (line.startsWith("rchar:")) {

                    read = parse(line);

                } else if (line.startsWith("wchar:")) {

                    write = parse(line);
                }
            }

            long now =
                    System.nanoTime();

            double rs = 0;
            double ws = 0;

            Sample old =
                    previous.put(
                            pid,
                            new Sample(
                                    read,
                                    write,
                                    now
                            )
                    );

            if (old != null) {

                double sec =
                        (now - old.nanoTime())
                                / 1e9;

                if (sec > 0) {

                    rs =
                            Math.max(
                                    0,
                                    read - old.read()
                            ) / sec;

                    ws =
                            Math.max(
                                    0,
                                    write - old.write()
                            ) / sec;
                }
            }

            IoStats stats =
                    new IoStats();

            stats.setPid(pid);

            stats.setReadBytesTotal(
                    read
            );

            stats.setWriteBytesTotal(
                    write
            );

            stats.setReadSpeedBps(
                    rs
            );

            stats.setWriteSpeedBps(
                    ws
            );

            stats.setSampledAt(
                    LocalDateTime.now()
            );

            return stats;

        } catch (
                IOException |
                SecurityException e
        ) {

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

    private static long parse(
            String line
    ) {

        try {

            return Long.parseLong(
                    line.substring(
                            line.indexOf(':') + 1
                    ).trim()
            );

        } catch (Exception e) {

            return 0;
        }
    }
}