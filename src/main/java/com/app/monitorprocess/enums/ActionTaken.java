package com.app.monitorprocess.enums;

/**
 * Hành động đã/sẽ thực hiện với tiến trình bị cảnh báo.
 */
public enum ActionTaken {
    NONE("None"),
    NOTIFIED("Notified"),
    STOPPED("Stopped"),  // SIGSTOP
    RESUMED("Resumed"),  // SIGCONT
    KILLED("Killed");  // SIGKILL

    private final String displayName;

    ActionTaken(String displayName) {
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

