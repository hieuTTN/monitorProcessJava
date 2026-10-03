package com.app.monitorprocess.enums;

/**
 * Nguồn gốc của 1 mục khởi động cùng máy/phiên đăng nhập.
 */
public enum StartupSource {
    DESKTOP_AUTOSTART_SYSTEM("DesktopAutostartSystem"),  // File .desktop trong /etc/xdg/autostart - áp dụng cho MỌI người dùng
    DESKTOP_AUTOSTART_USER("DesktopAutostartUser"),  // File .desktop trong ~/.config/autostart - CHỈ riêng người dùng hiện tại
    SYSTEMD_SERVICE("SystemdService");  // Dịch vụ systemd đã "enable" - tự chạy khi máy khởi động, không cần đăng nhập

    private final String displayName;

    StartupSource(String displayName) {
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
