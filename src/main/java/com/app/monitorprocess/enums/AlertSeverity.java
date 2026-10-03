package com.app.monitorprocess.enums;

/**
 * Mức độ nghiêm trọng của cảnh báo, dùng để quyết định cách xử lý
 * (ví dụ: Critical thì tự động kill, Warning thì chỉ ghi log).
 */
public enum AlertSeverity {
    INFO("Info"),
    WARNING("Warning"),
    CRITICAL("Critical");

    private final String displayName;

    AlertSeverity(String displayName) {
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

