package com.app.monitorprocess.enums;

/**
 * Phân loại các dạng cảnh báo mà hệ thống có thể phát hiện được.
 */
public enum AlertType {
    DANGEROUS_PATH("DangerousPath"),  // Chạy từ /tmp, /var/tmp, /dev/shm
    HASH_MISMATCH("HashMismatch"),  // Hash file thực thi không khớp / không nằm trong whitelist
    NOT_IN_WHITELIST("NotInWhitelist"),  // Tiến trình không thuộc danh sách được phép chạy
    MATCH_DANGEROUS_DB("MatchDangerousDb"),  // Trùng tên/hash với CSDL tiến trình nguy hiểm
    HIGH_CPU_USAGE("HighCpuUsage"),  // CPU đột biến
    HIGH_RAM_USAGE("HighRamUsage"),  // RAM đột biến
    SUSPICIOUS_PARENT("SuspiciousParent"),  // Chạy quyền root nhưng cha là user thường
    IMPERSONATING_SYSTEM_PROC("ImpersonatingSystemProc"), // Mạo danh tiến trình hệ thống (systemd, sshd...)
    SSH_PORT("SshPort"), // Mạo danh tiến trình hệ thống (systemd, sshd...)
    SSH_BRUTE_FORCE("SshBruteForce");  // Một IP đăng nhập SSH sai nhiều lần trong thời gian ngắn
    private final String displayName;

    AlertType(String displayName) {
        this.displayName = displayName;
    }

    /** Tên hiển thị (giữ nguyên cách gọi ở bản C# để log/báo cáo không đổi). */
    public String getDisplayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
