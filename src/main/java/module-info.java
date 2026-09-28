module com.app.monitorprocess {
    requires javafx.controls;
    requires javafx.fxml;


    opens com.app.monitorprocess to javafx.fxml;
    exports com.app.monitorprocess;
}