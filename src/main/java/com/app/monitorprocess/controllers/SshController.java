package com.app.monitorprocess.controllers;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.NetworkConnection;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.service.process.ProcessMonitorService;
import com.app.monitorprocess.service.process.SshPortDetectionService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.Duration;

import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** Màn hình riêng cho cổng và kết nối SSH: xem và ngắt kết nối. */
public class SshController {

    private static final Set<String> SERVERS = Set.of("sshd", "sshd-session", "sshd-auth", "dropbear");

    @FXML private Button btnRefresh;
    @FXML private Button btnDisconnect;
    @FXML private Label lblPorts;
    @FXML private Label lblListen;
    @FXML private Label lblSessions;
    @FXML private Label lblWarnings;
    @FXML private Label lblUpdated;
    @FXML private TableView<SshRow> sshTable;
    @FXML private TableColumn<SshRow, String> colLevel;
    @FXML private TableColumn<SshRow, String> colKind;
    @FXML private TableColumn<SshRow, Number> colPort;
    @FXML private TableColumn<SshRow, String> colLocal;
    @FXML private TableColumn<SshRow, String> colRemote;
    @FXML private TableColumn<SshRow, Number> colPid;
    @FXML private TableColumn<SshRow, String> colProcess;
    @FXML private TableColumn<SshRow, String> colUser;
    @FXML private TableColumn<SshRow, String> colNote;

    private final ProcessMonitorService monitor = ProcessMonitorService.getSharedInstance();
    private final SshPortDetectionService detector = new SshPortDetectionService();
    private boolean loading;

    private record SshRow(AlertSeverity severity, String kind, boolean listening, int port,
                          String local, String remote, int pid, String process, String user, String note,
                          NetworkConnection connection) {
    }

    @FXML
    public void initialize() {
        colLevel.setCellValueFactory(d -> new ReadOnlyStringWrapper(
                d.getValue().severity() == null ? "Bình thường" : d.getValue().severity().getDisplayName()));
        colKind.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().kind()));
        colPort.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().port()));
        colLocal.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().local()));
        colRemote.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().remote()));
        colPid.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().pid()));
        colProcess.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().process()));
        colUser.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().user()));
        colNote.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().note()));

        sshTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(SshRow row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null || row.severity() == null) {
                    setStyle("");
                } else if (row.severity() == AlertSeverity.CRITICAL) {
                    setStyle("-fx-background-color: rgba(220,60,60,0.22);");
                } else {
                    setStyle("-fx-background-color: rgba(240,140,0,0.18);");
                }
            }
        });

        // Chỉ ngắt được kết nối đang hoạt động, không áp dụng cho cổng đang LISTEN.
        sshTable.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldRow, row) -> btnDisconnect.setDisable(row == null || row.listening()));

        sshTable.setPlaceholder(new Label("Chưa phát hiện cổng hoặc kết nối SSH."));
        lblPorts.setText("Cổng SSH cấu hình: " + new TreeSet<>(detector.getSshPorts()));

        Timeline timeline = new Timeline(new KeyFrame(Duration.seconds(5), e -> {
            // Chỉ quét khi màn hình này đang được hiển thị.
            if (sshTable.getScene() != null) {
                refresh();
            }
        }));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();

        refresh();
    }

    @FXML
    void onRefresh() {
        refresh();
    }

    @FXML
    void onDisconnect() {
        SshRow row = sshTable.getSelectionModel().getSelectedItem();
        if (row == null || row.listening()) {
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Ngắt kết nối " + row.local() + " ↔ " + row.remote()
                        + " (PID " + row.pid() + ", user " + row.user() + ")?\n"
                        + "Nếu đây là phiên SSH bạn đang dùng, bạn sẽ bị văng ra.",
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(null);
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }

        Thread.ofVirtual().start(() -> {
            ProcessActionResult result = disconnect(row.connection());
            Platform.runLater(() -> {
                Alert alert = new Alert(
                        result.isSuccess() ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR,
                        result.getMessage(), ButtonType.OK);
                alert.setHeaderText(null);
                alert.show();
                refresh();
            });
        });
    }

    /** Đóng đúng 1 socket TCP bằng "ss -K" (cần root), không kill tiến trình sshd. */
    private static ProcessActionResult disconnect(NetworkConnection c) {
        try {
            Process process = new ProcessBuilder(
                    "ss", "-H", "-K", "-t",
                    "dst", c.getRemoteAddress(), "dport", "=", ":" + c.getRemotePort(),
                    "src", c.getLocalAddress(), "sport", "=", ":" + c.getLocalPort())
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            int code = process.waitFor();

            // ss -K in ra socket đã đóng; không in gì nghĩa là không đóng được.
            if (code == 0 && !output.isEmpty() && !output.contains("Operation not permitted")) {
                return ProcessActionResult.ok("Đã ngắt kết nối với " + c.getRemoteAddress() + ".");
            }
            return ProcessActionResult.fail("Không ngắt được kết nối. Hãy chạy bằng root; "
                    + "kết nối cũng có thể đã đóng trước đó.\n" + output);
        } catch (IOException e) {
            return ProcessActionResult.fail("Không chạy được lệnh ss: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ProcessActionResult.fail("Thao tác bị gián đoạn.");
        }
    }

    private void refresh() {
        if (loading) {
            return;
        }
        loading = true;
        btnRefresh.setDisable(true);

        Thread.ofVirtual().start(() -> {
            try {
                List<SshRow> rows = collect();
                Platform.runLater(() -> show(rows));
            } catch (RuntimeException e) {
                Platform.runLater(() -> lblUpdated.setText("Lỗi: " + e.getMessage()));
            } finally {
                Platform.runLater(() -> {
                    loading = false;
                    btnRefresh.setDisable(false);
                });
            }
        });
    }

    private void show(List<SshRow> rows) {
        SshRow selected = sshTable.getSelectionModel().getSelectedItem();
        sshTable.getItems().setAll(rows);
        sshTable.sort();
        // Giữ nguyên dòng đang chọn sau khi tự làm mới.
        sshTable.getSelectionModel().clearSelection();
        if (selected != null) {
            sshTable.getItems().stream()
                    .filter(r -> r.local().equals(selected.local()) && r.remote().equals(selected.remote()))
                    .findFirst()
                    .ifPresent(r -> sshTable.getSelectionModel().select(r));
        }
        lblListen.setText("Đang mở: " + rows.stream().filter(SshRow::listening).count());
        lblSessions.setText("Kết nối: " + rows.stream().filter(r -> !r.listening()).count());
        lblWarnings.setText("Cảnh báo: " + rows.stream().filter(r -> r.severity() != null).count());
        lblUpdated.setText("Cập nhật: " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
    }

    /** scanForAnalysis: chỉ đọc dữ liệu, không gửi thông báo và không tự động kill. */
    private List<SshRow> collect() {
        List<SshRow> rows = new ArrayList<>();
        Set<Integer> alive = new HashSet<>();

        for (ProcessRowViewModel view : monitor.scanForAnalysis().rows()) {
            ProcessInfo p = view.getSnapshot().getInfo();
            alive.add(p.getPid());

            for (NetworkConnection c : view.getSnapshot().getConnections()) {
                List<AlertLog> alerts = detector.check(p, List.of(c));
                String kind = kindOf(p, c, alerts);
                if (kind == null) {
                    continue;
                }
                AlertSeverity severity = alerts.stream()
                        .map(AlertLog::getSeverity)
                        .max(Comparator.naturalOrder())
                        .orElse(null);
                boolean listening = "LISTEN".equals(c.getState());

                rows.add(new SshRow(severity, kind, listening, c.getLocalPort(),
                        c.getLocalAddress() + ":" + c.getLocalPort(),
                        listening ? "-" : c.getRemoteAddress() + ":" + c.getRemotePort(),
                        p.getPid(), p.getName(), p.getUserName(),
                        alerts.stream().map(AlertLog::getMessage).collect(Collectors.joining(" | ")),
                        c));
            }
        }

        detector.forgetDeadProcesses(alive);
        rows.sort(Comparator
                .comparing(SshRow::severity, Comparator.nullsLast(Comparator.<AlertSeverity>reverseOrder()))
                .thenComparingInt(SshRow::port));
        return rows;
    }

    /** Trả về null nếu kết nối không liên quan đến SSH. */
    private String kindOf(ProcessInfo p, NetworkConnection c, List<AlertLog> alerts) {
        boolean listening = "LISTEN".equals(c.getState());
        if (!listening && !"ESTABLISHED".equals(c.getState())) {
            return null;
        }
        if (alerts.stream().anyMatch(a -> a.getSeverity() == AlertSeverity.CRITICAL)) {
            return "SSH bất thường";
        }
        boolean sshPort = detector.getSshPorts().contains(c.getLocalPort());
        if (SERVERS.contains(p.getName())) {
            if (listening) {
                return sshPort ? "Server SSH" : "sshd mở cổng khác";
            }
            return sshPort ? "Phiên SSH đến" : "sshd chuyển tiếp";
        }
        if ("ssh".equals(p.getName())) {
            return listening ? "SSH tunnel" : "Kết nối của ssh client";
        }
        if (p.getPid() == 1 && listening && sshPort) {
            return "systemd (ssh.socket)";
        }
        return null;
    }
}