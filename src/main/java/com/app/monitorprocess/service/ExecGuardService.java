package com.app.monitorprocess.service;

import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.ProcessInfo;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Linux ExecGuard sử dụng fanotify FAN_OPEN_EXEC_PERM.
 *
 * <p>
 * Mục tiêu của service:
 *
 * <ul>
 *     <li>Bắt executable trước khi kernel cho phép chạy.</li>
 *     <li>Kiểm tra whitelist trong RAM.</li>
 *     <li>DENY nếu executable không nằm trong whitelist.</li>
 *     <li>Không để UI hoặc logging nặng nằm trên permission path.</li>
 *     <li>Luôn trả FAN_ALLOW/FAN_DENY cho permission event.</li>
 * </ul>
 */
public final class ExecGuardService
        implements AutoCloseable {

    private static final int FAN_CLOEXEC =
            0x00000001;

    private static final int FAN_CLASS_CONTENT =
            0x00000004;

    private static final int FAN_MARK_ADD =
            0x00000001;

    private static final int FAN_MARK_FILESYSTEM =
            0x00000100;

    private static final long FAN_OPEN_EXEC_PERM =
            0x00040000L;

    private static final int FAN_ALLOW =
            0x01;

    private static final int FAN_DENY =
            0x02;

    private static final int O_RDONLY =
            0;

    private static final int AT_FDCWD =
            -100;

    private static final int EVENT_BUFFER_SIZE =
            16 * 1024;

    private static final int FANOTIFY_METADATA_SIZE =
            24;

    private static final Path KILL_SWITCH_PATH =
            Path.of(
                    "/etc/monitorProcess/execguard.disabled"
            );

    private final WhitelistService whitelistService;

    private final ExecGuardSuggestionService suggestionService;

    private final AtomicBoolean running =
            new AtomicBoolean(false);

    private final AtomicInteger deniedCount =
            new AtomicInteger(0);

    private volatile boolean logOnly = false;

    private volatile int fanotifyFd = -1;

    private volatile Thread worker;

    /**
     * Listener dùng để đưa alert về UI.
     *
     * <p>
     * ExecGuard không giả định listener chạy trên JavaFX thread.
     * Controller nên tự Platform.runLater(...) nếu cần.
     * </p>
     */
    private volatile Consumer<AlertLog> alertListener =
            alert -> {
            };

    public ExecGuardService(
            WhitelistService whitelistService,
            ExecGuardSuggestionService suggestionService
    ) {

        this.whitelistService =
                Objects.requireNonNull(
                        whitelistService,
                        "whitelistService"
                );

        this.suggestionService =
                Objects.requireNonNull(
                        suggestionService,
                        "suggestionService"
                );
    }

    /**
     * Start ExecGuard.
     *
     * @param logOnly true = chỉ log, không block
     *                false = block executable không whitelist
     */
    public synchronized void start(
            boolean logOnly
    ) {

        if (running.get()) {
            stop();
        }

        if (!isLinux()) {
            throw new IllegalStateException(
                    "ExecGuard chỉ hỗ trợ Linux."
            );
        }

        if (Files.exists(KILL_SWITCH_PATH)) {

            throw new IllegalStateException(
                    "ExecGuard đang bị vô hiệu hóa bởi: "
                            + KILL_SWITCH_PATH
            );
        }

        this.logOnly = logOnly;

        int fd =
                FanotifyNative.open();

        System.out.println(
                "[ExecGuard] fanotify fd = " + fd
        );

        if (fd < 0) {

            throw new IllegalStateException(
                    "Không thể khởi tạo fanotify. "
                            +
                            "Hãy chạy ứng dụng với "
                            +
                            "CAP_SYS_ADMIN/root."
            );
        }

        try {

            boolean marked =
                    FanotifyNative.markFilesystem(
                            fd,
                            FAN_OPEN_EXEC_PERM
                    );

            System.out.println(
                    "[ExecGuard] fanotify_mark = "
                            + marked
            );

            if (!marked) {

                FanotifyNative.close(fd);

                throw new IllegalStateException(
                        "Không thể theo dõi filesystem "
                                +
                                "bằng fanotify."
                );
            }

            fanotifyFd = fd;

            deniedCount.set(0);

            running.set(true);

            worker =
                    Thread.ofVirtual()
                            .name(
                                    "execguard-fanotify"
                            )
                            .start(
                                    () ->
                                            runLoop(fd)
                            );

            System.out.println(
                    "[ExecGuard] STARTED | logOnly="
                            + logOnly
            );

        } catch (RuntimeException e) {

            FanotifyNative.close(fd);

            throw e;
        }
    }

    /**
     * Stop ExecGuard.
     */
    public synchronized void stop() {

        running.set(false);

        int fd =
                fanotifyFd;

        fanotifyFd = -1;

        if (fd >= 0) {
            FanotifyNative.close(fd);
        }

        Thread thread =
                worker;

        worker = null;

        if (
                thread != null
                        &&
                        thread != Thread.currentThread()
        ) {

            try {

                thread.join(1500);

            } catch (InterruptedException e) {

                Thread.currentThread()
                        .interrupt();
            }
        }

        System.out.println(
                "[ExecGuard] STOPPED"
        );
    }

    public boolean isRunning() {
        return running.get();
    }

    public boolean isLogOnly() {
        return logOnly;
    }

    /**
     * Đổi chế độ Log-only NGAY LẬP TỨC mà KHÔNG cần dừng/khởi động lại fanotify.
     * An toàn gọi bất cứ lúc nào kể cả khi đang chạy, vì trường "logOnly" đã là
     * volatile và được đọc lại ở đầu mỗi lần xử lý 1 sự kiện exec - không có
     * khoảng trống "ngừng giám sát" như cách stop() rồi start() lại gây ra.
     */
    public void setLogOnly(boolean logOnly) {
        this.logOnly = logOnly;
    }

    public int getDeniedCount() {
        return deniedCount.get();
    }

    public void setAlertListener(
            Consumer<AlertLog> alertListener
    ) {

        this.alertListener =
                alertListener == null
                        ? alert -> {
                }
                        : alertListener;
    }

    @Override
    public void close() {
        stop();
    }

    /**
     * Fanotify reader loop.
     */
    private void runLoop(
            int localFanotifyFd
    ) {

        try (
                Arena arena =
                        Arena.ofConfined()
        ) {

            MemorySegment buffer =
                    arena.allocate(
                            EVENT_BUFFER_SIZE
                    );

            while (
                    running.get()
                            &&
                            fanotifyFd == localFanotifyFd
            ) {

                long count =
                        FanotifyNative.read(
                                localFanotifyFd,
                                buffer,
                                EVENT_BUFFER_SIZE
                        );

                if (count <= 0) {

                    if (!running.get()) {
                        break;
                    }

                    continue;
                }

                processEvents(
                        buffer,
                        count,
                        localFanotifyFd
                );
            }

        } catch (Throwable e) {

            if (running.get()) {

                System.err.println(
                        "[ExecGuard] LOOP ERROR: "
                                + e
                );

                e.printStackTrace();
            }

        } finally {

            /*
             * Chỉ cleanup nếu đây vẫn là FD
             * mà worker này sở hữu.
             */
            synchronized (this) {

                if (
                        fanotifyFd
                                ==
                                localFanotifyFd
                ) {

                    fanotifyFd = -1;

                    running.set(false);

                    FanotifyNative.close(
                            localFanotifyFd
                    );
                }
            }
        }
    }

    /**
     * Parse event buffer.
     */
    private void processEvents(
            MemorySegment buffer,
            long bytesRead,
            int localFanotifyFd
    ) {

        long offset = 0;

        while (
                offset + FANOTIFY_METADATA_SIZE
                        <= bytesRead
        ) {

            MemorySegment metadata =
                    buffer.asSlice(
                            offset,
                            FANOTIFY_METADATA_SIZE
                    );

            int eventLength =
                    metadata.get(
                            ValueLayout.JAVA_INT,
                            0
                    );

            if (
                    eventLength
                            <
                            FANOTIFY_METADATA_SIZE
                            ||
                            offset + eventLength
                                    >
                                    bytesRead
            ) {

                break;
            }

            long mask =
                    metadata.get(
                            ValueLayout.JAVA_LONG,
                            8
                    );

            int eventFd =
                    metadata.get(
                            ValueLayout.JAVA_INT,
                            16
                    );

            int pid =
                    metadata.get(
                            ValueLayout.JAVA_INT,
                            20
                    );

            /*
             * Chỉ xử lý permission EXEC event.
             */
            if (
                    eventFd >= 0
                            &&
                            (mask & FAN_OPEN_EXEC_PERM) != 0
            ) {

                final int requestFd =
                        eventFd;

                final int requestPid =
                        pid;

                final int requestFanotifyFd =
                        localFanotifyFd;

                /*
                 * Không xử lý trực tiếp trên reader thread.
                 *
                 * Nếu whitelist/hash mất thời gian,
                 * reader thread vẫn tiếp tục nhận event.
                 */
                Thread.ofVirtual()
                        .name(
                                "execguard-event-"
                                        + requestPid
                        )
                        .start(
                                () ->
                                        processEvent(
                                                requestFanotifyFd,
                                                requestFd,
                                                requestPid
                                        )
                        );
            }

            offset += eventLength;
        }
    }

    /**
     * Xử lý một permission request.
     */
    private void processEvent(
            int requestFanotifyFd,
            int eventFd,
            int pid
    ) {
        System.out.println(
                "[ExecGuard] >>> PROCESS EVENT | PID=" + pid + " | eventFd=" + eventFd
        );

        long start =
                System.nanoTime();

        boolean allow = true;

        String exePath = null;

        String processName = null;

        try {

            exePath =
                    readExecutablePath(
                            eventFd
                    );

            processName =
                    WhitelistService.basename(
                            exePath
                    );

            boolean allowed =
                    whitelistService
                            .isAllowedExecutable(
                                    exePath,
                                    processName
                            );

            System.out.println(
                    "[ExecGuard] EXEC"
                            +
                            " | PID=" + pid
                            +
                            " | path=" + exePath
                            +
                            " | allowed=" + allowed
                            +
                            " | logOnly=" + logOnly
            );

            if (!allowed) {
                if (logOnly) {
                    /*
                     * Log-only:
                     * vẫn cho chạy.
                     */
                    allow = true;

                    final String finalExePath =
                            exePath;

                    final String finalProcessName =
                            processName;

                    System.out.println(
                            "[ExecGuard] LOG ONLY -> SUGGESTION"
                                    + " | path=" + finalExePath
                                    + " | name=" + finalProcessName
                    );

                    runBackground(() -> {

                        try {

                            suggestionService.record(
                                    finalExePath,
                                    finalProcessName
                            );

                        } catch (Throwable e) {

                            System.err.println(
                                    "[ExecGuard] suggestion error: "
                                            + e
                            );
                        }
                    });

                } else {

                    /*
                     * QUAN TRỌNG:
                     *
                     * Quyết định DENY ngay.
                     */
                    allow = false;

                    deniedCount.incrementAndGet();

                    /*
                     * Chỉ trả DENY ở permission path.
                     *
                     * Alert được tạo ở background.
                     */
                    final String finalExePath =
                            exePath;

                    final String finalProcessName =
                            processName;

                    runBackground(() ->
                            createAndPublishAlert(
                                    pid,
                                    finalProcessName,
                                    finalExePath
                            )
                    );
                }
            }

        } catch (Throwable e) {

            /*
             * Fail-open.
             *
             * Không để một lỗi Java/I/O làm treo
             * executable của cả hệ thống.
             */
            allow = true;

            System.err.println(
                    "[ExecGuard] ERROR"
                            +
                            " | PID=" + pid
                            +
                            " | " + e
            );

        } finally {

            /*
             * Permission response được gửi ngay
             * sau khi quyết định.
             */
            FanotifyNative.writeResponse(
                    requestFanotifyFd,
                    eventFd,
                    allow
                            ? FAN_ALLOW
                            : FAN_DENY
            );

            FanotifyNative.close(
                    eventFd
            );

            long elapsed =
                    (
                            System.nanoTime()
                                    -
                                    start
                    )
                            /
                            1_000_000;

            System.out.println(
                    "[ExecGuard] RESPONSE"
                            +
                            " | PID=" + pid
                            +
                            " | "
                            +
                            (
                                    allow
                                            ? "ALLOW"
                                            : "DENY"
                            )
                            +
                            " | "
                            +
                            elapsed
                            +
                            " ms"
            );
        }
    }

    /**
     * Tạo alert ngoài permission path.
     */
    private void createAndPublishAlert(
            int pid,
            String processName,
            String exePath
    ) {

        try {

            ProcessInfo process =
                    new ProcessInfo();

            process.setPid(pid);

            process.setName(
                    processName
            );

            process.setExePath(
                    exePath
            );

            AlertLog alert =
                    whitelistService.check(
                            process
                    );

            if (alert == null) {

                alert =
                        new AlertLog();

                alert.setPid(pid);

                alert.setProcessName(
                        processName
                );

                alert.setExePath(
                        exePath
                );

                alert.setMessage(
                        "Tiến trình không nằm trong whitelist."
                );
            }

            Consumer<AlertLog> listener =
                    alertListener;

            if (listener != null) {
                listener.accept(alert);
            }

        } catch (Throwable e) {

            System.err.println(
                    "[ExecGuard] ALERT ERROR: "
                            + e
            );

            e.printStackTrace();
        }
    }

    /**
     * Chạy công việc phụ bằng Virtual Thread.
     */
    private static void runBackground(
            Runnable task
    ) {

        Thread.ofVirtual()
                .name(
                        "execguard-background"
                )
                .start(
                        () -> {

                            try {

                                task.run();

                            } catch (Throwable e) {

                                System.err.println(
                                        "[ExecGuard] background error: "
                                                + e
                                );
                            }
                        }
                );
    }

    /**
     * Lấy executable path từ fanotify event FD.
     */
    private String readExecutablePath(
            int eventFd
    ) throws IOException {

        Path procFd =
                Path.of(
                        "/proc/self/fd",
                        Integer.toString(eventFd)
                );

        return Files
                .readSymbolicLink(procFd)
                .toString();
    }

    private static boolean isLinux() {

        return System
                .getProperty(
                        "os.name",
                        ""
                )
                .toLowerCase()
                .contains("linux");
    }

    /**
     * Native fanotify API thông qua Java FFM.
     */
    private static final class FanotifyNative {

        private static final Linker LINKER =
                Linker.nativeLinker();

        private static final SymbolLookup LIBC =
                SymbolLookup.libraryLookup(
                        "libc.so.6",
                        Arena.global()
                );

        private static final MethodHandle INIT =
                LINKER.downcallHandle(
                        LIBC.find(
                                "fanotify_init"
                        ).orElseThrow(),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT
                        )
                );

        private static final MethodHandle MARK =
                LINKER.downcallHandle(
                        LIBC.find(
                                "fanotify_mark"
                        ).orElseThrow(),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_LONG,
                                ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS
                        )
                );

        private static final MethodHandle READ =
                LINKER.downcallHandle(
                        LIBC.find(
                                "read"
                        ).orElseThrow(),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_LONG,
                                ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS,
                                ValueLayout.JAVA_LONG
                        )
                );

        private static final MethodHandle WRITE =
                LINKER.downcallHandle(
                        LIBC.find(
                                "write"
                        ).orElseThrow(),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_LONG,
                                ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS,
                                ValueLayout.JAVA_LONG
                        )
                );

        private static final MethodHandle CLOSE =
                LINKER.downcallHandle(
                        LIBC.find(
                                "close"
                        ).orElseThrow(),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_INT
                        )
                );

        private static int open() {

            try {

                return (int)
                        INIT.invoke(
                                FAN_CLOEXEC
                                        |
                                        FAN_CLASS_CONTENT,
                                O_RDONLY
                        );

            } catch (Throwable e) {

                System.err.println(
                        "[ExecGuard] fanotify_init error: "
                                + e
                );

                return -1;
            }
        }

        private static boolean markFilesystem(
                int fd,
                long mask
        ) {

            try (
                    Arena arena =
                            Arena.ofConfined()
            ) {

                MemorySegment root =
                        arena.allocateFrom("/");

                int result =
                        (int)
                                MARK.invoke(
                                        fd,
                                        FAN_MARK_ADD
                                                |
                                                FAN_MARK_FILESYSTEM,
                                        mask,
                                        AT_FDCWD,
                                        root
                                );

                return result == 0;

            } catch (Throwable e) {

                System.err.println(
                        "[ExecGuard] fanotify_mark error: "
                                + e
                );

                return false;
            }
        }

        private static long read(
                int fd,
                MemorySegment buffer,
                long length
        ) {

            try {

                return (long)
                        READ.invoke(
                                fd,
                                buffer,
                                length
                        );

            } catch (Throwable e) {

                return -1;
            }
        }

        /**
         * Gửi FAN_ALLOW/FAN_DENY.
         */
        private static void writeResponse(
                int fanotifyFd,
                int eventFd,
                int response
        ) {

            if (
                    fanotifyFd < 0
                            ||
                            eventFd < 0
            ) {
                return;
            }

            try (
                    Arena arena =
                            Arena.ofConfined()
            ) {

                /*
                 * struct fanotify_response {
                 *     int fd;
                 *     __u32 response;
                 * };
                 *
                 * Tổng cộng 8 bytes.
                 */
                MemorySegment reply =
                        arena.allocate(8);

                reply.set(
                        ValueLayout.JAVA_INT,
                        0,
                        eventFd
                );

                reply.set(
                        ValueLayout.JAVA_INT,
                        4,
                        response
                );

                long written =
                        (long)
                                WRITE.invoke(
                                        fanotifyFd,
                                        reply,
                                        8L
                                );

                if (written != 8) {

                    System.err.println(
                            "[ExecGuard] "
                                    +
                                    "fanotify response write failed"
                                    +
                                    " | expected=8"
                                    +
                                    " | actual="
                                    + written
                    );
                }

            } catch (Throwable e) {

                System.err.println(
                        "[ExecGuard] "
                                +
                                "fanotify response error: "
                                + e
                );
            }
        }

        private static void close(
                int fd
        ) {

            if (fd < 0) {
                return;
            }

            try {

                CLOSE.invoke(fd);

            } catch (Throwable ignored) {
                // best effort
            }
        }
    }
}