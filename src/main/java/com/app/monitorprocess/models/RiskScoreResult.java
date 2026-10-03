package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả chấm điểm rủi ro cho 1 tiến trình.
 */
@Setter
@Getter
public class RiskScoreResult {

    private int score;

    /** Điểm vượt ngưỡng cấu hình -> coi là nguy hiểm. */
    private boolean dangerous;

    /** Danh sách lý do đã cộng điểm. */
    private List<String> reasons = new ArrayList<>();


}
