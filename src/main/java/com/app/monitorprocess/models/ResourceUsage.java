package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Mức sử dụng tài nguyên CPU/RAM của 1 tiến trình tại 1 thời điểm lấy mẫu.
 * Tương ứng chức năng 2: Giám sát tài nguyên CPU/RAM.
 * CPU% = delta thời gian CPU (từ /proc/[pid]/stat) giữa 2 lần lấy mẫu / delta thời gian thực.
 */
@Setter
@Getter
public class ResourceUsage {

    private int pid;

    /** Phần trăm CPU đang sử dụng (0-100, có thể vượt 100 nếu multi-core). */
    private double cpuPercent;

    /** RAM thực tế đang chiếm dụng, tính theo KB (VmRSS trong /proc/[pid]/status). */
    private long memoryKb;

    /** RAM đang chiếm dụng, tính theo % so với tổng RAM hệ thống. */
    private double memoryPercent;

    /** Thời điểm lấy mẫu. */
    private LocalDateTime sampledAt = LocalDateTime.now();

}
