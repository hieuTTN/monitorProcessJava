package com.app.monitorprocess.controllers;

import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.models.DangerousProcessEntry;
import com.app.monitorprocess.models.NotificationConfig;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.RiskScoringConfig;
import com.app.monitorprocess.models.ThresholdConfig;
import com.app.monitorprocess.service.DangerousProcessDbService;
import com.app.monitorprocess.service.HashService;
import com.app.monitorprocess.service.NotificationConfigService;
import com.app.monitorprocess.service.RiskScoringService;
import com.app.monitorprocess.service.ThresholdConfigService;
import com.app.monitorprocess.service.process.ProcessMonitorService;
import com.app.monitorprocess.utils.AppPaths;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.EmailUtil;
import com.app.monitorprocess.utils.TelegramUtil;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Controller cho trang Cấu hình (4 tab): Ngưỡng CPU/RAM, Chấm điểm rủi ro,
 * Thông báo Email/Telegram, CSDL tiến trình nguy hiểm.
 *
 * Mỗi tab nối trực tiếp với 1 service tương ứng (đọc/ghi file JSON qua
 * JsonUtil, đường dẫn lấy từ AppPaths - KHÔNG dùng chuỗi tương đối "Data/...").
 */
public class SettingsController {

    // ================= Services =================
    private final ThresholdConfigService thresholdService =
            new ThresholdConfigService(AppPaths.dataFile("threshold_config.json"));

    private final HashService hashService = new HashService();

    private final RiskScoringService riskScoringService = new RiskScoringService(
            AppPaths.dataFile("risk_scoring_config.json"),
            AppPaths.dataFile("known_hashes.json"),
            hashService);

    private final NotificationConfigService notificationService =
            new NotificationConfigService(AppPaths.dataFile("notification_config.json"));

    private final DangerousProcessDbService dangerousDbService =
            new DangerousProcessDbService(AppPaths.dataFile("dangerous_processes.json"), hashService);

    // ================= Tab 1: Ngưỡng CPU/RAM =================
    @FXML
    private CheckBox chkEnableCpu;

    @FXML
    private Slider sldCpu;

    @FXML
    private Label lblCpuValue;

    @FXML
    private CheckBox chkEnableRam;

    @FXML
    private Slider sldRam;

    @FXML
    private Label lblRamValue;

    @FXML
    private Button btnSaveThreshold;

    @FXML
    private Button btnResetThreshold;

    // ================= Tab 2: Chấm điểm rủi ro =================
    @FXML
    private CheckBox chkRiskEnabled;

    @FXML
    private Spinner<Integer> spnScoreTmp;

    @FXML
    private CheckBox chkHashCheck;

    @FXML
    private Spinner<Integer> spnScoreHashNotInDb;

    @FXML
    private Spinner<Integer> spnScoreExecChanged;

    @FXML
    private CheckBox chkCpuCheck;

    @FXML
    private Spinner<Integer> spnScoreHighCpu;

    @FXML
    private Spinner<Double> spnCpuForScoring;

    @FXML
    private CheckBox chkPortCheck;

    @FXML
    private Spinner<Integer> spnScoreUnusualPort;

    @FXML
    private Spinner<Double> spnDangerousThreshold;

    @FXML
    private ListView<Integer> lstTrustedPorts;

    @FXML
    private TextField txtNewPort;

    @FXML
    private Button btnAddPort;

    @FXML
    private Button btnRemovePort;

    @FXML
    private Button btnSaveRisk;

    @FXML
    private Button btnResetRisk;

    // ================= Tab 3: Thông báo Email/Telegram =================
    @FXML
    private CheckBox chkTelegram;

    @FXML
    private TextField txtBotToken;

    @FXML
    private TextField txtChatId;

    @FXML
    private Button btnTestTelegram;

    @FXML
    private CheckBox chkEmail;

    @FXML
    private TextField txtSmtpHost;

    @FXML
    private Spinner<Integer> spnSmtpPort;

    @FXML
    private CheckBox chkSmtpSsl;

    @FXML
    private TextField txtSmtpUser;

    @FXML
    private PasswordField pwdSmtpPassword;

    @FXML
    private TextField txtFromEmail;

    @FXML
    private TextField txtToEmail;

    @FXML
    private Button btnTestEmail;

    @FXML
    private Button btnSaveNotification;

    // ================= Tab 4: CSDL tiến trình nguy hiểm =================
    @FXML
    private TextField txtDbSearch;

    @FXML
    private Button btnDbAdd;

    @FXML
    private Button btnDbEdit;

    @FXML
    private Button btnDbDelete;

    @FXML
    private Button btnDbImport;

    @FXML
    private TableView<DangerousProcessEntry> dangerTable;

    @FXML
    private TableColumn<DangerousProcessEntry, String> colDbName;

    @FXML
    private TableColumn<DangerousProcessEntry, String> colDbSha256;

    @FXML
    private TableColumn<DangerousProcessEntry, String> colDbCategory;

    @FXML
    private TableColumn<DangerousProcessEntry, AlertSeverity> colDbSeverity;

    @FXML
    private TableColumn<DangerousProcessEntry, String> colDbDescription;

    @FXML
    private TableColumn<DangerousProcessEntry, String> colDbSource;

    @FXML
    private Label lblDbCount;

    private final ObservableList<DangerousProcessEntry> dangerousEntries = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        setupThresholdTab();
        setupRiskScoringTab();
        setupNotificationTab();
        setupDangerousDbTab();
    }

    // ============================================================
    // Tab 1: Ngưỡng CPU / RAM
    // ============================================================

    private void setupThresholdTab() {
        lblCpuValue.textProperty().bind(sldCpu.valueProperty().asString("%.0f%%"));
        lblRamValue.textProperty().bind(sldRam.valueProperty().asString("%.0f%%"));

        loadThresholdIntoUi(thresholdService.getConfig());
    }

    private void loadThresholdIntoUi(ThresholdConfig config) {
        chkEnableCpu.setSelected(config.isEnableCpuThreshold());
        sldCpu.setValue(config.getCpuThresholdPercent());
        chkEnableRam.setSelected(config.isEnableRamThreshold());
        sldRam.setValue(config.getRamThresholdPercent());
    }

    @FXML
    void onSaveThreshold(ActionEvent event) {
        ThresholdConfig config = new ThresholdConfig();
        config.setEnableCpuThreshold(chkEnableCpu.isSelected());
        config.setCpuThresholdPercent(sldCpu.getValue());
        config.setEnableRamThreshold(chkEnableRam.isSelected());
        config.setRamThresholdPercent(sldRam.getValue());

        try {
            thresholdService.save(config);
            ProcessMonitorService.getSharedInstance().reloadConfigs();
            showInfo("Đã lưu cấu hình ngưỡng CPU/RAM.");
        } catch (RuntimeException e) {
            showError("Không lưu được cấu hình ngưỡng: " + e.getMessage());
        }
    }

    @FXML
    void onResetThreshold(ActionEvent event) {
        // Chỉ đặt lại các control về giá trị mặc định - phải bấm "Lưu cấu hình" mới thực sự ghi
        // đè file, tránh mất cấu hình đang dùng chỉ vì bấm nhầm nút Khôi phục.
        loadThresholdIntoUi(new ThresholdConfig());
    }

    // ============================================================
    // Tab 2: Chấm điểm rủi ro
    // ============================================================

    private void setupRiskScoringTab() {
        spnScoreTmp.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 100, 30));
        spnScoreHashNotInDb.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 100, 20));
        spnScoreExecChanged.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 100, 30));
        spnScoreHighCpu.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 100, 15));
        spnScoreUnusualPort.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 100, 20));
        spnCpuForScoring.setValueFactory(new SpinnerValueFactory.DoubleSpinnerValueFactory(0, 100, 90, 1));
        spnDangerousThreshold.setValueFactory(new SpinnerValueFactory.DoubleSpinnerValueFactory(0, 100, 50, 1));

        lstTrustedPorts.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        loadRiskScoringIntoUi(riskScoringService.getConfig());
    }

    private void loadRiskScoringIntoUi(RiskScoringConfig config) {
        chkRiskEnabled.setSelected(config.isEnabled());

        spnScoreTmp.getValueFactory().setValue(config.getScoreRunningFromTmp());

        chkHashCheck.setSelected(config.isEnableHashDatabaseCheck());
        spnScoreHashNotInDb.getValueFactory().setValue(config.getScoreHashNotInDatabase());
        spnScoreExecChanged.getValueFactory().setValue(config.getScoreExecutableChanged());

        chkCpuCheck.setSelected(config.isEnableCpuCheck());
        spnScoreHighCpu.getValueFactory().setValue(config.getScoreHighCpu());
        spnCpuForScoring.getValueFactory().setValue(config.getCpuThresholdForScoring());

        chkPortCheck.setSelected(config.isEnablePortCheck());
        spnScoreUnusualPort.getValueFactory().setValue(config.getScoreUnusualPort());

        spnDangerousThreshold.getValueFactory().setValue(config.getDangerousThresholdPercent());

        lstTrustedPorts.setItems(FXCollections.observableArrayList(config.getTrustedPorts()));
    }

    @FXML
    void onAddPort(ActionEvent event) {
        String text = txtNewPort.getText() == null ? "" : txtNewPort.getText().trim();
        int port;
        try {
            port = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            showError("Cổng phải là một số nguyên.");
            return;
        }
        if (port < 1 || port > 65535) {
            showError("Cổng phải nằm trong khoảng 1-65535.");
            return;
        }
        if (lstTrustedPorts.getItems().contains(port)) {
            showError("Cổng " + port + " đã có trong danh sách.");
            return;
        }
        lstTrustedPorts.getItems().add(port);
        txtNewPort.clear();
    }

    @FXML
    void onRemovePort(ActionEvent event) {
        List<Integer> selected = List.copyOf(lstTrustedPorts.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            showError("Chọn ít nhất 1 cổng trong danh sách để xóa.");
            return;
        }
        lstTrustedPorts.getItems().removeAll(selected);
    }

    @FXML
    void onSaveRisk(ActionEvent event) {
        RiskScoringConfig config = new RiskScoringConfig();
        config.setEnabled(chkRiskEnabled.isSelected());

        config.setScoreRunningFromTmp(spnScoreTmp.getValue());

        config.setEnableHashDatabaseCheck(chkHashCheck.isSelected());
        config.setScoreHashNotInDatabase(spnScoreHashNotInDb.getValue());
        config.setScoreExecutableChanged(spnScoreExecChanged.getValue());

        config.setEnableCpuCheck(chkCpuCheck.isSelected());
        config.setScoreHighCpu(spnScoreHighCpu.getValue());
        config.setCpuThresholdForScoring(spnCpuForScoring.getValue());

        config.setEnablePortCheck(chkPortCheck.isSelected());
        config.setScoreUnusualPort(spnScoreUnusualPort.getValue());

        config.setDangerousThresholdPercent(spnDangerousThreshold.getValue());
        config.setTrustedPorts(List.copyOf(lstTrustedPorts.getItems()));

        try {
            riskScoringService.saveConfig(config);
            // Báo cho service quét tiến trình nạp lại, để điểm rủi ro cập nhật ngay không cần restart app.
            ProcessMonitorService.getSharedInstance().reloadConfigs();
            showInfo("Đã lưu cấu hình chấm điểm rủi ro.");
        } catch (RuntimeException e) {
            showError("Không lưu được cấu hình chấm điểm rủi ro: " + e.getMessage());
        }
    }

    @FXML
    void onResetRisk(ActionEvent event) {
        loadRiskScoringIntoUi(new RiskScoringConfig());
    }

    // ============================================================
    // Tab 3: Thông báo Email / Telegram
    // ============================================================

    private void setupNotificationTab() {
        spnSmtpPort.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 65535, 587));
        loadNotificationIntoUi(notificationService.getConfig());
    }

    private void loadNotificationIntoUi(NotificationConfig config) {
        chkTelegram.setSelected(config.isEnableTelegram());
        txtBotToken.setText(config.getTelegramBotToken());
        txtChatId.setText(config.getTelegramChatId());

        chkEmail.setSelected(config.isEnableEmail());
        txtSmtpHost.setText(config.getSmtpHost());
        spnSmtpPort.getValueFactory().setValue(config.getSmtpPort());
        chkSmtpSsl.setSelected(config.isSmtpUseSsl());
        txtSmtpUser.setText(config.getSmtpUsername());
        pwdSmtpPassword.setText(config.getSmtpPassword());
        txtFromEmail.setText(config.getFromEmail());
        txtToEmail.setText(config.getToEmail());
    }

    @FXML
    void onSaveNotification(ActionEvent event) {
        NotificationConfig config = new NotificationConfig();
        config.setEnableTelegram(chkTelegram.isSelected());
        config.setTelegramBotToken(txtBotToken.getText());
        config.setTelegramChatId(txtChatId.getText());

        config.setEnableEmail(chkEmail.isSelected());
        config.setSmtpHost(txtSmtpHost.getText());
        config.setSmtpPort(spnSmtpPort.getValue());
        config.setSmtpUseSsl(chkSmtpSsl.isSelected());
        config.setSmtpUsername(txtSmtpUser.getText());
        config.setSmtpPassword(pwdSmtpPassword.getText());
        config.setFromEmail(txtFromEmail.getText());
        config.setToEmail(txtToEmail.getText());

        try {
            notificationService.save(config);
            showInfo("Đã lưu cấu hình thông báo.");
        } catch (RuntimeException e) {
            showError("Không lưu được cấu hình thông báo: " + e.getMessage());
        }
    }

    @FXML
    void onTestTelegram(ActionEvent event) {
        String token = txtBotToken.getText() == null ? "" : txtBotToken.getText().trim();
        String chatId = txtChatId.getText() == null ? "" : txtChatId.getText().trim();
        if (token.isEmpty() || chatId.isEmpty()) {
            showError("Nhập đầy đủ Bot token và Chat ID trước khi gửi thử.");
            return;
        }

        btnTestTelegram.setDisable(true);
        new TelegramUtil(token, chatId)
                .sendMessageAsync("🔔 Tin nhắn thử nghiệm từ Process Monitor - cấu hình Telegram hoạt động tốt.")
                .thenAccept(success -> Platform.runLater(() -> {
                    btnTestTelegram.setDisable(false);
                    if (success) {
                        showInfo("Đã gửi tin nhắn thử tới Telegram thành công.");
                    } else {
                        showError("Gửi tin nhắn thử thất bại - kiểm tra lại Bot token/Chat ID.");
                    }
                }));
    }

    @FXML
    void onTestEmail(ActionEvent event) {
        String toEmail = txtToEmail.getText() == null ? "" : txtToEmail.getText().trim();
        if (toEmail.isEmpty()) {
            showError("Nhập Email nhận trước khi gửi thử.");
            return;
        }

        // LƯU Ý: EmailUtil hiện đang tự dùng 1 tài khoản SMTP hard-code sẵn trong code (không đọc
        // host/port/user/pass từ NotificationConfig), và sendEmail() chạy bất đồng bộ không trả về
        // kết quả thành công/thất bại. Nên nút này CHƯA thực sự kiểm tra đúng cấu hình SMTP vừa
        // nhập ở trên - cần sửa EmailUtil để nhận tham số cấu hình (giống cách TelegramUtil nhận
        // botToken/chatId qua constructor) và trả về CompletableFuture<Boolean> trước khi tin cậy
        // hoàn toàn vào kết quả của nút "Gửi email thử".
        new EmailUtil().sendEmail(toEmail, "[Process Monitor] Email thử nghiệm",
                "Đây là email thử nghiệm cấu hình cảnh báo từ Process Monitor.");
        showInfo("Đã gửi yêu cầu email thử tới " + toEmail + " (kiểm tra hộp thư đến/hộp thư rác).");
    }

    // ============================================================
    // Tab 4: CSDL tiến trình nguy hiểm
    // ============================================================

    private void setupDangerousDbTab() {
        colDbName.setCellValueFactory(new PropertyValueFactory<>("processName"));
        colDbSha256.setCellValueFactory(new PropertyValueFactory<>("sha256"));
        colDbCategory.setCellValueFactory(new PropertyValueFactory<>("category"));
        colDbSeverity.setCellValueFactory(new PropertyValueFactory<>("severity"));
        colDbDescription.setCellValueFactory(new PropertyValueFactory<>("description"));
        colDbSource.setCellValueFactory(new PropertyValueFactory<>("source"));

        FilteredList<DangerousProcessEntry> filtered = new FilteredList<>(dangerousEntries, e -> true);
        txtDbSearch.textProperty().addListener((obs, oldVal, newVal) -> {
            String keyword = newVal == null ? "" : newVal.trim().toLowerCase();
            filtered.setPredicate(entry -> keyword.isEmpty()
                    || entry.getProcessName().toLowerCase().contains(keyword)
                    || entry.getSha256().toLowerCase().contains(keyword)
                    || entry.getCategory().toLowerCase().contains(keyword)
                    || entry.getDescription().toLowerCase().contains(keyword));
            lblDbCount.setText(filtered.size() + " mục");
        });

        SortedList<DangerousProcessEntry> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(dangerTable.comparatorProperty());
        dangerTable.setItems(sorted);

        dangerTable.getSelectionModel().selectedItemProperty().addListener((obs, oldSel, newSel) -> {
            boolean hasSelection = newSel != null;
            btnDbEdit.setDisable(!hasSelection);
            btnDbDelete.setDisable(!hasSelection);
        });

        reloadDangerousEntries();
    }

    private void reloadDangerousEntries() {
        // Được gọi sau mọi thao tác thêm/sửa/xóa/nhập CSDL nguy hiểm -> đồng bộ sang service quét tiến trình.
        ProcessMonitorService.getSharedInstance().reloadConfigs();
        dangerousEntries.setAll(dangerousDbService.getAll());
        lblDbCount.setText(dangerousEntries.size() + " mục");
    }

    @FXML
    void onAddDangerous(ActionEvent event) {
        Optional<DangerousProcessEntry> result = showDangerousEntryDialog("Thêm tiến trình nguy hiểm", null);
        result.ifPresent(entry -> {
            ProcessActionResult actionResult = dangerousDbService.add(entry);
            if (actionResult.isSuccess()) {
                reloadDangerousEntries();
                showInfo(actionResult.getMessage());
            } else {
                showError(actionResult.getMessage());
            }
        });
    }

    @FXML
    void onEditDangerous(ActionEvent event) {
        DangerousProcessEntry selected = dangerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        String originalName = selected.getProcessName();

        Optional<DangerousProcessEntry> result = showDangerousEntryDialog("Sửa tiến trình nguy hiểm", selected);
        result.ifPresent(entry -> {
            ProcessActionResult actionResult = dangerousDbService.update(originalName, entry);
            if (actionResult.isSuccess()) {
                reloadDangerousEntries();
                showInfo(actionResult.getMessage());
            } else {
                showError(actionResult.getMessage());
            }
        });
    }

    @FXML
    void onDeleteDangerous(ActionEvent event) {
        DangerousProcessEntry selected = dangerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Xóa '" + selected.getProcessName() + "' khỏi CSDL tiến trình nguy hiểm?",
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(null);
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }

        ProcessActionResult result = dangerousDbService.remove(selected.getProcessName());
        if (result.isSuccess()) {
            reloadDangerousEntries();
            showInfo(result.getMessage());
        } else {
            showError(result.getMessage());
        }
    }

    @FXML
    void onImportDangerous(ActionEvent event) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Nhập CSDL tiến trình nguy hiểm từ file JSON");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("File JSON", "*.json"));

        File file = chooser.showOpenDialog(dangerTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        try {
            List<DangerousProcessEntry> imported = JsonUtil.readList(file.getAbsolutePath(), DangerousProcessEntry.class);
            int added = 0;
            for (DangerousProcessEntry entry : imported) {
                if (dangerousDbService.add(entry).isSuccess()) {
                    added++;
                }
            }
            reloadDangerousEntries();
            showInfo("Đã nhập " + added + "/" + imported.size() + " mục từ file " + file.getName() + ".");
        } catch (IOException e) {
            showError("Không đọc được file JSON: " + e.getMessage());
        }
    }

    /**
     * Hộp thoại thêm/sửa 1 mục CSDL nguy hiểm - tự dựng bằng code (không có form sẵn trong FXML
     * cho tab này, chỉ có bảng + các nút thao tác).
     */
    private Optional<DangerousProcessEntry> showDangerousEntryDialog(String title, DangerousProcessEntry existing) {
        Dialog<DangerousProcessEntry> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField name = new TextField(existing != null ? existing.getProcessName() : "");
        name.setPromptText("vd: xmrig, mimikatz");
        TextField sha256 = new TextField(existing != null ? existing.getSha256() : "");
        sha256.setPromptText("Bỏ trống nếu chỉ so khớp theo tên");
        TextField category = new TextField(existing != null ? existing.getCategory() : "");
        category.setPromptText("Malware, CryptoMiner, Rootkit, Backdoor...");
        ComboBox<AlertSeverity> severity = new ComboBox<>(FXCollections.observableArrayList(AlertSeverity.values()));
        severity.setValue(existing != null ? existing.getSeverity() : AlertSeverity.CRITICAL);
        TextField description = new TextField(existing != null ? existing.getDescription() : "");
        TextField source = new TextField(existing != null ? existing.getSource() : "");
        source.setPromptText("Tên file CSDL hoặc URL nguồn");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.getColumnConstraints().addAll(
                new ColumnConstraints(120), new ColumnConstraints(240));
        grid.addRow(0, new Label("Tên tiến trình"), name);
        grid.addRow(1, new Label("SHA-256"), sha256);
        grid.addRow(2, new Label("Phân loại"), category);
        grid.addRow(3, new Label("Mức độ"), severity);
        grid.addRow(4, new Label("Mô tả"), description);
        grid.addRow(5, new Label("Nguồn"), source);
        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(buttonType -> {
            if (buttonType != ButtonType.OK) {
                return null;
            }
            if (name.getText() == null || name.getText().isBlank()) {
                showError("Tên tiến trình không được để trống.");
                return null;
            }
            DangerousProcessEntry entry = new DangerousProcessEntry();
            entry.setProcessName(name.getText().trim());
            entry.setSha256(sha256.getText() == null ? "" : sha256.getText().trim());
            entry.setCategory(category.getText() == null ? "" : category.getText().trim());
            entry.setSeverity(severity.getValue());
            entry.setDescription(description.getText() == null ? "" : description.getText().trim());
            entry.setSource(source.getText() == null ? "" : source.getText().trim());
            return entry;
        });

        return dialog.showAndWait();
    }

    // ============================================================
    // Tiện ích chung
    // ============================================================

    private void showInfo(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        alert.setHeaderText(null);
        alert.showAndWait();
    }
}