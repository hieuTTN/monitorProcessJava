package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.models.ThresholdConfig;
import com.app.monitorprocess.util.JsonUtil;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Phát hiện tiến trình có CPU% hoặc RAM% vượt ngưỡng cấu hình - dấu hiệu hành
 * vi bất thường (ví dụ CryptoMiner tiêu tốn CPU liên tục ở mức cao).
 * Ngưỡng RAM tính theo % so với TỔNG RAM hệ thống.
 */
public final class ThresholdConfigService {

    private final String configPath;
    private ThresholdConfig config = new ThresholdConfig();

    public ThresholdConfigService(String configPath) {
        this.configPath = configPath;
        load();
    }

    /** Đọc lại cấu hình từ file JSON - nếu chưa có thì dùng giá trị mặc định. */
    public void load() {
        try {
            ThresholdConfig loaded = JsonUtil.readValue(configPath, ThresholdConfig.class);
            config = (loaded != null) ? loaded : new ThresholdConfig();
        } catch (IOException e) {
            config = new ThresholdConfig();
        }
    }

    /** Update: ghi đè toàn bộ cấu hình và lưu ra file. */
    public void save(ThresholdConfig newConfig) {
        config = newConfig;
        try {
            JsonUtil.writeValue(configPath, config);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được file cấu hình ngưỡng: " + configPath, e);
        }
    }

    /** Read: lấy cấu hình hiện tại. */
    public ThresholdConfig getConfig() {
        return config;
    }

    /**
     * Kiểm tra 1 tiến trình. Có thể trả về TỐI ĐA 2 cảnh báo cùng lúc (vừa
     * vượt CPU vừa vượt RAM), hoặc rỗng nếu không vi phạm / cả 2 ngưỡng tắt.
     */
    public List<AlertLog> check(ProcessInfo process, double cpuPercent, double memoryPercent) {
        List<AlertLog> alerts = new ArrayList<>();

        if (config.isEnableCpuThreshold() && cpuPercent >= config.getCpuThresholdPercent()) {
            AlertLog alert = new AlertLog();
            alert.setPid(process.getPid());
            alert.setProcessName(process.getName());
            alert.setExePath(process.getExePath());
            alert.setUserName(process.getUserName());
            alert.setType(AlertType.HIGH_CPU_USAGE);
            alert.setSeverity(AlertSeverity.CRITICAL);
            alert.setMessage(String.format(
                    "CPU sử dụng %.1f%% vượt ngưỡng cấu hình (%.0f%%) - dấu hiệu bất thường (VD: CryptoMiner)",
                    cpuPercent, config.getCpuThresholdPercent()));
            alerts.add(alert);
        }

        if (config.isEnableRamThreshold() && memoryPercent >= config.getRamThresholdPercent()) {
            AlertLog alert = new AlertLog();
            alert.setPid(process.getPid());
            alert.setProcessName(process.getName());
            alert.setExePath(process.getExePath());
            alert.setUserName(process.getUserName());
            alert.setType(AlertType.HIGH_RAM_USAGE);
            alert.setSeverity(AlertSeverity.WARNING);
            alert.setMessage(String.format(
                    "RAM sử dụng %.1f%% tổng RAM hệ thống, vượt ngưỡng cấu hình (%.0f%%)",
                    memoryPercent, config.getRamThresholdPercent()));
            alerts.add(alert);
        }

        return alerts;
    }
}