package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import com.app.monitorprocess.dto.PageResult;
import com.app.monitorprocess.enums.AlertSeverity;
import com.app.monitorprocess.service.AlertHistoryService;

import javafx.application.Platform;

import java.util.concurrent.CompletableFuture;

public class AlertsController {

    @FXML
    private TableView<AlertHistoryRow> alertTable;

    @FXML
    private Button btnClear;

    @FXML
    private Button btnExportCsv;

    @FXML
    private Button btnExportPdf;

    @FXML
    private Button btnResetFilter;

    @FXML
    private ComboBox<?> cboSeverity;

    @FXML
    private ComboBox<?> cboType;

    @FXML
    private TableColumn<AlertHistoryRow, String> colTime;

    @FXML
    private TableColumn<AlertHistoryRow, Number> colPid;

    @FXML
    private TableColumn<AlertHistoryRow, String> colProcess;

    @FXML
    private TableColumn<AlertHistoryRow, String> colUser;

    @FXML
    private TableColumn<AlertHistoryRow, String> colType;

    @FXML
    private TableColumn<AlertHistoryRow, String> colSeverity;

    @FXML
    private TableColumn<AlertHistoryRow, String> colAction;

    @FXML
    private TableColumn<AlertHistoryRow, String> colMessage;

    @FXML
    private TableColumn<AlertHistoryRow, String> colExePath;

    @FXML
    private DatePicker dpFrom;

    @FXML
    private DatePicker dpTo;

    @FXML
    private Label lblCritical;

    @FXML
    private Label lblInfo;

    @FXML
    private Label lblTotal;

    @FXML
    private Label lblWarning;

    @FXML
    private TextField txtSearch;

    @FXML
    private Pagination pagination;

    private final AlertHistoryService historyService =
            new AlertHistoryService();

    private static final int PAGE_SIZE = 50;

    @FXML
    void onClearHistory(ActionEvent event) {
        historyService.deleteAll();
        alertTable.getItems().clear();
        loadStatistics();
        loadPage(0);
    }

   @FXML
    void onRefresh(ActionEvent event) {
       alertTable.getItems().clear();
       loadStatistics();
       loadPage(0);
    }

    @FXML
    void onExportCsv(ActionEvent event) {

    }

    @FXML
    void onExportPdf(ActionEvent event) {

    }

    @FXML
    void onResetFilter(ActionEvent event) {

    }

    private void loadPage(int pageIndex) {

        CompletableFuture
                .supplyAsync(
                        () ->
                                historyService.findPage(
                                        pageIndex,
                                        PAGE_SIZE
                                )
                )
                .thenAccept(
                        this::updateTable
                );
    }

    private void updateTable(
            PageResult<
                    AlertHistoryService.AlertHistoryRecord
                    > page
    ) {

        Platform.runLater(() -> {

            alertTable.getItems().setAll(

                    page.items()
                            .stream()
                            .map(AlertHistoryRow::new)
                            .toList()
            );

            int pageCount =
                    (int) Math.ceil(
                            (double) page.totalItems()
                                    / PAGE_SIZE
                    );

            pagination.setPageCount(
                    Math.max(pageCount, 1)
            );
        });
    }

    private void loadStatistics() {

        CompletableFuture.runAsync(() -> {

            long total =
                    historyService.count();

            long critical =
                    historyService.countBySeverity(
                            AlertSeverity.CRITICAL
                    );

            long warning =
                    historyService.countBySeverity(
                            AlertSeverity.WARNING
                    );

            long info =
                    historyService.countBySeverity(
                            AlertSeverity.INFO
                    );

            Platform.runLater(() -> {

                lblTotal.setText(
                        "Tổng: " + total
                );

                lblCritical.setText(
                        "Critical: " + critical
                );

                lblWarning.setText(
                        "Warning: " + warning
                );

                lblInfo.setText(
                        "Info: " + info
                );
            });
        });
    }

    @FXML
    public void initialize() {

        colTime.setCellValueFactory(
                data ->
                        data.getValue()
                                .timeProperty()
        );

        colPid.setCellValueFactory(
                data ->
                        data.getValue()
                                .pidProperty()
        );

        colProcess.setCellValueFactory(
                data ->
                        data.getValue()
                                .processProperty()
        );

        colUser.setCellValueFactory(
                data ->
                        data.getValue()
                                .userProperty()
        );

        colType.setCellValueFactory(
                data ->
                        data.getValue()
                                .typeProperty()
        );

        colSeverity.setCellValueFactory(
                data ->
                        data.getValue()
                                .severityProperty()
        );

        colAction.setCellValueFactory(
                data ->
                        data.getValue()
                                .actionProperty()
        );

        colMessage.setCellValueFactory(
                data ->
                        data.getValue()
                                .messageProperty()
        );

        colExePath.setCellValueFactory(
                data ->
                        data.getValue()
                                .exePathProperty()
        );

        pagination.currentPageIndexProperty()
                .addListener(
                        (obs, oldValue, newValue) ->
                                loadPage(
                                        newValue.intValue()
                                )
                );

        loadStatistics();

        loadPage(0);
    }

}
