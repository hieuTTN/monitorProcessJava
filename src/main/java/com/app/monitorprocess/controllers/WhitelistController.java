package com.app.monitorprocess.controllers;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;

public class WhitelistController {

    @FXML
    private Button btnAdd;

    @FXML
    private Button btnAddSuggestion;

    @FXML
    private Button btnBrowse;

    @FXML
    private Button btnClearForm;

    @FXML
    private Button btnClearSuggestions;

    @FXML
    private Button btnDelete;

    @FXML
    private Button btnIgnoreSuggestion;

    @FXML
    private Button btnUpdate;

    @FXML
    private CheckBox chkGuardEnabled;

    @FXML
    private CheckBox chkLogOnlyMode;

    @FXML
    private TableColumn<?, ?> colSgCount;

    @FXML
    private TableColumn<?, ?> colSgExePath;

    @FXML
    private TableColumn<?, ?> colSgLastSeen;

    @FXML
    private TableColumn<?, ?> colSgName;

    @FXML
    private TableColumn<?, ?> colWlName;

    @FXML
    private TableColumn<?, ?> colWlSha256;

    @FXML
    private Label lblGuardStatus;

    @FXML
    private Label lblSuggestionCount;

    @FXML
    private Label lblWhitelistCount;

    @FXML
    private TableView<?> suggestionTable;

    @FXML
    private TextField txtProcessName;

    @FXML
    private TextField txtSha256;

    @FXML
    private TextField txtSuggestionSearch;

    @FXML
    private TextField txtWhitelistSearch;

    @FXML
    private TableView<?> whitelistTable;

    @FXML
    void onAdd(ActionEvent event) {

    }

    @FXML
    void onAddSuggestion(ActionEvent event) {

    }

    @FXML
    void onBrowse(ActionEvent event) {

    }

    @FXML
    void onClearForm(ActionEvent event) {

    }

    @FXML
    void onClearSuggestions(ActionEvent event) {

    }

    @FXML
    void onDelete(ActionEvent event) {

    }

    @FXML
    void onIgnoreSuggestion(ActionEvent event) {

    }

    @FXML
    void onToggleGuard(ActionEvent event) {

    }

    @FXML
    void onToggleLogOnly(ActionEvent event) {

    }

    @FXML
    void onUpdate(ActionEvent event) {

    }

}
