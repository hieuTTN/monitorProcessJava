package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;

public class SettingsController {

    @FXML
    private Button btnAddPort;

    @FXML
    private Button btnDbAdd;

    @FXML
    private Button btnDbDelete;

    @FXML
    private Button btnDbEdit;

    @FXML
    private Button btnDbImport;

    @FXML
    private Button btnRemovePort;

    @FXML
    private Button btnResetRisk;

    @FXML
    private Button btnResetThreshold;

    @FXML
    private Button btnSaveNotification;

    @FXML
    private Button btnSaveRisk;

    @FXML
    private Button btnSaveThreshold;

    @FXML
    private Button btnTestEmail;

    @FXML
    private Button btnTestTelegram;

    @FXML
    private CheckBox chkCpuCheck;

    @FXML
    private CheckBox chkEmail;

    @FXML
    private CheckBox chkEnableCpu;

    @FXML
    private CheckBox chkEnableRam;

    @FXML
    private CheckBox chkHashCheck;

    @FXML
    private CheckBox chkPortCheck;

    @FXML
    private CheckBox chkRiskEnabled;

    @FXML
    private CheckBox chkSmtpSsl;

    @FXML
    private CheckBox chkTelegram;

    @FXML
    private TableColumn<?, ?> colDbCategory;

    @FXML
    private TableColumn<?, ?> colDbDescription;

    @FXML
    private TableColumn<?, ?> colDbName;

    @FXML
    private TableColumn<?, ?> colDbSeverity;

    @FXML
    private TableColumn<?, ?> colDbSha256;

    @FXML
    private TableColumn<?, ?> colDbSource;

    @FXML
    private TableView<?> dangerTable;

    @FXML
    private Label lblCpuValue;

    @FXML
    private Label lblDbCount;

    @FXML
    private Label lblRamValue;

    @FXML
    private ListView<?> lstTrustedPorts;

    @FXML
    private PasswordField pwdSmtpPassword;

    @FXML
    private Slider sldCpu;

    @FXML
    private Slider sldRam;

    @FXML
    private Spinner<?> spnCpuForScoring;

    @FXML
    private Spinner<?> spnDangerousThreshold;

    @FXML
    private Spinner<?> spnScoreExecChanged;

    @FXML
    private Spinner<?> spnScoreHashNotInDb;

    @FXML
    private Spinner<?> spnScoreHighCpu;

    @FXML
    private Spinner<?> spnScoreTmp;

    @FXML
    private Spinner<?> spnScoreUnusualPort;

    @FXML
    private Spinner<?> spnSmtpPort;

    @FXML
    private TextField txtBotToken;

    @FXML
    private TextField txtChatId;

    @FXML
    private TextField txtDbSearch;

    @FXML
    private TextField txtFromEmail;

    @FXML
    private TextField txtNewPort;

    @FXML
    private TextField txtSmtpHost;

    @FXML
    private TextField txtSmtpUser;

    @FXML
    private TextField txtToEmail;

    @FXML
    void onAddDangerous(ActionEvent event) {

    }

    @FXML
    void onAddPort(ActionEvent event) {

    }

    @FXML
    void onDeleteDangerous(ActionEvent event) {

    }

    @FXML
    void onEditDangerous(ActionEvent event) {

    }

    @FXML
    void onImportDangerous(ActionEvent event) {

    }

    @FXML
    void onRemovePort(ActionEvent event) {

    }

    @FXML
    void onResetRisk(ActionEvent event) {

    }

    @FXML
    void onResetThreshold(ActionEvent event) {

    }

    @FXML
    void onSaveNotification(ActionEvent event) {

    }

    @FXML
    void onSaveRisk(ActionEvent event) {

    }

    @FXML
    void onSaveThreshold(ActionEvent event) {

    }

    @FXML
    void onTestEmail(ActionEvent event) {

    }

    @FXML
    void onTestTelegram(ActionEvent event) {

    }

}
