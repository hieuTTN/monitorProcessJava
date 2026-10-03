package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Thống kê I/O đĩa của 1 tiến trình, đọc từ /proc/[pid]/io.
 * Tương ứng chức năng 8: Giám sát I/O đĩa cứng.
 * readBytesTotal/writeBytesTotal là số lũy kế (rchar/wchar); *SpeedBps là tốc độ tức thời
 * (delta giữa 2 lần lấy mẫu / thời gian trôi qua).
 */
@Setter
@Getter
public class IoStats {

    private int pid;

    /** Tổng số byte đã đọc lũy kế (rchar). */
    private long readBytesTotal;

    /** Tổng số byte đã ghi lũy kế (wchar). */
    private long writeBytesTotal;

    /** Tốc độ đọc tức thời, byte/giây. */
    private double readSpeedBps;

    /** Tốc độ ghi tức thời, byte/giây. */
    private double writeSpeedBps;

    private LocalDateTime sampledAt = LocalDateTime.now();



}
