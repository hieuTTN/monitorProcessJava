package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.SshBruteForceConfig;
import com.app.monitorprocess.models.SshFailedLogin;
import com.app.monitorprocess.models.SshIpStats;
import com.app.monitorprocess.service.process.ProcessNotificationService;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.AppPaths;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Giám sát đăng nhập SSH thất bại chạy nền suốt thời gian app mở (không phụ thuộc đang xem tab nào):
 * đọc nhật ký sshd định kỳ, đánh giá brute-force theo cấu hình "sai x lần trong y thời gian" và
 * gửi cảnh báo (lịch sử + Telegram/Email) khi có IP chạm ngưỡng.
 *
 * <p>Là singleton dùng chung giữa nền và giao diện, nên đổi cấu hình có hiệu lực ngay lập tức.
 */
public final class SshBruteForceService {

    private static final SshBruteForceService INSTANCE = new SshBruteForceService();

    /** Thời gian giữ lịch sử đăng nhập sai trong bộ nhớ. */
    private static final Duration RETENTION = Duration.ofHours(24);
    /** Cùng một IP không bị báo lại trong khoảng này dù cuộc tấn công vẫn tiếp diễn. */
    private static final Duration NOTIFY_COOLDOWN = Duration.ofMinutes(10);
    private static final int POLL_SECONDS = 5;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final String configPath = AppPaths.dataFile("ssh_bruteforce_config.json");
    private final SshBruteForceDetector detector = new SshBruteForceDetector();
    private final SshAuthLogReader reader = new SshAuthLogReader();
    private final Map<String, Instant> lastNotified = new HashMap<>();

    private final Object configLock = new Object();
    private volatile SshBruteForceConfig config;
    private volatile String status = "Chưa chạy";
    private volatile Instant lastPollAt;

    private ScheduledExecutorService scheduler;
    private Instant startedAt = Instant.now();
    private Instant lastPrune = Instant.EPOCH;
    private AlertHistoryService history;

    private SshBruteForceService() {
        this.config = loadConfig();
    }

    public static SshBruteForceService getSharedInstance() {
        return INSTANCE;
    }

    // ------------------------------------------------------------------
    // Vòng đời
    // ------------------------------------------------------------------

    /** Bắt đầu giám sát nền. Gọi nhiều lần cũng chỉ chạy một lần. */
    public synchronized void start() {
        if (scheduler != null) {
            return;
        }
        startedAt = Instant.now();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ssh-bruteforce-monitor");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::pollQuietly, 0, POLL_SECONDS, TimeUnit.SECONDS);
    }

    /** Đọc log ngay (nút "Làm mới"). */
    public void pollNow() {
        pollQuietly();
    }

    private void pollQuietly() {
        try {
            poll();
        } catch (RuntimeException e) {
            status = "Lỗi: " + e.getMessage();
        }
    }

    private synchronized void poll() {
        List<SshFailedLogin> fresh = reader.readNew(RETENTION);
        detector.addAll(fresh);

        Instant now = Instant.now();
        if (Duration.between(lastPrune, now).toSeconds() >= 60) {
            detector.prune(now.minus(RETENTION));
            lastPrune = now;
        }

        lastPollAt = now;
        String error = reader.getError();
        status = !error.isEmpty() ? error : "Nguồn log: " + reader.getSource().getDisplayName();

        notifyNewIncidents(now);
    }

    // ------------------------------------------------------------------
    // Cấu hình
    // ------------------------------------------------------------------

    private SshBruteForceConfig loadConfig() {
        try {
            SshBruteForceConfig loaded = JsonUtil.readValue(configPath, SshBruteForceConfig.class);
            if (loaded != null) {
                loaded.normalize();
                return loaded;
            }
        } catch (IOException | RuntimeException ignored) {
            // File chưa có hoặc hỏng -> dùng mặc định.
        }
        return new SshBruteForceConfig();
    }

    /** Trả về bản sao, sửa bản sao không ảnh hưởng cấu hình đang chạy. */
    public SshBruteForceConfig getConfig() {
        return config.copy();
    }

    /** Lưu cấu hình và áp dụng ngay cho lần hiển thị / đánh giá kế tiếp. */
    public void saveConfig(SshBruteForceConfig newConfig) {
        SshBruteForceConfig c = newConfig.copy();
        c.normalize();
        // Khóa riêng, không dùng chung với poll() để bấm "Lưu" không bị chờ lần đọc log đang chạy.
        synchronized (configLock) {
            try {
                JsonUtil.writeValue(configPath, c);
            } catch (IOException e) {
                throw new RuntimeException("Không ghi được file cấu hình brute-force: " + configPath, e);
            }
            config = c;
        }
    }

    // ------------------------------------------------------------------
    // Dữ liệu cho giao diện
    // ------------------------------------------------------------------

    /** Thống kê theo IP, tính lại theo cấu hình hiện tại. */
    public List<SshIpStats> getStats() {
        SshBruteForceConfig c = config;
        return detector.analyze(c.getMaxAttempts(), c.getWindowSeconds(), Instant.now());
    }

    public List<SshFailedLogin> getEvents(String ip, int limit) {
        return detector.eventsOf(ip, limit);
    }

    public List<SshFailedLogin> getLatestEvents(int limit) {
        return detector.latest(limit);
    }

    public int getTotalEvents() {
        return detector.totalEvents();
    }

    public String getStatus() {
        return status;
    }

    public Instant getLastPollAt() {
        return lastPollAt;
    }

    /** "1 phút", "90 giây", "2 giờ". */
    public static String describeWindow(long seconds) {
        if (seconds % 3600 == 0) {
            return (seconds / 3600) + " giờ";
        }
        if (seconds % 60 == 0) {
            return (seconds / 60) + " phút";
        }
        return seconds + " giây";
    }

    // ------------------------------------------------------------------
    // Thông báo
    // ------------------------------------------------------------------

    /**
     * Báo các IP vừa chạm ngưỡng. Chỉ báo khi lần chạm ngưỡng xảy ra SAU khi app khởi động,
     * để lịch sử cũ đọc lúc mở app không làm spam Telegram/Email.
     */
    private void notifyNewIncidents(Instant now) {
        SshBruteForceConfig c = config;
        if (!c.isNotifyEnabled()) {
            return;
        }
        for (SshIpStats s : detector.analyze(c.getMaxAttempts(), c.getWindowSeconds(), now)) {
            Instant burst = s.lastBurst();
            if (burst == null || !burst.isAfter(startedAt)) {
                continue;
            }
            Instant previous = lastNotified.get(s.ip());
            if (previous != null && !burst.isAfter(previous.plus(NOTIFY_COOLDOWN))) {
                continue;
            }
            lastNotified.put(s.ip(), burst);
            sendAlert(s, c);
        }
    }

    private void sendAlert(SshIpStats s, SshBruteForceConfig c) {
        AlertLog alert = new AlertLog();
        alert.setTimestamp(LocalDateTime.now());
        alert.setPid(0);
        alert.setProcessName("sshd");
        alert.setUserName(String.join(", ", s.users().subList(0, Math.min(3, s.users().size()))));
        alert.setType(AlertType.SSH_BRUTE_FORCE);
        alert.setSeverity(AlertSeverity.CRITICAL);
        alert.setMessage(String.format(
                "Phát hiện brute-force SSH từ IP %s: %d lần đăng nhập sai trong %s (ngưỡng %d lần/%s). "
                        + "Tổng %d lần, đã thử %d tài khoản (%s). Lần đầu: %s, lần cuối: %s.",
                s.ip(), s.maxInWindow(), describeWindow(c.getWindowSeconds()),
                c.getMaxAttempts(), describeWindow(c.getWindowSeconds()),
                s.total(), s.users().size(), s.usersLabel(),
                TIME.format(s.first()), TIME.format(s.last())));

        try {
            if (history == null) {
                history = new AlertHistoryService();
            }
            history.save(alert);
        } catch (RuntimeException ignored) {
            // Không ghi được lịch sử thì vẫn gửi thông báo.
        }
        try {
            // Tạo mới mỗi lần để luôn đọc cấu hình Telegram/Email mới nhất.
            new ProcessNotificationService().notifyAlerts(List.of(alert));
        } catch (RuntimeException ignored) {
            // Lỗi mạng/cấu hình không được làm dừng giám sát.
        }
    }
}