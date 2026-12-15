package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.BlockedIp;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.SshBruteForceConfig;
import com.app.monitorprocess.models.SshFailedLogin;
import com.app.monitorprocess.models.SshIpStats;
import com.app.monitorprocess.service.SshBruteForceService;
import com.app.monitorprocess.service.process.SshBlockService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.Duration;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tab "Brute-force" trong màn hình SSH: cấu hình ngưỡng và xem các IP đăng nhập sai nhiều lần. */
public class SshBruteForceController {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final String[] UNIT_NAMES = {"Giây", "Phút", "Giờ"};
    private static final long[] UNIT_SECONDS = {1, 60, 3600};

    private static final int MAX_IP_EVENTS = 500;
    private static final int MAX_LATEST_EVENTS = 200;

    @FXML private Spinner<Integer> spnAttempts;
    @FXML private Spinner<Integer> spnWindow;
    @FXML private ComboBox<String> cmbUnit;
    @FXML private CheckBox chkNotify;
    @FXML private Button btnSave;
    @FXML private Button btnBlock;
    @FXML private Button btnRefresh;
    @FXML private Label lblSuspects;
    @FXML private Label lblTotal;
    @FXML private Label lblSource;
    @FXML private Label lblUpdated;
    @FXML private Label lblDetail;
    @FXML private Label lblMessage;

    @FXML private TableView<IpRow> ipTable;
    @FXML private TableColumn<IpRow, String> colStatus;
    @FXML private TableColumn<IpRow, String> colIp;
    @FXML private TableColumn<IpRow, Number> colInWindow;
    @FXML private TableColumn<IpRow, Number> colMax;
    @FXML private TableColumn<IpRow, Number> colTotal;
    @FXML private TableColumn<IpRow, String> colFirst;
    @FXML private TableColumn<IpRow, String> colLast;
    @FXML private TableColumn<IpRow, String> colUsers;
    @FXML private TableColumn<IpRow, String> colBlocked;

    @FXML private TableView<SshFailedLogin> eventTable;
    @FXML private TableColumn<SshFailedLogin, String> colEvTime;
    @FXML private TableColumn<SshFailedLogin, String> colEvIp;
    @FXML private TableColumn<SshFailedLogin, String> colEvUser;
    @FXML private TableColumn<SshFailedLogin, Number> colEvPort;
    @FXML private TableColumn<SshFailedLogin, String> colEvMethod;
    @FXML private TableColumn<SshFailedLogin, String> colEvNote;

    private final SshBruteForceService service = SshBruteForceService.getSharedInstance();
    private SshBlockService blockService;
    private volatile Set<String> blockedIps = Set.of();
    private boolean refreshing;

    private record IpRow(SshIpStats stats, boolean blocked) {
    }

    @FXML
    public void initialize() {
        spnAttempts.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                1, SshBruteForceConfig.MAX_ATTEMPTS_LIMIT, SshBruteForceConfig.DEFAULT_MAX_ATTEMPTS));
        spnWindow.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 100_000, 1));
        cmbUnit.getItems().setAll(UNIT_NAMES);
        commitOnFocusLost(spnAttempts);
        commitOnFocusLost(spnWindow);
        applyConfigToForm(service.getConfig());

        initIpTable();
        initEventTable();

        // Giám sát chạy nền từ khi mở app; gọi lại ở đây chỉ để chắc chắn nó đã chạy.
        service.start();

        Timeline timeline = new Timeline(new KeyFrame(Duration.seconds(3), e -> {
            if (ipTable.getScene() != null) {
                refreshView();
            }
        }));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();

        refreshBlockedAsync(this::refreshView);
    }

    // ------------------------------------------------------------------
    // Bảng
    // ------------------------------------------------------------------

    private void initIpTable() {
        colStatus.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().stats().status().getDisplayName()));
        colIp.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().stats().ip()));
        colInWindow.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().stats().inWindow()));
        colMax.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().stats().maxInWindow()));
        colTotal.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().stats().total()));
        colFirst.setCellValueFactory(d -> new ReadOnlyStringWrapper(TIME.format(d.getValue().stats().first())));
        colLast.setCellValueFactory(d -> new ReadOnlyStringWrapper(TIME.format(d.getValue().stats().last())));
        colUsers.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().stats().usersLabel()));
        colBlocked.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().blocked() ? "Có" : ""));

        ipTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(IpRow row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) {
                    setStyle("");
                } else if (row.stats().status() == SshIpStats.Status.ACTIVE_ATTACK) {
                    setStyle("-fx-background-color: rgba(220,60,60,0.22);");
                } else if (row.stats().status() == SshIpStats.Status.DETECTED) {
                    setStyle("-fx-background-color: rgba(240,140,0,0.18);");
                } else {
                    setStyle("");
                }
            }
        });
        ipTable.setPlaceholder(new Label("Chưa ghi nhận lần đăng nhập SSH thất bại nào."));

        ipTable.getSelectionModel().selectedItemProperty().addListener((obs, oldRow, row) -> {
            btnBlock.setDisable(row == null || row.blocked());
            refreshDetail();
        });
    }

    private void initEventTable() {
        colEvTime.setCellValueFactory(d -> new ReadOnlyStringWrapper(TIME.format(d.getValue().time())));
        colEvIp.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().ip()));
        colEvUser.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().user()));
        colEvPort.setCellValueFactory(d -> new ReadOnlyIntegerWrapper(d.getValue().port()));
        colEvMethod.setCellValueFactory(d -> new ReadOnlyStringWrapper(methodLabel(d.getValue().method())));
        colEvNote.setCellValueFactory(d -> new ReadOnlyStringWrapper(
                d.getValue().invalidUser() ? "Tài khoản không tồn tại trên máy" : ""));
        eventTable.setPlaceholder(new Label("Chưa có dữ liệu."));
    }

    private static String methodLabel(String method) {
        return switch (method) {
            case "password" -> "Mật khẩu";
            case "publickey" -> "Khóa công khai";
            case "keyboard-interactive/pam" -> "Keyboard-interactive (PAM)";
            default -> method;
        };
    }

    // ------------------------------------------------------------------
    // Hiển thị
    // ------------------------------------------------------------------

    private void refreshView() {
        List<SshIpStats> stats = service.getStats();
        Set<String> blocked = blockedIps;

        IpRow selected = ipTable.getSelectionModel().getSelectedItem();
        String selectedIp = selected == null ? null : selected.stats().ip();

        refreshing = true;
        try {
            ipTable.getItems().setAll(stats.stream().map(s -> new IpRow(s, blocked.contains(s.ip()))).toList());
            if (selectedIp != null) {
                ipTable.getItems().stream()
                        .filter(r -> r.stats().ip().equals(selectedIp))
                        .findFirst()
                        .ifPresentOrElse(r -> ipTable.getSelectionModel().select(r),
                                () -> ipTable.getSelectionModel().clearSelection());
            }
        } finally {
            refreshing = false;
        }
        btnBlock.setDisable(ipTable.getSelectionModel().getSelectedItem() == null
                || ipTable.getSelectionModel().getSelectedItem().blocked());

        long attacking = stats.stream().filter(s -> s.status() == SshIpStats.Status.ACTIVE_ATTACK).count();
        long suspects = stats.stream().filter(s -> s.status() != SshIpStats.Status.WATCHING).count();
        lblSuspects.setText("IP brute-force: " + suspects + (attacking > 0 ? " (đang tấn công: " + attacking + ")" : ""));
        lblTotal.setText("Lần sai ghi nhận (24 giờ): " + service.getTotalEvents());
        lblSource.setText(service.getStatus());

        Instant polled = service.getLastPollAt();
        lblUpdated.setText(polled == null ? "Chưa đọc log"
                : "Cập nhật: " + LocalTime.ofInstant(polled, ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm:ss")));

        refreshDetail();
    }

    private void refreshDetail() {
        if (refreshing) {
            return;
        }
        IpRow selected = ipTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            lblDetail.setText("Các lần đăng nhập sai gần nhất (mọi IP, tối đa " + MAX_LATEST_EVENTS + ")");
            eventTable.getItems().setAll(service.getLatestEvents(MAX_LATEST_EVENTS));
        } else {
            String ip = selected.stats().ip();
            lblDetail.setText("Các lần đăng nhập sai của " + ip + " (mới nhất trước, tối đa " + MAX_IP_EVENTS + ")");
            eventTable.getItems().setAll(service.getEvents(ip, MAX_IP_EVENTS));
        }
    }

    // ------------------------------------------------------------------
    // Cấu hình
    // ------------------------------------------------------------------

    private void applyConfigToForm(SshBruteForceConfig cfg) {
        spnAttempts.getValueFactory().setValue(cfg.getMaxAttempts());
        long seconds = cfg.getWindowSeconds();
        int unit = seconds % 3600 == 0 ? 2 : seconds % 60 == 0 ? 1 : 0;
        cmbUnit.getSelectionModel().select(unit);
        spnWindow.getValueFactory().setValue((int) (seconds / UNIT_SECONDS[unit]));
        chkNotify.setSelected(cfg.isNotifyEnabled());
    }

    @FXML
    void onSave() {
        int attempts;
        int windowValue;
        try {
            attempts = readSpinner(spnAttempts);
            windowValue = readSpinner(spnWindow);
        } catch (NumberFormatException e) {
            lblMessage.setText("Giá trị không hợp lệ: số lần và thời gian phải là số nguyên dương.");
            return;
        }

        int unit = Math.max(0, cmbUnit.getSelectionModel().getSelectedIndex());
        long seconds = (long) windowValue * UNIT_SECONDS[unit];
        if (attempts < 1) {
            lblMessage.setText("Số lần đăng nhập sai phải từ 1 trở lên.");
            return;
        }
        if (seconds < 1) {
            lblMessage.setText("Khoảng thời gian phải từ 1 giây trở lên.");
            return;
        }
        if (seconds > SshBruteForceConfig.MAX_WINDOW_SECONDS) {
            lblMessage.setText("Khoảng thời gian tối đa là 24 giờ (thời gian ứng dụng lưu lịch sử đăng nhập sai).");
            return;
        }

        SshBruteForceConfig cfg = new SshBruteForceConfig();
        cfg.setMaxAttempts(attempts);
        cfg.setWindowSeconds(seconds);
        cfg.setNotifyEnabled(chkNotify.isSelected());
        try {
            service.saveConfig(cfg);
        } catch (RuntimeException e) {
            lblMessage.setText(e.getMessage());
            return;
        }
        lblMessage.setText("Đã lưu và áp dụng ngay: IP sai từ " + attempts + " lần trong "
                + SshBruteForceService.describeWindow(seconds) + " bị coi là brute-force.");
        refreshView();
    }

    @FXML
    void onReset() {
        applyConfigToForm(new SshBruteForceConfig());
        lblMessage.setText("Đã nạp giá trị mặc định vào form. Bấm \"Lưu cấu hình\" để áp dụng.");
    }

    private static int readSpinner(Spinner<Integer> spinner) {
        return Integer.parseInt(spinner.getEditor().getText().trim());
    }

    /** Spinner chỉ ghi nhận giá trị gõ tay khi nhấn Enter; ghi nhận luôn khi rời ô để hiển thị đúng. */
    private static void commitOnFocusLost(Spinner<Integer> spinner) {
        spinner.getEditor().focusedProperty().addListener((obs, was, focused) -> {
            if (focused) {
                return;
            }
            try {
                int v = Integer.parseInt(spinner.getEditor().getText().trim());
                SpinnerValueFactory.IntegerSpinnerValueFactory f =
                        (SpinnerValueFactory.IntegerSpinnerValueFactory) spinner.getValueFactory();
                f.setValue(Math.max(f.getMin(), Math.min(f.getMax(), v)));
            } catch (NumberFormatException e) {
                spinner.getEditor().setText(String.valueOf(spinner.getValue()));
            }
        });
    }

    // ------------------------------------------------------------------
    // Thao tác
    // ------------------------------------------------------------------

    @FXML
    void onRefresh() {
        btnRefresh.setDisable(true);
        Thread.ofVirtual().start(() -> {
            try {
                service.pollNow();
                loadBlocked();
            } finally {
                Platform.runLater(() -> {
                    btnRefresh.setDisable(false);
                    refreshView();
                });
            }
        });
    }

    @FXML
    void onBlock() {
        IpRow row = ipTable.getSelectionModel().getSelectedItem();
        if (row == null || row.blocked()) {
            return;
        }
        String ip = row.stats().ip();
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Chặn mọi kết nối SSH đến từ " + ip + " bằng nftables?\n"
                        + "Nếu đây là IP bạn đang dùng để SSH, bạn sẽ mất kết nối. Cần quyền root.",
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(null);
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }

        String note = "Brute-force SSH: " + row.stats().total() + " lần đăng nhập sai";
        btnBlock.setDisable(true);
        lblMessage.setText("Đang chặn " + ip + "...");
        Thread.ofVirtual().start(() -> {
            ProcessActionResult result;
            try {
                result = blockService().add(ip, note);
            } catch (RuntimeException e) {
                result = ProcessActionResult.fail(e.getMessage());
            }
            ProcessActionResult done = result;
            loadBlocked();
            Platform.runLater(() -> {
                lblMessage.setText(done.getMessage());
                if (!done.isSuccess()) {
                    Alert alert = new Alert(Alert.AlertType.ERROR, done.getMessage(), ButtonType.OK);
                    alert.setHeaderText(null);
                    alert.show();
                }
                refreshView();
            });
        });
    }

    private synchronized SshBlockService blockService() {
        if (blockService == null) {
            blockService = new SshBlockService();
        }
        return blockService;
    }

    /** Đọc danh sách IP đã chặn ở luồng nền để không làm đứng giao diện. */
    private void refreshBlockedAsync(Runnable afterOnFxThread) {
        Thread.ofVirtual().start(() -> {
            loadBlocked();
            Platform.runLater(afterOnFxThread);
        });
    }

    private void loadBlocked() {
        try {
            Set<String> set = new HashSet<>();
            for (BlockedIp b : blockService().getAll()) {
                set.add(b.getIp());
            }
            blockedIps = set;
        } catch (IOException | RuntimeException e) {
            // Không đọc được thì coi như chưa có IP nào bị chặn.
        }
    }
}