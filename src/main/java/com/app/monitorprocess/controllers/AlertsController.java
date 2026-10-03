package com.app.monitorprocess.controllers;

import com.app.monitorprocess.dto.PageResult;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.service.AlertHistoryService;
import com.app.monitorprocess.service.AlertReportExportService;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.Region;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class AlertsController {

    @FXML private TableView<AlertHistoryRow> alertTable;
    @FXML private Button btnClear;
    @FXML private Button btnExportCsv;
    @FXML private Button btnExportPdf;
    @FXML private Button btnResetFilter;

    @FXML private ComboBox<String> cboSeverity;
    @FXML private ComboBox<String> cboType;

    @FXML private TableColumn<AlertHistoryRow, String> colTime;
    @FXML private TableColumn<AlertHistoryRow, Number> colPid;
    @FXML private TableColumn<AlertHistoryRow, String> colProcess;
    @FXML private TableColumn<AlertHistoryRow, String> colUser;
    @FXML private TableColumn<AlertHistoryRow, String> colType;
    @FXML private TableColumn<AlertHistoryRow, String> colSeverity;
    @FXML private TableColumn<AlertHistoryRow, String> colAction;
    @FXML private TableColumn<AlertHistoryRow, String> colMessage;
    @FXML private TableColumn<AlertHistoryRow, String> colExePath;

    @FXML private DatePicker dpFrom;
    @FXML private DatePicker dpTo;

    @FXML private Label lblCritical;
    @FXML private Label lblInfo;
    @FXML private Label lblTotal;
    @FXML private Label lblWarning;

    @FXML private TextField txtSearch;
    @FXML private Pagination pagination;

    private final AlertHistoryService historyService = new AlertHistoryService();
    private final AlertReportExportService reportExport = new AlertReportExportService();

    private static final int PAGE_SIZE = 50;

    /**
     * Luôn giữ bộ lọc hiện tại của UI.
     * Table, statistics và export đều sử dụng cùng một snapshot.
     */
    private volatile AlertHistoryService.AlertFilter currentFilter =
            AlertHistoryService.AlertFilter.empty();

    @FXML
    void onClearHistory(ActionEvent event) {
        Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Bạn có chắc muốn xóa toàn bộ lịch sử cảnh báo?",
                ButtonType.YES,
                ButtonType.NO
        );
        confirm.setHeaderText("Xóa toàn bộ lịch sử");

        confirm.showAndWait().ifPresent(button -> {
            if (button == ButtonType.YES) {
                CompletableFuture
                        .runAsync(historyService::deleteAll)
                        .thenRun(this::refreshFilteredData)
                        .exceptionally(error -> {
                            showError("Không thể xóa lịch sử", error);
                            return null;
                        });
            }
        });
    }

    @FXML
    void onRefresh(ActionEvent event) {
        refreshFilteredData();
    }

    @FXML
    void onExportCsv(ActionEvent event) {
        export(false);
    }

    @FXML
    void onExportPdf(ActionEvent event) {
        export(true);
    }

    @FXML
    void onResetFilter(ActionEvent event) {
        txtSearch.clear();
        cboSeverity.getSelectionModel().selectFirst();
        cboType.getSelectionModel().selectFirst();
        dpFrom.setValue(null);
        dpTo.setValue(null);
        applyFilters();
    }

    private void export(boolean pdf) {
        AlertHistoryService.AlertFilter filter = currentFilter;

        CompletableFuture
                .supplyAsync(() -> historyService.findAll(filter))
                .thenAccept(records -> {
                    try {
                        Path directory = Path.of(
                                System.getProperty("user.home"),
                                "monitor-process",
                                "reports"
                        );

                        if (pdf) {
                            String timestamp = java.time.LocalDateTime.now()
                                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                            Path dir = AlertReportExportService.getActualUserHome().resolve(Path.of("monitor-process", "report"));
                            Files.createDirectories(dir);
                            Path file = dir.resolve(
                                    "lich_su_canh_bao_" + timestamp + ".pdf"
                            );

                            reportExport.exportPdf(records, filter, file);
                            showInfo("Đã xuất PDF", "File:\n" + file +
                                    "\nSố bản ghi: " + records.size());
                        }
                        else {
                            Path file = reportExport.exportCsv(records, directory);
                            showInfo("Đã xuất CSV", "File:\n" + file +
                                    "\nSố bản ghi: " + records.size());
                        }
                    } catch (Exception error) {
                        showError("Lỗi xuất báo cáo", error);
                    }
                })
                .exceptionally(error -> {
                    showError("Không thể lấy dữ liệu để xuất báo cáo", error);
                    return null;
                });
    }

    private void loadPage(int pageIndex) {
        AlertHistoryService.AlertFilter filter = currentFilter;

        CompletableFuture
                .supplyAsync(() -> historyService.findPage(
                        pageIndex,
                        PAGE_SIZE,
                        filter
                ))
                .thenAccept(this::updateTable)
                .exceptionally(error -> {
                    showError("Không thể tải lịch sử cảnh báo", error);
                    return null;
                });
    }

    private void updateTable(PageResult<AlertHistoryService.AlertHistoryRecord> page) {
        Platform.runLater(() -> {
            alertTable.getItems().setAll(
                    page.items()
                            .stream()
                            .map(AlertHistoryRow::new)
                            .toList()
            );

            int pageCount = (int) Math.ceil(
                    (double) page.totalItems() / PAGE_SIZE
            );

            int safePageCount = Math.max(pageCount, 1);
            pagination.setPageCount(safePageCount);

            if (pagination.getCurrentPageIndex() >= safePageCount) {
                pagination.setCurrentPageIndex(safePageCount - 1);
            }
        });
    }

    private void loadStatistics() {
        AlertHistoryService.AlertFilter filter = currentFilter;

        CompletableFuture.supplyAsync(() -> {
            long total = historyService.count(filter);
            long critical = historyService.countBySeverity(
                    filter, AlertSeverity.CRITICAL);
            long warning = historyService.countBySeverity(
                    filter, AlertSeverity.WARNING);
            long info = historyService.countBySeverity(
                    filter, AlertSeverity.INFO);

            return new long[]{total, critical, warning, info};
        }).thenAccept(values -> Platform.runLater(() -> {
            lblTotal.setText("Tổng: " + values[0]);
            lblCritical.setText("Critical: " + values[1]);
            lblWarning.setText("Warning: " + values[2]);
            lblInfo.setText("Info: " + values[3]);
        })).exceptionally(error -> {
            showError("Không thể tải thống kê", error);
            return null;
        });
    }

    private void applyFilters() {
        LocalDate from = dpFrom.getValue();
        LocalDate to = dpTo.getValue();

        if (from != null && to != null && from.isAfter(to)) {
            showInfo("Bộ lọc ngày không hợp lệ",
                    "Ngày bắt đầu không được lớn hơn ngày kết thúc.");
            return;
        }

        currentFilter = new AlertHistoryService.AlertFilter(
                txtSearch.getText(),
                selectedFilterValue(cboSeverity, "Mọi mức độ"),
                selectedFilterValue(cboType, "Mọi loại cảnh báo"),
                from,
                to
        );

        pagination.setCurrentPageIndex(0);
        loadStatistics();
        loadPage(0);
    }

    private static String selectedFilterValue(
            ComboBox<String> combo,
            String allValue
    ) {
        String value = combo.getValue();
        return value == null || value.equals(allValue) ? null : value;
    }

    private void refreshFilteredData() {
        Platform.runLater(() -> {
            pagination.setCurrentPageIndex(0);
            loadStatistics();
            loadPage(0);
        });
    }

    @FXML
    public void initialize() {
        colTime.setCellValueFactory(data -> data.getValue().timeProperty());
        colPid.setCellValueFactory(data -> data.getValue().pidProperty());
        colProcess.setCellValueFactory(data -> data.getValue().processProperty());
        colUser.setCellValueFactory(data -> data.getValue().userProperty());
        colType.setCellValueFactory(data -> data.getValue().typeProperty());
        colSeverity.setCellValueFactory(data -> data.getValue().severityProperty());
        colAction.setCellValueFactory(data -> data.getValue().actionProperty());
        colMessage.setCellValueFactory(data -> data.getValue().messageProperty());
        colExePath.setCellValueFactory(data -> data.getValue().exePathProperty());

        txtSearch.textProperty().addListener((obs, oldValue, newValue) ->
                applyFilters());

        cboSeverity.valueProperty().addListener((obs, oldValue, newValue) ->
                applyFilters());

        cboType.valueProperty().addListener((obs, oldValue, newValue) ->
                applyFilters());

        dpFrom.valueProperty().addListener((obs, oldValue, newValue) ->
                applyFilters());

        dpTo.valueProperty().addListener((obs, oldValue, newValue) ->
                applyFilters());

        pagination.currentPageIndexProperty().addListener(
                (obs, oldValue, newValue) ->
                        loadPage(newValue.intValue())
        );

        currentFilter = AlertHistoryService.AlertFilter.empty();
        loadStatistics();
        loadPage(0);
    }

    private void showInfo(String title, String message) {
        Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
            alert.show();
        });
    }

    private void showError(String title, Throwable error) {
        Throwable root = rootCause(error);
        String message = root.getMessage() == null
                ? root.toString()
                : root.getMessage();

        Platform.runLater(() -> {
            Alert alert = new Alert(
                    Alert.AlertType.ERROR,
                    message,
                    ButtonType.OK
            );
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
            alert.show();
        });
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null) {
            current = current.getCause();
        }
        return current == null ? error : current;
    }
}
