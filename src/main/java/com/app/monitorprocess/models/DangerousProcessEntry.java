package com.app.monitorprocess.models;

import com.app.monitorprocess.enums.AlertSeverity;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;

/**
 * Một mục trong CSDL tiến trình nguy hiểm đã biết (blacklist). Nếu tiến trình đang chạy có
 * tên hoặc hash trùng với 1 mục trong danh sách này sẽ cảnh báo (AlertType.MATCH_DANGEROUS_DB).
 */
@Setter
@Getter
public class DangerousProcessEntry {

    /** Tên tiến trình nguy hiểm đã biết (ví dụ: "xmrig", "mimikatz"). */
    private String processName = "";

    /** Hash SHA-256 của mẫu nguy hiểm (nếu có) - so khớp chính xác hơn so tên vì tên dễ bị giả mạo. */
    private String sha256 = "";

    /** Phân loại: Malware, CryptoMiner, Rootkit, Backdoor, Khác... */
    private String category = "";

    /** Mức độ nguy hiểm mặc định khi phát hiện trùng khớp. */
    private AlertSeverity severity = AlertSeverity.CRITICAL;

    /** Mô tả thêm về mối nguy hiểm này. */
    private String description = "";

    /** Nguồn dữ liệu (tên file CSDL, hoặc URL nếu tải từ internet). */
    private String source = "";

}
