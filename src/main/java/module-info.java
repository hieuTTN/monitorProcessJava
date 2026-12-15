module com.app.monitorprocess {
    requires javafx.controls;
    requires javafx.fxml;
    requires static lombok;

    requires jakarta.mail;
    requires org.eclipse.angus.mail;
    requires java.net.http;
    requires com.fasterxml.jackson.databind;
    requires com.fasterxml.jackson.datatype.jsr310;
    requires org.xerial.sqlitejdbc;

    // Package root
    opens com.app.monitorprocess to javafx.fxml;
    opens com.app.monitorprocess.enums to com.fasterxml.jackson.databind;

    exports com.app.monitorprocess;

    // Cấp quyền cho javafx.fxml truy cập vào Controller (Giải quyết lỗi IllegalAccessException)
    opens com.app.monitorprocess.controllers to javafx.fxml;
    exports com.app.monitorprocess.controllers;

    // Cấp quyền cho javafx.base/fxml đọc các model (cho TableView, ListView,...)
    opens com.app.monitorprocess.models to javafx.base, javafx.fxml;
    exports com.app.monitorprocess.models;
    exports com.app.monitorprocess.enums;
    exports com.app.monitorprocess.service;
    opens com.app.monitorprocess.service to javafx.fxml;

}