package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Gộp toàn bộ thông tin của 1 tiến trình tại 1 thời điểm quét: thông tin cơ bản +
 * tài nguyên + I/O + các kết nối mạng. Là đơn vị dữ liệu chính để hiển thị và cũng là
 * input cho tầng Detection phân tích tìm bất thường.
 */
@Setter
@Getter
public class ProcessSnapshot {

    private ProcessInfo info = new ProcessInfo();

    private ResourceUsage resource = new ResourceUsage();

    private IoStats io = new IoStats();

    private List<NetworkConnection> connections = new ArrayList<>();

    /** Các cảnh báo phát sinh cho tiến trình này trong lần quét hiện tại (rỗng nếu bình thường). */
    private List<AlertLog> alerts = new ArrayList<>();



}
