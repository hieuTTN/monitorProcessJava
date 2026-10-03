package com.app.monitorprocess.models;

import com.app.monitorprocess.enums.StartupSource;
import lombok.Getter;
import lombok.Setter;

/**
 * Một mục trong danh sách "chạy cùng khi khởi động" - tương đương 1 dòng trong tab
 * Startup Apps của Windows.
 */
@Setter
@Getter
public class StartupItem {

    private String name = "";

    private String command = "";

    private String description = "";

    private StartupSource source = StartupSource.DESKTOP_AUTOSTART_SYSTEM;

    private boolean enabled = true;

    private String filePath = "";

    public String getSourceLabel() {
        return switch (source) {
            case DESKTOP_AUTOSTART_SYSTEM -> "Autostart (toàn hệ thống)";
            case DESKTOP_AUTOSTART_USER -> "Autostart (người dùng)";
            case SYSTEMD_SERVICE -> "Dịch vụ systemd";
        };
    }

    public String getEnabledLabel() {
        return enabled ? "Đang bật" : "Đã tắt";
    }

    /** Tên màu CSS hiển thị trạng thái (dùng với Color.web(...) hoặc -fx-text-fill trong JavaFX). */
    public String getEnabledColor() {
        return enabled ? "lightgreen" : "orangered";
    }

    /** Nhãn nút bấm - luôn là hành động NGƯỢC LẠI với trạng thái hiện tại. */
    public String getToggleLabel() {
        return enabled ? "Tắt" : "Bật";
    }

}
