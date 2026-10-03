package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * Cấu hình ngưỡng cảnh báo CPU/RAM đột biến - phát hiện hành vi bất thường như CryptoMiner
 * (tiêu tốn CPU cao bất thường).
 */
@Setter
@Getter
public class ThresholdConfig {

    private boolean enableCpuThreshold;

    private double cpuThresholdPercent = 80;

    private boolean enableRamThreshold;

    private double ramThresholdPercent = 50;


}
