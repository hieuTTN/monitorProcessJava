package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Ghi lại 1 lần "lẽ ra đã bị chặn" khi ExecGuard đang chạy ở Log-only Mode.
 * Dùng OffsetDateTime vì file execguard_suggestions.json cũ lưu thời gian kèm múi giờ (+07:00).
 */
@Setter
@Getter
public class ExecGuardSuggestion {

    private String exePath = "";

    private String processName = "";

    private int seenCount;

    private OffsetDateTime firstSeenAt;

    private OffsetDateTime lastSeenAt;
}
