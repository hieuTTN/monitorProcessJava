package com.app.monitorprocess.models;

/**
 * Cấu hình phát hiện brute-force SSH: một IP đăng nhập sai từ {@code maxAttempts} lần trở lên
 * trong {@code windowSeconds} giây thì bị coi là brute-force. Mặc định: 7 lần trong 1 phút.
 */
public class SshBruteForceConfig {

    public static final int DEFAULT_MAX_ATTEMPTS = 7;
    public static final long DEFAULT_WINDOW_SECONDS = 60;

    public static final int MAX_ATTEMPTS_LIMIT = 100_000;
    /** Bằng thời gian app giữ lịch sử đăng nhập sai (24 giờ), cửa sổ lớn hơn không có ý nghĩa. */
    public static final long MAX_WINDOW_SECONDS = 24L * 3600;

    private int maxAttempts = DEFAULT_MAX_ATTEMPTS;
    private long windowSeconds = DEFAULT_WINDOW_SECONDS;
    /** Gửi Telegram/Email (theo cấu hình thông báo) khi phát hiện brute-force. */
    private boolean notifyEnabled = true;

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public long getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(long windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    public boolean isNotifyEnabled() {
        return notifyEnabled;
    }

    public void setNotifyEnabled(boolean notifyEnabled) {
        this.notifyEnabled = notifyEnabled;
    }

    /** Đưa giá trị về khoảng hợp lệ (file cấu hình có thể bị sửa tay). */
    public void normalize() {
        maxAttempts = Math.max(1, Math.min(MAX_ATTEMPTS_LIMIT, maxAttempts));
        windowSeconds = Math.max(1, Math.min(MAX_WINDOW_SECONDS, windowSeconds));
    }

    public SshBruteForceConfig copy() {
        SshBruteForceConfig c = new SshBruteForceConfig();
        c.maxAttempts = maxAttempts;
        c.windowSeconds = windowSeconds;
        c.notifyEnabled = notifyEnabled;
        return c;
    }
}