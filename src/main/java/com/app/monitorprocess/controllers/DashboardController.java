package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.SystemSnapshot;
import com.app.monitorprocess.services.SystemInfoService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Controller cho trang Dashboard - nối SystemInfoService vào các fx:id đã
 * khai báo sẵn trong dashboard-view.fxml.
 *
 * Port từ controllers/DashboardView.axaml.cs (bản C#), khác biệt chính:
 *  - Dùng javafx.animation.Timeline thay cho DispatcherTimer của Avalonia.
 *  - Dùng AreaChart có sẵn của JavaFX thay vì tự vẽ Polygon/Polyline thủ công.
 */
public class DashboardController {

    private static final int MAX_HISTORY_POINTS = 30;

    private final SystemInfoService systemInfo = new SystemInfoService();
    private final Deque<Double> cpuHistory = new ArrayDeque<>();
    private final Deque<Double> ramHistory = new ArrayDeque<>();

    private Timeline timeline;

    // ===== Thông tin hệ thống =====
    @FXML private Label lblHostname;
    @FXML private Label lblOsVersion;
    @FXML private Label lblKernel;
    @FXML private Label lblUptime;

    // ===== 4 thẻ tải hệ thống =====
    @FXML private Label lblCpuPercent;
    @FXML private ProgressBar barCpu;

    @FXML private Label lblRamPercent;
    @FXML private ProgressBar barRam;
    @FXML private Label lblRamDetail;

    @FXML private Label lblDiskRead;
    @FXML private Label lblDiskWrite;

    @FXML private Label lblNetRx;
    @FXML private Label lblNetTx;

    // ===== Chi tiết CPU =====
    @FXML private Label lblCpuModel;
    @FXML private AreaChart<Number, Number> cpuChart;
    @FXML private NumberAxis cpuXAxis;
    @FXML private NumberAxis cpuYAxis;
    @FXML private Label lblCpuUtil;
    @FXML private Label lblCpuCores;
    @FXML private Label lblCpuLogical;
    @FXML private Label lblProcessCount;
    @FXML private Label lblUptimeDetail;

    // ===== Chi tiết RAM =====
    @FXML private Label lblRamTotalInfo;
    @FXML private AreaChart<Number, Number> ramChart;
    @FXML private NumberAxis ramXAxis;
    @FXML private NumberAxis ramYAxis;
    @FXML private Label lblRamUtil;
    @FXML private Label lblRamUsed;
    @FXML private Label lblRamTotal;
    @FXML private Label lblRamFree;

    private XYChart.Series<Number, Number> cpuSeries;
    private XYChart.Series<Number, Number> ramSeries;

    @FXML
    public void initialize() {
        cpuSeries = new XYChart.Series<>();
        cpuChart.getData().add(cpuSeries);

        ramSeries = new XYChart.Series<>();
        ramChart.getData().add(ramSeries);

        loadStaticInfo();
        refreshMetrics();

        // Timeline tương đương DispatcherTimer bên Avalonia - lặp vô hạn mỗi 3 giây.
        timeline = new Timeline(new KeyFrame(Duration.seconds(3), e -> refreshMetrics()));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();
    }

    /** Gọi khi rời khỏi trang / đóng ứng dụng để dừng Timeline, tránh rò rỉ (nếu MainController có gọi tới). */
    public void shutdown() {
        if (timeline != null) {
            timeline.stop();
        }
    }

    private void loadStaticInfo() {
        lblHostname.setText(systemInfo.getHostname());
        lblOsVersion.setText(systemInfo.getOsVersion());
        lblKernel.setText(systemInfo.getKernelVersion());

        // Thông tin CPU - tĩnh, chỉ cần đọc 1 lần lúc khởi động.
        lblCpuModel.setText(systemInfo.getCpuModelName());
        var coreInfo = systemInfo.getCpuCoreInfo();
        lblCpuCores.setText(String.valueOf(coreInfo.cores()));
        lblCpuLogical.setText(String.valueOf(coreInfo.logicalProcessors()));
    }

    private void refreshMetrics() {
        SystemSnapshot snapshot = systemInfo.measure();

        String uptime = systemInfo.getUptime();
        lblUptime.setText(uptime);
        lblUptimeDetail.setText(uptime);
        lblProcessCount.setText(String.valueOf(systemInfo.getProcessCount()));

        lblCpuPercent.setText(String.format("%.1f%%", snapshot.getCpuPercent()));
        barCpu.setProgress(Math.min(snapshot.getCpuPercent(), 100) / 100.0);
        lblCpuUtil.setText(String.format("%.1f%%", snapshot.getCpuPercent()));

        lblRamPercent.setText(String.format("%.1f%%", snapshot.getMemoryPercent()));
        barRam.setProgress(Math.min(snapshot.getMemoryPercent(), 100) / 100.0);
        lblRamDetail.setText(String.format("%.0f / %.0f MB", snapshot.getMemoryUsedMb(), snapshot.getMemoryTotalMb()));

        lblDiskRead.setText("Đọc: " + formatSpeed(snapshot.getDiskReadBps()));
        lblDiskWrite.setText("Ghi: " + formatSpeed(snapshot.getDiskWriteBps()));

        lblNetRx.setText("Nhận: " + formatSpeed(snapshot.getNetRxBps()));
        lblNetTx.setText("Gửi: " + formatSpeed(snapshot.getNetTxBps()));

        // Khối chi tiết RAM (nằm dưới, dữ liệu giống 4 thẻ trên nhưng trình bày khác).
        lblRamTotalInfo.setText(String.format("Tổng dung lượng: %.0f MB", snapshot.getMemoryTotalMb()));
        lblRamUtil.setText(String.format("%.1f%%", snapshot.getMemoryPercent()));
        lblRamUsed.setText(String.format("%.0f MB", snapshot.getMemoryUsedMb()));
        lblRamTotal.setText(String.format("%.0f MB", snapshot.getMemoryTotalMb()));
        lblRamFree.setText(String.format("%.0f MB", snapshot.getMemoryTotalMb() - snapshot.getMemoryUsedMb()));

        updateChart(cpuSeries, cpuHistory, snapshot.getCpuPercent());
        updateChart(ramSeries, ramHistory, snapshot.getMemoryPercent());
    }

    /**
     * Cập nhật 1 biểu đồ dạng vùng theo mô hình cửa sổ trượt (sliding window):
     * thêm giá trị mới, bỏ giá trị cũ nhất nếu vượt quá MAX_HISTORY_POINTS,
     * rồi dựng lại toàn bộ series với trục X đánh số 0..(kích thước-1).
     */
    private void updateChart(XYChart.Series<Number, Number> series, Deque<Double> history, double newValue) {
        history.addLast(newValue);
        if (history.size() > MAX_HISTORY_POINTS) {
            history.removeFirst();
        }

        series.getData().clear();
        int i = 0;
        for (double value : history) {
            series.getData().add(new XYChart.Data<>(i, value));
            i++;
        }
    }

    private static String formatSpeed(double bytesPerSecond) {
        if (bytesPerSecond >= 1024 * 1024) {
            return String.format("%.1f MB/s", bytesPerSecond / (1024 * 1024));
        }
        if (bytesPerSecond >= 1024) {
            return String.format("%.1f KB/s", bytesPerSecond / 1024);
        }
        return String.format("%.0f B/s", bytesPerSecond);
    }
}