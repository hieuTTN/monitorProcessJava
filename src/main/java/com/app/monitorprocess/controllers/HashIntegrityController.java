package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;

public class HashIntegrityController {

    @FXML
    private HBox boxProgress;

    @FXML
    private Button btnAdd;

    @FXML
    private Button btnBrowse;

    @FXML
    private Button btnCancel;

    @FXML
    private Button btnDelete;

    @FXML
    private Button btnEdit;

    @FXML
    private Button btnRecalculate;

    @FXML
    private Button btnSave;

    @FXML
    private Button btnVerify;

    @FXML
    private TableColumn<?, ?> colHashDesc;

    @FXML
    private TableColumn<?, ?> colHashPath;

    @FXML
    private TableColumn<?, ?> colHashStatus;

    @FXML
    private TableColumn<?, ?> colHashValue;

    @FXML
    private TableView<?> hashTable;

    @FXML
    private Label lblChanged;

    @FXML
    private Label lblMatched;

    @FXML
    private Label lblMissing;

    @FXML
    private Label lblProgress;

    @FXML
    private Label lblTotal;

    @FXML
    private ProgressBar progressHash;

    @FXML
    private TextField txtDescription;

    @FXML
    private TextField txtExePath;

    @FXML
    private TextField txtSearch;

    @FXML
    private TextField txtSha256;

    @FXML
    void onAdd(ActionEvent event) {

    }

    @FXML
    void onBrowse(ActionEvent event) {

    }

    @FXML
    void onCancel(ActionEvent event) {

    }

    @FXML
    void onDelete(ActionEvent event) {

    }

    @FXML
    void onEdit(ActionEvent event) {

    }

    @FXML
    void onRecalculate(ActionEvent event) {

    }

    @FXML
    void onSave(ActionEvent event) {

    }

    @FXML
    void onVerify(ActionEvent event) {

    }

}
