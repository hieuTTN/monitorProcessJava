package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.service.AlertHistoryService;
import com.app.monitorprocess.service.ChatDeepSeek;
import com.app.monitorprocess.service.process.ProcessMonitorService;
import com.app.monitorprocess.util.JsonUtil;
import com.app.monitorprocess.utils.AppPaths;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AiAnalysisController {

    private static final Path AI_CONFIG_PATH = Path.of(AppPaths.dataFile("deepseek_config.json"));
    private static final String API_KEY_FIELD = "apiKey";
    private static final String API_KEY_ENV = "DEEPSEEK_API_KEY";
    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");

    @FXML
    private Button btnAnalyze;

    @FXML
    private Button btnCancel;

    @FXML
    private Button btnClearResult;

    @FXML
    private Button btnCopyResult;

    @FXML
    private Button btnSaveResult;

    @FXML
    private CheckBox chkRememberApiKey;

    @FXML
    private DatePicker dpHistoryFrom;

    @FXML
    private DatePicker dpHistoryTo;

    @FXML
    private Label lblLastAnalyzedAt;

    @FXML
    private Label lblRealtimeSummary;

    @FXML
    private Label lblStatus;

    @FXML
    private VBox paneAlertLogOptions;

    @FXML
    private GridPane paneHistoryFilter;

    @FXML
    private VBox paneRealtimeOptions;

    @FXML
    private ProgressIndicator prgAnalyzing;

    @FXML
    private PasswordField pwdApiKey;

    @FXML
    private RadioButton rdoAlertSourceCurrent;

    @FXML
    private RadioButton rdoAlertSourceHistory;

    @FXML
    private RadioButton rdoOptionAlertLog;

    @FXML
    private RadioButton rdoOptionRealtime;

    @FXML
    private Spinner<Integer> spnHistoryLimit;

    @FXML
    private TextArea taResult;

    private final ProcessMonitorService processMonitor = ProcessMonitorService.getSharedInstance();
    private final AlertHistoryService alertHistoryService = new AlertHistoryService();

    private final ExecutorService aiExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "deepseek-ai-analysis");
        thread.setDaemon(true);
        return thread;
    });

    private Task<String> analysisTask;

    @FXML
    public void initialize() {
        SpinnerValueFactory.IntegerSpinnerValueFactory historyLimitFactory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 5000, 200, 50);
        spnHistoryLimit.setValueFactory(historyLimitFactory);

        loadApiKey();
        updateOptionUi();

        taResult.textProperty().addListener((observable, oldValue, newValue) -> {
            boolean hasResult = newValue != null && !newValue.isBlank();
            btnCopyResult.setDisable(!hasResult);
            btnSaveResult.setDisable(!hasResult);
            btnClearResult.setDisable(!hasResult);
        });

        btnCopyResult.setDisable(true);
        btnSaveResult.setDisable(true);
        btnClearResult.setDisable(true);
    }

    @FXML
    void onAlertSourceChanged(ActionEvent event) {
        updateAlertSourceUi();
    }

    @FXML
    void onAnalyze(ActionEvent event) {
        if (isRunning()) {
            return;
        }

        String apiKey = getApiKey();
        if (apiKey.isBlank()) {
            setStatus("Chưa có DeepSeek API key.", false);
            showMessage(Alert.AlertType.WARNING,
                    "Thiếu API key",
                    "Hãy nhập DeepSeek API key hoặc đặt biến môi trường DEEPSEEK_API_KEY.");
            pwdApiKey.requestFocus();
            return;
        }

        if (rdoAlertSourceHistory.isSelected()) {
            LocalDate from = dpHistoryFrom.getValue();
            LocalDate to = dpHistoryTo.getValue();
            if (from != null && to != null && from.isAfter(to)) {
                setStatus("Khoảng ngày không hợp lệ.", false);
                showMessage(Alert.AlertType.WARNING,
                        "Bộ lọc ngày không hợp lệ",
                        "Ngày bắt đầu không được lớn hơn ngày kết thúc.");
                return;
            }
        }

        if (chkRememberApiKey.isSelected()) {
            try {
                saveApiKey(apiKey);
            } catch (RuntimeException e) {
                setStatus("Không lưu được API key: " + rootMessage(e), false);
                showMessage(Alert.AlertType.ERROR,
                        "Không lưu được API key",
                        rootMessage(e));
                return;
            }
        } else {
            forgetSavedApiKey();
        }

        final boolean realtime = rdoOptionRealtime.isSelected();
        final boolean history = rdoAlertSourceHistory.isSelected();
        final int historyLimit = spnHistoryLimit.getValue();
        final LocalDate historyFrom = dpHistoryFrom.getValue();
        final LocalDate historyTo = dpHistoryTo.getValue();

        setRunning(true);
        setStatus(
                realtime
                        ? "Đang quét dữ liệu tiến trình và gửi sang DeepSeek..."
                        : history
                        ? "Đang đọc lịch sử cảnh báo và gửi sang DeepSeek..."
                        : "Đang lấy cảnh báo hiện tại và gửi sang DeepSeek...",
                false
        );

        Task<String> task = new Task<>() {
            @Override
            protected String call() {
                ChatDeepSeek deepSeek = new ChatDeepSeek(apiKey);

                if (realtime) {
                    ProcessMonitorService.ScanResult scan = processMonitor.scanForAnalysis();
                    if (scan == null || scan.rows() == null || scan.rows().isEmpty()) {
                        return "Không có tiến trình nào để phân tích.";
                    }
                    return deepSeek.analyzeRealtimeProcesses(scan.rows());
                }

                if (history) {
                    List<AlertHistoryService.AlertHistoryRecord> records =
                            loadHistory(historyLimit, historyFrom, historyTo);
                    return deepSeek.analyzeAlertHistory(records);
                }

                ProcessMonitorService.ScanResult scan = processMonitor.scanForAnalysis();
                List<AlertLog> currentAlerts = collectCurrentAlerts(scan);
                return deepSeek.analyzeAlertLogs(currentAlerts);
            }
        };

        analysisTask = task;

        task.setOnSucceeded(worker -> {
            String result = task.getValue();
            taResult.setText(result == null ? "" : result);
            lblLastAnalyzedAt.setText("Lần cuối: " + LocalDateTime.now().format(DISPLAY_TIME));
            setRunning(false);
            setStatus("Phân tích hoàn tất.", false);
        });

        task.setOnCancelled(worker -> {
            setRunning(false);
            setStatus("Đã hủy phân tích.", false);
        });

        task.setOnFailed(worker -> {
            Throwable error = task.getException();
            setRunning(false);
            setStatus("Phân tích thất bại: " + rootMessage(error), true);
        });

        aiExecutor.submit(task);
    }

    @FXML
    void onCancel(ActionEvent event) {
        if (analysisTask != null && analysisTask.isRunning()) {
            analysisTask.cancel(true);
            setStatus("Đang hủy yêu cầu...", false);
        }
    }

    @FXML
    void onClearResult(ActionEvent event) {
        taResult.clear();
        lblLastAnalyzedAt.setText("Chưa phân tích lần nào");
        setStatus("", false);
    }

    @FXML
    void onCopyResult(ActionEvent event) {
        String result = taResult.getText();
        if (result == null || result.isBlank()) {
            return;
        }

        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(result);
        clipboard.setContent(content);

        setStatus("Đã sao chép kết quả vào clipboard.", false);
    }

    @FXML
    void onOptionChanged(ActionEvent event) {
        updateOptionUi();
    }

    @FXML
    void onSaveResult(ActionEvent event) {
        String result = taResult.getText();
        if (result == null || result.isBlank()) {
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Lưu kết quả phân tích AI");
        chooser.setInitialFileName(
                "ai-analysis-" + LocalDateTime.now().format(
                        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt"
        );
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Text files (*.txt)", "*.txt"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("All files (*.*)", "*.*"));

        File file = chooser.showSaveDialog(btnSaveResult.getScene().getWindow());
        if (file == null) {
            return;
        }

        try {
            Files.writeString(file.toPath(), result, StandardCharsets.UTF_8);
            setStatus("Đã lưu kết quả: " + file.getAbsolutePath(), false);
        } catch (IOException e) {
            setStatus("Không lưu được kết quả: " + rootMessage(e), true);
            showMessage(Alert.AlertType.ERROR,
                    "Lưu kết quả thất bại",
                    rootMessage(e));
        }
    }

    private void updateOptionUi() {
        boolean useRealtime = rdoOptionRealtime.isSelected();

        paneAlertLogOptions.setVisible(!useRealtime);
        paneAlertLogOptions.setManaged(!useRealtime);

        paneRealtimeOptions.setVisible(useRealtime);
        paneRealtimeOptions.setManaged(useRealtime);

        updateAlertSourceUi();

        if (useRealtime) {
            ProcessMonitorService.ScanResult latest = processMonitor.getLastScanResult();
            int count = latest == null || latest.rows() == null ? 0 : latest.rows().size();
            lblRealtimeSummary.setText(
                    count > 0
                            ? "Dữ liệu quét gần nhất: " + count
                            + " tiến trình. Khi bấm Phân tích, hệ thống sẽ quét lại để lấy dữ liệu mới nhất."
                            : "Chưa có dữ liệu quét. Khi bấm Phân tích, hệ thống sẽ quét danh sách tiến trình hiện tại."
            );
        }
    }

    private void updateAlertSourceUi() {
        boolean useHistory = rdoAlertSourceHistory.isSelected();
        paneHistoryFilter.setDisable(!useHistory);
    }

    private List<AlertHistoryService.AlertHistoryRecord> loadHistory(
            int limit,
            LocalDate from,
            LocalDate to
    ) {
        List<AlertHistoryService.AlertHistoryRecord> records;

        if (from != null || to != null) {
            records = alertHistoryService.findByDate(from, to);
            if (records.size() > limit) {
                records = new ArrayList<>(records.subList(0, limit));
            }
        } else {
            records = alertHistoryService.findLatest(limit);
        }

        return records;
    }

    private static List<AlertLog> collectCurrentAlerts(ProcessMonitorService.ScanResult scan) {
        if (scan == null || scan.rows() == null || scan.rows().isEmpty()) {
            return List.of();
        }

        List<AlertLog> alerts = new ArrayList<>();
        scan.rows().forEach(row -> {
            if (row.getSnapshot() != null && row.getSnapshot().getAlerts() != null) {
                alerts.addAll(row.getSnapshot().getAlerts());
            }
        });
        return alerts;
    }

    private String getApiKey() {
        String typed = pwdApiKey.getText() == null ? "" : pwdApiKey.getText().trim();
        if (!typed.isBlank()) {
            return typed;
        }

        String environmentKey = System.getenv(API_KEY_ENV);
        return environmentKey == null ? "" : environmentKey.trim();
    }

    @SuppressWarnings("unchecked")
    private void loadApiKey() {
        try {
            Map<String, Object> config = JsonUtil.readValue(
                    AI_CONFIG_PATH.toString(), Map.class);

            Object value = config == null ? null : config.get(API_KEY_FIELD);
            if (value instanceof String saved && !saved.isBlank()) {
                pwdApiKey.setText(saved);
                chkRememberApiKey.setSelected(true);
            }
        } catch (IOException ignored) {
            // Không có file cấu hình hoặc file bị hỏng -> dùng field/ENV.
        }

        pwdApiKey.setPromptText(
                "Dán API key DeepSeek (để trống nếu dùng DEEPSEEK_API_KEY)"
        );
    }

    private void saveApiKey(String apiKey) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put(API_KEY_FIELD, apiKey);
        try {
            JsonUtil.writeValue(AI_CONFIG_PATH.toString(), config);
        } catch (IOException e) {
            throw new RuntimeException("Không ghi được cấu hình DeepSeek", e);
        }
    }

    private void forgetSavedApiKey() {
        try {
            Files.deleteIfExists(AI_CONFIG_PATH);
        } catch (IOException ignored) {
            // Không cản trở việc gọi API nếu không xóa được file cấu hình cũ.
        }
    }

    private boolean isRunning() {
        return analysisTask != null && analysisTask.isRunning();
    }

    private void setRunning(boolean running) {
        Runnable update = () -> {
            btnAnalyze.setDisable(running);
            btnCancel.setDisable(!running);
            prgAnalyzing.setVisible(running);
            prgAnalyzing.setManaged(running);
            pwdApiKey.setDisable(running);
            chkRememberApiKey.setDisable(running);
            rdoOptionAlertLog.setDisable(running);
            rdoOptionRealtime.setDisable(running);
            rdoAlertSourceCurrent.setDisable(running);
            rdoAlertSourceHistory.setDisable(running);
            spnHistoryLimit.setDisable(running || !rdoAlertSourceHistory.isSelected());
            dpHistoryFrom.setDisable(running || !rdoAlertSourceHistory.isSelected());
            dpHistoryTo.setDisable(running || !rdoAlertSourceHistory.isSelected());
        };

        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    private void setStatus(String message, boolean error) {
        Runnable update = () -> {
            lblStatus.setText(message == null ? "" : message);
            lblStatus.getStyleClass().remove("error-text");
            if (error && !lblStatus.getStyleClass().contains("error-text")) {
                lblStatus.getStyleClass().add("error-text");
            }
        };

        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    private void showMessage(Alert.AlertType type, String title, String message) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> showMessage(type, title, message));
            return;
        }

        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message == null ? "" : message);
        alert.showAndWait();
    }

    private static String rootMessage(Throwable error) {
        if (error == null) {
            return "Không rõ nguyên nhân.";
        }

        Throwable current = error;
        while (current.getCause() != null
                && current.getCause() != current
                && (current.getMessage() == null || current.getMessage().isBlank())) {
            current = current.getCause();
        }

        String message = current.getMessage();
        return message == null || message.isBlank()
                ? current.getClass().getSimpleName()
                : message;
    }
}
