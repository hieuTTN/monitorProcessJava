package com.app.monitorprocess.controllers;

import com.app.monitorprocess.models.AlertLog;
import com.app.monitorprocess.models.NetworkConnection;
import com.app.monitorprocess.models.ProcessActionResult;
import com.app.monitorprocess.models.ProcessInfo;
import com.app.monitorprocess.service.HashService;
import com.app.monitorprocess.service.process.ProcessMonitorService;
import com.app.monitorprocess.service.process.ReportExportService;
import com.app.monitorprocess.utils.AppPaths;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.Region;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Controller cho màn hình Quản lý tiến trình.
 *
 * <p>
 * Controller chỉ xử lý:
 *
 * <ul>
 *     <li>UI</li>
 *     <li>Search</li>
 *     <li>Filter</li>
 *     <li>Sort</li>
 *     <li>Refresh</li>
 *     <li>Hiển thị detail</li>
 *     <li>Export</li>
 * </ul>
 *
 * <p>
 * Toàn bộ nghiệp vụ scan process nằm trong
 * ProcessMonitorService.
 */
public class ProcessListController {

    /*
     * =============================================================
     * FXML CONTROLS
     * =============================================================
     */

    @FXML
    private Button btnContinue;

    @FXML
    private Button btnExportCsv;

    @FXML
    private Button btnExportPdf;

    @FXML
    private Button btnKill;

    @FXML
    private Button btnRefresh;

    @FXML
    private Button btnRestart;

    @FXML
    private Button btnStop;

    @FXML
    private ComboBox<String> cboFilter;

    @FXML
    private ComboBox<String> cboSort;

    @FXML
    private TableColumn<ProcessRowViewModel, Integer> colPid;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colName;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colUser;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colState;

    @FXML
    private TableColumn<ProcessRowViewModel, Number> colCpu;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colRam;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colIoRead;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colIoWrite;

    @FXML
    private TableColumn<ProcessRowViewModel, Number> colRisk;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colAlert;

    @FXML
    private TableColumn<ProcessRowViewModel, String> colExePath;

    @FXML
    private TableColumn<NetworkConnection, String> colNetProto;

    @FXML
    private TableColumn<NetworkConnection, String> colNetLocalAddr;

    @FXML
    private TableColumn<NetworkConnection, Number> colNetLocalPort;

    @FXML
    private TableColumn<NetworkConnection, String> colNetRemoteAddr;

    @FXML
    private TableColumn<NetworkConnection, Number> colNetRemotePort;

    @FXML
    private TableColumn<NetworkConnection, String> colNetState;

    @FXML
    private TableColumn<NetworkConnection, String> colPorts;

    @FXML
    private Label lblDetailCmdLine;

    @FXML
    private Label lblDetailExePath;

    @FXML
    private Label lblDetailPid;

    @FXML
    private Label lblDetailRisk;

    @FXML
    private Label lblDetailSha256;

    @FXML
    private Label lblDetailStart;

    @FXML
    private Label lblDetailState;

    @FXML
    private Label lblDetailUser;

    @FXML
    private Label lblLastRefresh;

    @FXML
    private Label lblTotalProcesses;

    @FXML
    private Label lblWarningCount;

    @FXML
    private ListView<String> lstProcessAlerts;

    @FXML
    private TableView<NetworkConnection> networkTable;

    @FXML
    private TableView<ProcessRowViewModel> processTable;

    @FXML
    private ToggleButton tglAutoRefresh;

    @FXML
    private TextField txtSearch;

    /*
     * =============================================================
     * SERVICES
     * =============================================================
     *
     * Chỉ còn service trung tâm + những service thật sự cần
     * trực tiếp cho UI.
     */

    private final ProcessMonitorService processMonitor =
            new ProcessMonitorService();

    private final HashService hashService =
            new HashService();

    private final ReportExportService reportExport =
            new ReportExportService();

    /*
     * =============================================================
     * DATA
     * =============================================================
     */

    private final ObservableList<ProcessRowViewModel> rows =
            FXCollections.observableArrayList();

    private final ObservableList<NetworkConnection> networkRows =
            FXCollections.observableArrayList();

    /**
     * Danh sách đầy đủ.
     *
     * <p>
     * Search/filter/sort chỉ thao tác trên danh sách này,
     * không phải scan /proc lại.
     */
    private List<ProcessRowViewModel> allRows =
            List.of();

    private ScheduledExecutorService scheduler;

    /**
     * Tránh 2 lần scan chạy đồng thời.
     */
    private volatile boolean refreshRunning;

    private ProcessRowViewModel selectedRow;

    /*
     * =============================================================
     * INITIALIZE
     * =============================================================
     */

    @FXML
    public void initialize() {

        configureTables();

        processTable.setItems(
                rows
        );

        networkTable.setItems(
                networkRows
        );

        /*
         * Search.
         */
        txtSearch.textProperty()
                .addListener(
                        (observable, oldValue, newValue) ->
                                applyFilter()
                );

        /*
         * Filter.
         */
        cboFilter.valueProperty()
                .addListener(
                        (observable, oldValue, newValue) ->
                                applyFilter()
                );

        /*
         * Sort.
         */
        cboSort.valueProperty()
                .addListener(
                        (observable, oldValue, newValue) ->
                                applyFilter()
                );

        /*
         * Select process.
         */
        processTable
                .getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (observable, oldValue, newValue) ->
                                selectRow(newValue)
                );

        /*
         * Auto refresh.
         */
        tglAutoRefresh
                .selectedProperty()
                .addListener(
                        (observable, oldValue, enabled) -> {

                            if (enabled) {
                                scheduleRefresh();
                            }
                        }
                );

        /*
         * Tạo scheduler trước.
         */
        scheduler =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {

                            Thread thread =
                                    new Thread(
                                            runnable,
                                            "process-monitor-refresh"
                                    );

                            thread.setDaemon(true);

                            return thread;
                        }
                );

        /*
         * Refresh định kỳ.
         *
         * Không refresh trực tiếp trên JavaFX Application Thread.
         */
        scheduler.scheduleAtFixedRate(
                () -> {

                    if (tglAutoRefresh != null
                            && tglAutoRefresh.isSelected()) {

                        refreshAsync();
                    }

                },
                3,
                3,
                TimeUnit.SECONDS
        );

        /*
         * Scan lần đầu.
         */
        refreshAsync();
    }

    /*
     * =============================================================
     * TABLE CONFIGURATION
     * =============================================================
     */

    private void configureTables() {

        /*
         * Process table.
         */
        colPid.setCellValueFactory(
                new PropertyValueFactory<>("pid")
        );

        colName.setCellValueFactory(
                new PropertyValueFactory<>("name")
        );

        colUser.setCellValueFactory(
                new PropertyValueFactory<>("user")
        );

        colState.setCellValueFactory(
                new PropertyValueFactory<>("state")
        );

        colCpu.setCellValueFactory(
                new PropertyValueFactory<>("cpu")
        );

        colRam.setCellValueFactory(
                new PropertyValueFactory<>("ram")
        );

        colIoRead.setCellValueFactory(
                new PropertyValueFactory<>("ioRead")
        );

        colIoWrite.setCellValueFactory(
                new PropertyValueFactory<>("ioWrite")
        );

        colPorts.setCellValueFactory(
                new PropertyValueFactory<>("ports")
        );

        colRisk.setCellValueFactory(
                new PropertyValueFactory<>("risk")
        );

        colAlert.setCellValueFactory(
                new PropertyValueFactory<>("alert")
        );

        colExePath.setCellValueFactory(
                new PropertyValueFactory<>("exePath")
        );

        /*
         * Network table.
         */
        colNetProto.setCellValueFactory(
                new PropertyValueFactory<>("protocol")
        );

        colNetLocalAddr.setCellValueFactory(
                new PropertyValueFactory<>("localAddress")
        );

        colNetLocalPort.setCellValueFactory(
                new PropertyValueFactory<>("localPort")
        );

        colNetRemoteAddr.setCellValueFactory(
                new PropertyValueFactory<>("remoteAddress")
        );

        colNetRemotePort.setCellValueFactory(
                new PropertyValueFactory<>("remotePort")
        );

        colNetState.setCellValueFactory(
                new PropertyValueFactory<>("state")
        );

        /*
         * Highlight process có cảnh báo.
         */
        processTable.setRowFactory(
                tableView -> {

                    TableRow<ProcessRowViewModel> row =
                            new TableRow<>();

                    row.itemProperty()
                            .addListener(
                                    (observable,
                                     oldItem,
                                     newItem) ->
                                            updateRowStyle(
                                                    row,
                                                    newItem
                                            )
                            );

                    row.selectedProperty()
                            .addListener(
                                    (observable,
                                     oldSelected,
                                     selected) ->
                                            updateRowStyle(
                                                    row,
                                                    row.getItem()
                                            )
                            );

                    return row;
                }
        );
    }

    private void updateRowStyle(
            TableRow<ProcessRowViewModel> row,
            ProcessRowViewModel item
    ) {

        if (item != null
                && item.isSuspicious()) {

            row.setStyle(
                    "-fx-background-color: rgba(220,60,60,0.16);"
            );

        } else {

            row.setStyle(
                    ""
            );
        }
    }

    /*
     * =============================================================
     * REFRESH
     * =============================================================
     */

    /**
     * Scan process trên background thread.
     *
     * <p>
     * Tuyệt đối không đọc /proc trên JavaFX Application Thread.
     */
    public void refreshAsync() {

        if (refreshRunning) {
            return;
        }

        refreshRunning = true;

        CompletableFuture
                .supplyAsync(
                        processMonitor::scan
                )
                .whenComplete(
                        (result, error) ->

                                Platform.runLater(
                                        () -> {

                                            refreshRunning =
                                                    false;

                                            if (error != null) {

                                                lblLastRefresh
                                                        .setText(
                                                                "Lỗi cập nhật: "
                                                                        + rootMessage(
                                                                        error
                                                                )
                                                        );

                                                return;
                                            }

                                            applyScanResult(
                                                    result
                                            );
                                        }
                                )
                );
    }

    /**
     * Đưa kết quả scan vào JavaFX UI.
     */
    private void applyScanResult(
            ProcessMonitorService.ScanResult result
    ) {

        if (result == null) {
            return;
        }

        allRows =
                result.rows() == null
                        ? List.of()
                        : result.rows();

        applyFilter();

        /*
         * Tổng process.
         */
        lblTotalProcesses.setText(
                "Tổng: "
                        + allRows.size()
                        + " tiến trình"
        );

        /*
         * Tổng cảnh báo.
         */
        long warnings =
                allRows.stream()
                        .filter(
                                ProcessRowViewModel::isSuspicious
                        )
                        .count();

        lblWarningCount.setText(
                "Cảnh báo: "
                        + warnings
        );

        /*
         * Timestamp.
         */
        lblLastRefresh.setText(
                "Cập nhật lần cuối: "
                        + LocalDateTime.now()
                        .format(
                                DateTimeFormatter.ofPattern(
                                        "HH:mm:ss"
                                )
                        )
        );

        /*
         * Giữ lại process đang chọn nếu PID vẫn tồn tại.
         */
        if (selectedRow != null) {

            int selectedPid =
                    selectedRow.getPid();

            ProcessRowViewModel same =
                    allRows.stream()
                            .filter(
                                    row ->
                                            row.getPid()
                                                    == selectedPid
                            )
                            .findFirst()
                            .orElse(null);

            if (same != null) {

                processTable
                        .getSelectionModel()
                        .select(same);

            } else {

                selectedRow =
                        null;

                clearDetails();
            }
        }
    }

    /*
     * =============================================================
     * SEARCH / FILTER / SORT
     * =============================================================
     */

    private void applyFilter() {

        String query =
                Optional
                        .ofNullable(
                                txtSearch.getText()
                        )
                        .orElse("")
                        .trim()
                        .toLowerCase(
                                Locale.ROOT
                        );

        String filter =
                Optional
                        .ofNullable(
                                cboFilter.getValue()
                        )
                        .orElse(
                                "Tất cả tiến trình"
                        );

        /*
         * SEARCH.
         */
        List<ProcessRowViewModel> filtered =
                allRows.stream()

                        .filter(
                                row ->
                                        query.isBlank()
                                                || containsIgnoreCase(
                                                row.getName(),
                                                query
                                        )
                                                || String.valueOf(
                                                row.getPid()
                                        ).contains(query)
                                                || containsIgnoreCase(
                                                row.getUser(),
                                                query
                                        )
                                                || containsIgnoreCase(
                                                row.getExePath(),
                                                query
                                        )
                                                || containsIgnoreCase(
                                                row.getPortsText(),
                                                query
                                        )
                        )

                        /*
                         * FILTER.
                         */
                        .filter(
                                row ->
                                        switch (filter) {

                                            case "Chỉ tiến trình có cảnh báo" ->
                                                    row.isSuspicious();

                                            case "Đang chạy (Running)" ->
                                                    row.getState()
                                                            .equals(
                                                                    "Running"
                                                            );

                                            case "Đang ngủ (Sleeping)" ->
                                                    row.getState()
                                                            .equals(
                                                                    "Sleeping"
                                                            );

                                            case "Đã dừng (Stopped)" ->
                                                    row.getState()
                                                            .equals(
                                                                    "Stopped"
                                                            );

                                            case "Zombie" ->
                                                    row.getState()
                                                            .equals(
                                                                    "Zombie"
                                                            );

                                            default ->
                                                    true;
                                        }
                        )
                        .toList();

        /*
         * SORT.
         */
        String sort =
                Optional
                        .ofNullable(
                                cboSort.getValue()
                        )
                        .orElse(
                                "Sắp xếp: Mức rủi ro"
                        );

        Comparator<ProcessRowViewModel> comparator =
                switch (sort) {

                    case "Sắp xếp: CPU %" ->

                            Comparator
                                    .comparingDouble(
                                            ProcessRowViewModel::getCpu
                                    )
                                    .reversed();

                    case "Sắp xếp: RAM" ->

                            Comparator
                                    .comparingLong(
                                            (ProcessRowViewModel row) ->
                                                    row.getSnapshot()
                                                            .getResource()
                                                            .getMemoryKb()
                                    )
                                    .reversed();

                    case "Sắp xếp: Tốc độ đọc" ->

                            Comparator
                                    .comparingDouble(
                                            (ProcessRowViewModel row) ->
                                                    row.getSnapshot()
                                                            .getIo()
                                                            .getReadSpeedBps()
                                    )
                                    .reversed();

                    case "Sắp xếp: Tốc độ ghi" ->

                            Comparator
                                    .comparingDouble(
                                            (ProcessRowViewModel row) ->
                                                    row.getSnapshot()
                                                            .getIo()
                                                            .getWriteSpeedBps()
                                    )
                                    .reversed();

                    case "Sắp xếp: PID" ->

                            Comparator
                                    .comparingInt(
                                            ProcessRowViewModel::getPid
                                    );

                    case "Sắp xếp: Tên" ->

                            Comparator
                                    .comparing(
                                            ProcessRowViewModel::getName,
                                            String.CASE_INSENSITIVE_ORDER
                                    );

                    default ->

                            Comparator
                                    .comparingInt(
                                            ProcessRowViewModel::getRisk
                                    )
                                    .reversed()
                                    .thenComparingInt(
                                            ProcessRowViewModel::getPid
                                    );
                };

        rows.setAll(
                filtered.stream()
                        .sorted(comparator)
                        .toList()
        );
    }

    private static boolean containsIgnoreCase(
            String value,
            String query
    ) {

        if (value == null) {
            return false;
        }

        return value
                .toLowerCase(Locale.ROOT)
                .contains(query);
    }

    /*
     * =============================================================
     * PROCESS SELECTION
     * =============================================================
     */

    private void selectRow(
            ProcessRowViewModel row
    ) {

        selectedRow =
                row;

        boolean enabled =
                row != null;

        btnKill.setDisable(
                !enabled
        );

        btnStop.setDisable(
                !enabled
        );

        btnContinue.setDisable(
                !enabled
        );

        btnRestart.setDisable(
                !enabled
        );

        if (row == null) {

            clearDetails();

            return;
        }

        ProcessInfo process =
                row.getSnapshot()
                        .getInfo();

        /*
         * PID / PPID.
         */
        lblDetailPid.setText(
                process.getPid()
                        + " / "
                        + process.getPpid()
        );

        /*
         * User.
         */
        lblDetailUser.setText(
                process.getUserName()
                        + " (UID "
                        + process.getUid()
                        + ")"
        );

        /*
         * State.
         */
        lblDetailState.setText(
                process.getState()
                        .getDisplayName()
        );

        /*
         * Start time.
         */
        lblDetailStart.setText(
                process.getStartTime() == null
                        ? "-"
                        : process.getStartTime()
                        .toString()
        );

        /*
         * Cmdline.
         */
        lblDetailCmdLine.setText(
                emptyToDash(
                        process.getCmdLine()
                )
        );

        /*
         * Executable.
         */
        lblDetailExePath.setText(
                emptyToDash(
                        process.getExePath()
                )
        );

        /*
         * SHA-256.
         *
         * Hash chỉ tính khi người dùng chọn process,
         * không tính toàn bộ process mỗi 3 giây.
         */
        String sha256 =
                hashService.computeSha256(
                        process.getExePath()
                );

        lblDetailSha256.setText(
                sha256 == null
                        ? "Không đọc được"
                        : sha256
        );

        /*
         * Risk.
         */
        String riskReason =
                row.getRiskReason();

        lblDetailRisk.setText(
                row.getRisk()
                        + "/100"
                        + (
                        riskReason == null
                                || riskReason.isBlank()
                                ? ""
                                : " — "
                                + riskReason
                )
        );

        /*
         * Network.
         */
        networkRows.setAll(
                row.getSnapshot()
                        .getConnections()
        );

        /*
         * Alerts.
         */
        lstProcessAlerts.setItems(
                FXCollections.observableArrayList(
                        row.getSnapshot()
                                .getAlerts()
                                .stream()
                                .map(
                                        AlertLog::getMessage
                                )
                                .toList()
                )
        );
    }

    private void clearDetails() {

        lblDetailPid.setText(
                "-"
        );

        lblDetailUser.setText(
                "-"
        );

        lblDetailState.setText(
                "-"
        );

        lblDetailStart.setText(
                "-"
        );

        lblDetailCmdLine.setText(
                "-"
        );

        lblDetailExePath.setText(
                "-"
        );

        lblDetailSha256.setText(
                "-"
        );

        lblDetailRisk.setText(
                "-"
        );

        networkRows.clear();

        lstProcessAlerts
                .getItems()
                .clear();
    }

    private static String emptyToDash(
            String value
    ) {

        return value == null
                || value.isBlank()
                ? "-"
                : value;
    }

    /*
     * =============================================================
     * PROCESS CONTROL
     * =============================================================
     */

    @FXML
    private void onRefresh(
            ActionEvent event
    ) {

        refreshAsync();
    }

    @FXML
    private void onKill(
            ActionEvent event
    ) {

        if (selectedRow == null) {
            return;
        }

        execute(
                processMonitor.kill(
                        selectedRow.getPid()
                )
        );
    }

    @FXML
    private void onStop(
            ActionEvent event
    ) {

        if (selectedRow == null) {
            return;
        }

        execute(
                processMonitor.stop(
                        selectedRow.getPid()
                )
        );
    }

    @FXML
    private void onContinue(
            ActionEvent event
    ) {

        if (selectedRow == null) {
            return;
        }

        execute(
                processMonitor.continueProcess(
                        selectedRow.getPid()
                )
        );
    }

    @FXML
    private void onRestart(
            ActionEvent event
    ) {

        if (selectedRow == null) {
            return;
        }

        ProcessInfo process =
                selectedRow
                        .getSnapshot()
                        .getInfo();

        execute(
                processMonitor.restart(
                        process.getPid(),
                        process.getExePath(),
                        process.getCmdLine()
                )
        );
    }

    private void execute(
            ProcessActionResult result
    ) {

        if (result == null) {

            showMessage(
                    Alert.AlertType.ERROR,
                    "Không nhận được kết quả từ ProcessControlService."
            );

            return;
        }

        showMessage(
                result.isSuccess()
                        ? Alert.AlertType.INFORMATION
                        : Alert.AlertType.ERROR,
                result.getMessage()
        );

        /*
         * Sau khi kill/stop/continue/restart,
         * scan lại danh sách.
         */
        refreshAsync();
    }

    /*
     * =============================================================
     * EXPORT CSV
     * =============================================================
     */

    @FXML
    private void onExportCsv(
            ActionEvent event
    ) {

        try {

            Path directory =
                    Path.of(
                            System.getProperty("user.home"),
                            "monitor-process",
                            "reports"
                    );

            ReportExportService.ExportedCsv exported =
                    reportExport.exportCsv(
                            new ArrayList<>(allRows),
                            directory
                    );

            showMessage(
                    Alert.AlertType.INFORMATION,
                    "Đã xuất CSV:\n"
                            + "Process hợp lệ: "
                            + exported.valid()
                            + "\n"
                            + "Process vi phạm: "
                            + exported.violations()
            );

        } catch (Exception e) {

            showMessage(
                    Alert.AlertType.ERROR,
                    "Lỗi xuất CSV: "
                            + rootMessage(e)
            );
        }
    }

    /*
     * =============================================================
     * EXPORT PDF
     * =============================================================
     */

    @FXML
    private void onExportPdf(
            ActionEvent event
    ) {

        try {

            Path directory =
                    Path.of(
                            System.getProperty("user.home"),
                            "monitor-process",
                            "reports"
                    );

            String timestamp =
                    LocalDateTime.now()
                            .format(
                                    DateTimeFormatter.ofPattern(
                                            "yyyyMMdd_HHmmss"
                                    )
                            );

            Path pdf =
                    directory.resolve(
                            "bao_cao_tien_trinh_"
                                    + timestamp
                                    + ".pdf"
                    );

            reportExport.exportPdf(
                    new ArrayList<>(allRows),
                    pdf
            );

            showMessage(
                    Alert.AlertType.INFORMATION,
                    "Đã xuất PDF:\n"
                            + pdf
            );

        } catch (Exception e) {

            showMessage(
                    Alert.AlertType.ERROR,
                    "Lỗi xuất PDF: "
                            + rootMessage(e)
            );
        }
    }

    /*
     * =============================================================
     * UI HELPERS
     * =============================================================
     */

    private void showMessage(
            Alert.AlertType type,
            String message
    ) {

        Alert alert =
                new Alert(
                        type,
                        message,
                        ButtonType.OK
                );

        alert.setHeaderText(
                null
        );

        alert.getDialogPane()
                .setMinHeight(
                        Region.USE_PREF_SIZE
                );

        alert.show();
    }

    private static String rootMessage(
            Throwable error
    ) {

        Throwable current =
                error;

        while (current.getCause() != null) {
            current =
                    current.getCause();
        }

        return current.getMessage() == null
                ? current.toString()
                : current.getMessage();
    }

    private void scheduleRefresh() {

        /*
         * Scheduler đã được tạo trong initialize().
         *
         * Không cần tạo thêm scheduler.
         */
        if (scheduler != null) {
            refreshAsync();
        }
    }

    /**
     * Được gọi khi view/controller bị đóng.
     */
    public void shutdown() {

        if (scheduler != null) {

            scheduler.shutdownNow();
        }
    }
}