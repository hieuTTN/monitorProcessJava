package com.app.monitorprocess.service;

import com.app.monitorprocess.enums.AlertType;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.DangerousProcessEntry;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.util.JsonUtil;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Quản lý CSDL các tiến trình nguy hiểm đã biết (blacklist). Nếu tiến trình
 * đang chạy trùng tên hoặc trùng hash SHA-256 với 1 mục trong CSDL này thì
 * coi là phát hiện được mối nguy hiểm cụ thể.
 */
public final class DangerousProcessDbService {

    private final String dataFilePath;
    private final HashService hashService;
    private List<DangerousProcessEntry> entries = new ArrayList<>();

    public DangerousProcessDbService(String dataFilePath, HashService hashService) {
        this.dataFilePath = dataFilePath;
        this.hashService = hashService;
        load();
    }

    public void load() {
        try {
            entries = JsonUtil.readList(dataFilePath, DangerousProcessEntry.class);
        } catch (IOException e) {
            entries = new ArrayList<>();
        }
    }

    public List<DangerousProcessEntry> getAll() {
        return new ArrayList<>(entries);
    }

    /** [MỚI SO VỚI BẢN C#] Create. */
    public ProcessActionResult add(DangerousProcessEntry entry) {
        if (entry.getProcessName() == null || entry.getProcessName().isBlank()) {
            return ProcessActionResult.fail("Tên tiến trình không được để trống.");
        }
        entries.add(entry);
        save();
        return ProcessActionResult.ok("Đã thêm '" + entry.getProcessName() + "' vào CSDL nguy hiểm.");
    }

    /** [MỚI SO VỚI BẢN C#] Update, xác định theo processName. */
    public ProcessActionResult update(String processName, DangerousProcessEntry newData) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).getProcessName().equalsIgnoreCase(processName)) {
                entries.set(i, newData);
                save();
                return ProcessActionResult.ok("Đã cập nhật '" + processName + "'.");
            }
        }
        return ProcessActionResult.fail("Không tìm thấy '" + processName + "' trong CSDL nguy hiểm.");
    }

    /** [MỚI SO VỚI BẢN C#] Delete. */
    public ProcessActionResult remove(String processName) {
        boolean removed = entries.removeIf(e -> e.getProcessName().equalsIgnoreCase(processName));
        if (removed) {
            save();
            return ProcessActionResult.ok("Đã xoá '" + processName + "' khỏi CSDL nguy hiểm.");
        }
        return ProcessActionResult.fail("Không tìm thấy '" + processName + "' trong CSDL nguy hiểm.");
    }

    private void save() {
        try {
            JsonUtil.writeValue(dataFilePath, entries);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được CSDL tiến trình nguy hiểm: " + dataFilePath, e);
        }
    }

    /** Ưu tiên so khớp theo hash nếu mục CSDL có khai báo, ngược lại so theo tên. */
    public AlertLog check(ProcessInfo process) {
        String exeHash = null;

        for (DangerousProcessEntry entry : entries) {
            boolean nameMatches = entry.getProcessName().equalsIgnoreCase(process.getName());

            boolean hashMatches = false;
            if (entry.getSha256() != null && !entry.getSha256().isEmpty()) {
                if (exeHash == null) {
                    exeHash = hashService.computeSha256(process.getExePath());
                }
                hashMatches = exeHash != null && entry.getSha256().equalsIgnoreCase(exeHash);
            }

            if (nameMatches || hashMatches) {
                AlertLog alert = new AlertLog();
                alert.setPid(process.getPid());
                alert.setProcessName(process.getName());
                alert.setExePath(process.getExePath());
                alert.setUserName(process.getUserName());
                alert.setType(AlertType.MATCH_DANGEROUS_DB);
                alert.setSeverity(entry.getSeverity());
                alert.setMessage(String.format(
                        "Tiến trình '%s' (PID %d) trùng khớp với CSDL nguy hiểm - Loại: %s. %s",
                        process.getName(), process.getPid(), entry.getCategory(), entry.getDescription()));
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