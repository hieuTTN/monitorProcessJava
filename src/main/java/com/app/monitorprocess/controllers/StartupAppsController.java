package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;

public class StartupAppsController {

    @FXML
    private Button btnRefresh;

    @FXML
    private ComboBox<?> cboSource;

    @FXML
    private TableColumn<?, ?> colAction;

    @FXML
    private TableColumn<?, ?> colCommand;

    @FXML
    private TableColumn<?, ?> colDescription;

    @FXML
    private TableColumn<?, ?> colName;

    @FXML
    private TableColumn<?, ?> colSource;

    @FXML
    private TableColumn<?, ?> colStatus;

    @FXML
    private Label lblDisabled;

    @FXML
    private Label lblEnabled;

    @FXML
    private Label lblTotal;

    @FXML
    private TableView<?> startupTable;

    @FXML
    private TextField txtSearch;

    @FXML
    void onRefresh(ActionEvent event) {

    }

}
