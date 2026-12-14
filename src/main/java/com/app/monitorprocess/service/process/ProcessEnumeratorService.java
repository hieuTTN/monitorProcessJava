package com.app.monitorprocess.service.process;

import com.app.monitorprocess.enums.ProcessState;
import com.app.monitorprocess.models.ProcessInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Quét thông tin tiến trình trực tiếp từ /proc.
 */
public final class ProcessEnumeratorService {

    private static final Path PROC =
            Path.of("/proc");

    private final UserResolverService users;

    public ProcessEnumeratorService(
            UserResolverService users
    ) {
        this.users = users;
    }

    public List<ProcessInfo> getAllProcesses() {

        List<ProcessInfo> result =
                new ArrayList<>();

        try (
                DirectoryStream<Path> ds =
                        Files.newDirectoryStream(PROC)
        ) {

            for (Path dir : ds) {

                int pid;

                try {
                    pid = Integer.parseInt(
                            dir.getFileName().toString()
                    );
                } catch (NumberFormatException e) {
                    continue;
                }

                ProcessInfo p =
                        tryReadProcess(pid);

                if (p != null) {
                    result.add(p);
                }
            }

        } catch (IOException ignored) {
        }

        return result;
    }

    public ProcessInfo tryReadProcess(
            int pid
    ) {

        Path dir =
                PROC.resolve(
                        String.valueOf(pid)
                );

        try {

            ProcessInfo p =
                    new ProcessInfo();

            p.setPid(pid);

            readStatus(
                    dir.resolve("status"),
                    p
            );

            p.setCmdLine(
                    readCmdline(
                            dir.resolve("cmdline")
                    )
            );

            p.setExePath(
                    readExe(
                            dir.resolve("exe")
                    )
            );

            // Kernel thread luôn không có exe, nên chỉ cần đọc /proc/[pid]/stat khi exe rỗng.
            if (p.getExePath() == null
                    || p.getExePath().isEmpty()) {

                p.setKernelThread(
                        isKernelThread(
                                dir.resolve("stat"),
                                p
                        )
                );
            }

            p.setUserName(
                    users.resolve(p.getUid())
            );

            p.setStartTime(
                    readStartTime(
                            dir.resolve("stat")
                    )
            );

            p.setCollectedAt(
                    LocalDateTime.now()
            );

            return p;

        } catch (
                IOException |
                RuntimeException e
        ) {

            return null;
        }
    }

    private void readStatus(
            Path path,
            ProcessInfo p
    ) throws IOException {

        for (String line :
                Files.readAllLines(path)) {

            if (line.startsWith("Name:")) {

                p.setName(
                        line.substring(5).trim()
                );

            } else if (line.startsWith("State:")) {

                String v =
                        line.substring(6).trim();

                p.setState(
                        mapState(
                                v.isEmpty()
                                        ? ' '
                                        : v.charAt(0)
                        )
                );

            } else if (line.startsWith("PPid:")) {

                p.setPpid(
                        parseInt(
                                line.substring(5).trim()
                        )
                );

            } else if (line.startsWith("Uid:")) {

                String[] parts =
                        line.substring(4)
                                .trim()
                                .split("\\s+");

                if (parts.length > 0) {

                    p.setUid(
                            parseInt(parts[0])
                    );
                }
            }
        }
    }

    private String readCmdline(
            Path path
    ) throws IOException {

        if (!Files.exists(path)) {
            return "";
        }

        byte[] b =
                Files.readAllBytes(path);

        if (b.length == 0) {
            return "";
        }

        return new String(
                b,
                StandardCharsets.UTF_8
        )
                .replace('\0', ' ')
                .trim();
    }

    private String readExe(
            Path path
    ) {

        try {

            return Files
                    .readSymbolicLink(path)
                    .toAbsolutePath()
                    .normalize()
                    .toString();

        } catch (Exception e) {

            return "";
        }
    }

    /**
     * Kernel thread được kernel đánh cờ PF_KTHREAD (0x00200000) trong trường flags
     * (trường thứ 9) của /proc/[pid]/stat. Không dùng "exe rỗng" để suy ra, vì tiến trình
     * của user khác cũng có exe rỗng khi app không chạy bằng root.
     * Nếu không đọc được flags thì dùng cách dự phòng: pid 2 (kthreadd) hoặc con trực tiếp của nó.
     */
    private boolean isKernelThread(
            Path statPath,
            ProcessInfo p
    ) {

        try {

            String s =
                    Files.readString(statPath);

            int close =
                    s.lastIndexOf(')');

            if (close >= 0) {

                String[] fields =
                        s.substring(close + 2)
                                .trim()
                                .split("\\s+");

                // fields[0] là state (trường 3) -> flags (trường 9) nằm ở chỉ số 6.
                if (fields.length > 6) {

                    long flags =
                            Long.parseLong(
                                    fields[6]
                            );

                    return (flags & 0x00200000L) != 0;
                }
            }

        } catch (Exception ignored) {
        }

        return p.getPid() == 2
                || p.getPpid() == 2;
    }

    private LocalDateTime readStartTime(
            Path path
    ) {

        try {

            String s =
                    Files.readString(path);

            int close =
                    s.lastIndexOf(')');

            if (close < 0) {
                return null;
            }

            String[] fields =
                    s.substring(close + 2)
                            .trim()
                            .split("\\s+");

            if (fields.length <= 19) {
                return null;
            }

            long startTicks =
                    Long.parseLong(
                            fields[19]
                    );

            long hz = 100;

            long uptimeSec =
                    (long) Double.parseDouble(
                            Files.readString(
                                            PROC.resolve("uptime")
                                    )
                                    .trim()
                                    .split("\\s+")[0]
                    );

            long bootEpoch =
                    Instant.now().getEpochSecond()
                            - uptimeSec;

            return LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(
                            bootEpoch
                                    + startTicks / hz
                    ),
                    ZoneId.systemDefault()
            );

        } catch (Exception e) {

            return null;
        }
    }

    private static int parseInt(
            String s
    ) {

        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static ProcessState mapState(
            char c
    ) {

        return switch (c) {

            case 'R' ->
                    ProcessState.RUNNING;

            case 'S' ->
                    ProcessState.SLEEPING;

            case 'D' ->
                    ProcessState.UNINTERRUPTIBLE_SLEEP;

            case 'T', 't' ->
                    ProcessState.STOPPED;

            case 'Z' ->
                    ProcessState.ZOMBIE;

            case 'I' ->
                    ProcessState.IDLE;

            default ->
                    ProcessState.UNKNOWN;
        };
    }
}