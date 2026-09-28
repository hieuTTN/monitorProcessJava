package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;

public class ProcessListController {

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
    private ComboBox<?> cboFilter;

    @FXML
    private ComboBox<?> cboSort;

    @FXML
    private TableColumn<?, ?> colAlert;

    @FXML
    private TableColumn<?, ?> colCpu;

    @FXML
    private TableColumn<?, ?> colExePath;

    @FXML
    private TableColumn<?, ?> colIoRead;

    @FXML
    private TableColumn<?, ?> colIoWrite;

    @FXML
    private TableColumn<?, ?> colName;

    @FXML
    private TableColumn<?, ?> colNetLocalAddr;

    @FXML
    private TableColumn<?, ?> colNetLocalPort;

    @FXML
    private TableColumn<?, ?> colNetProto;

    @FXML
    private TableColumn<?, ?> colNetRemoteAddr;

    @FXML
    private TableColumn<?, ?> colNetRemotePort;

    @FXML
    private TableColumn<?, ?> colNetState;

    @FXML
    private TableColumn<?, ?> colPid;

    @FXML
    private TableColumn<?, ?> colRam;

    @FXML
    private TableColumn<?, ?> colRisk;

    @FXML
    private TableColumn<?, ?> colState;

    @FXML
    private TableColumn<?, ?> colUser;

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
    private ListView<?> lstProcessAlerts;

    @FXML
    private TableView<?> networkTable;

    @FXML
    private TableView<?> processTable;

    @FXML
    private ToggleButton tglAutoRefresh;

    @FXML
    private TextField txtSearch;

    @FXML
    void onContinue(ActionEvent event) {

    }

    @FXML
    void onExportCsv(ActionEvent event) {

    }

    @FXML
    void onExportPdf(ActionEvent event) {

    }

    @FXML
    void onKill(ActionEvent event) {

    }

    @FXML
    void onRefresh(ActionEvent event) {

    }

    @FXML
    void onRestart(ActionEvent event) {

    }

    @FXML
    void onStop(ActionEvent event) {

    }

}
