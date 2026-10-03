package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Ảnh chụp trạng thái tổng quan của toàn hệ thống tại 1 thời điểm - dùng cho khối
 * "Tổng quan Hệ thống" trên trang Dashboard.
 */
@Setter
@Getter
public class SystemSnapshot {

    private double cpuPercent;

    private double memoryUsedMb;

    private double memoryTotalMb;

    private double memoryPercent;

    private double diskReadBps;

    private double diskWriteBps;

    private double netRxBps;

    private double netTxBps;

    private LocalDateTime sampledAt = LocalDateTime.now();



}
