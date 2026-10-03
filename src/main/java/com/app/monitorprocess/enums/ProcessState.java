package com.app.monitorprocess.enums;

/**
 * Trạng thái của tiến trình, lấy từ ký tự State trong /proc/[pid]/status
 * (R=Running, S=Sleeping, D=Uninterruptible Sleep, Z=Zombie, T=Stopped...).
 */
public enum ProcessState {
    RUNNING("Running"),
    SLEEPING("Sleeping"),
    UNINTERRUPTIBLE_SLEEP("UninterruptibleSleep"),
    STOPPED("Stopped"),
    ZOMBIE("Zombie"),
    IDLE("Idle"),
    UNKNOWN("Unknown");

    private final String displayName;

    ProcessState(String displayName) {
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

