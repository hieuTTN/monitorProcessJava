package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Cấu hình hệ thống chấm điểm rủi ro (Risk Scoring) - mỗi tiêu chí vi phạm cộng thêm 1 số điểm,
 * tổng điểm vượt ngưỡng % thì coi là nguy hiểm.
 */
@Setter
@Getter
public class RiskScoringConfig {

    private boolean enabled = true;

    private int scoreRunningFromTmp = 30;

    private boolean enableHashDatabaseCheck = true;

    private int scoreHashNotInDatabase = 20;

    private int scoreExecutableChanged = 30;

    private boolean enableCpuCheck = true;

    private int scoreHighCpu = 15;

    private double cpuThresholdForScoring = 90;

    private boolean enablePortCheck = true;

    private int scoreUnusualPort = 20;

    /** Danh sách cổng LISTEN được coi là "quen thuộc" - cổng ngoài danh sách này bị tính là "lạ". */
    private List<Integer> trustedPorts = new ArrayList<>(List.of(22, 25, 53, 80, 443, 3306, 5432, 8080));

    /** Ngưỡng % để coi tiến trình là nguy hiểm (điểm tối đa chuẩn hóa về 100). */
    private double dangerousThresholdPercent = 50;

}
