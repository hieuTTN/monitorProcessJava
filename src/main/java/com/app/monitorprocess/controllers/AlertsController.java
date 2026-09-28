package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;

public class AlertsController {

    @FXML
    private TableView<?> alertTable;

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
    private TableColumn<?, ?> colAction;

    @FXML
    private TableColumn<?, ?> colExePath;

    @FXML
    private TableColumn<?, ?> colMessage;

    @FXML
    private TableColumn<?, ?> colPid;

    @FXML
    private TableColumn<?, ?> colProcess;

    @FXML
    private TableColumn<?, ?> colSeverity;

    @FXML
    private TableColumn<?, ?> colTime;

    @FXML
    private TableColumn<?, ?> colType;

    @FXML
    private TableColumn<?, ?> colUser;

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
    void onClearHistory(ActionEvent event) {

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

}
