package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.ProcessInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Phát hiện tiến trình có file thực thi nằm trong các thư mục tạm thường bị
 * lợi dụng để chạy mã độc. Tương ứng chức năng 4.
 */
public final class PathAnomalyDetectionService {

    private static final String[] DANGEROUS_PREFIXES = { "/tmp", "/var/tmp", "/dev/shm" };

    public AlertLog check(ProcessInfo process) {
        String exePath = process.getExePath();
        if (exePath == null || exePath.isEmpty()) return null;

        for (String prefix : DANGEROUS_PREFIXES) {
            if (exePath.equals(prefix) || exePath.startsWith(prefix + "/")) {
                AlertLog alert = new AlertLog();
                alert.setPid(process.getPid());
                alert.setProcessName(process.getName());
                alert.setExePath(exePath);
                alert.setUserName(process.getUserName());
                alert.setType(AlertType.DANGEROUS_PATH);
                alert.setSeverity(AlertSeverity.WARNING);
                alert.setMessage(String.format(
                        "Tiến trình '%s' (PID %d) đang chạy từ thư mục tạm nguy hiểm: %s",
                        process.getName(), process.getPid(), exePath));
                return alert;
            }
        }
        return null;
    }

    public List<AlertLog> checkAll(Iterable<ProcessInfo> processes) {
        List<AlertLog> alerts = new ArrayList<>();
        for (ProcessInfo p : processes) {
            AlertLog alert = check(p);
            if (alert != null) alerts.add(alert);
        }
        return alerts;
    }
}