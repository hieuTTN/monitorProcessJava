package com.app.monitorprocess.models;

import com.app.monitorprocess.enums.ActionTaken;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.enums.AlertType;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Một bản ghi cảnh báo khi phát hiện tiến trình bất thường.
 * Tương ứng chức năng 4 (path nguy hiểm), 6 (lưu nhật ký) và các cảnh báo whitelist/blacklist.
 * Cũng là đơn vị dữ liệu gửi qua Email/Telegram (chức năng 10) và xuất CSV/PDF (chức năng 7).
 */
@Getter
@Setter
public class AlertLog {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Id định danh duy nhất cho bản ghi log. */
    private UUID id = UUID.randomUUID();

    private LocalDateTime timestamp = LocalDateTime.now();

    private int pid;

    private String processName = "";

    private String exePath = "";

    private String userName = "";

    /** Loại cảnh báo (path nguy hiểm, sai hash, không trong whitelist...). */
    private AlertType type = AlertType.DANGEROUS_PATH;

    private AlertSeverity severity = AlertSeverity.WARNING;

    /** Nội dung mô tả chi tiết, hiển thị cho người dùng / gửi qua Telegram-Email. */
    private String message = "";

    /** Hành động đã thực hiện đối với tiến trình này (nếu có). */
    private ActionTaken action = ActionTaken.NONE;

    @Override
    public String toString() {
        return String.format("[%s] (%s) %s - PID %d (%s): %s",
                timestamp.format(TIME_FORMAT), severity, type, pid, processName, message);
    }

}
