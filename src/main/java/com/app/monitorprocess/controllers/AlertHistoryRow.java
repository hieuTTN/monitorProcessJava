package com.app.monitorprocess.controllers;

import com.app.monitorprocess.service.AlertHistoryService;

import javafx.beans.property.*;

public class AlertHistoryRow {

    private final LongProperty id;
    private final LongProperty pid;

    private final StringProperty time;
    private final StringProperty process;
    private final StringProperty user;
    private final StringProperty type;
    private final StringProperty severity;
    private final StringProperty action;
    private final StringProperty message;
    private final StringProperty exePath;

    public AlertHistoryRow(
            AlertHistoryService.AlertHistoryRecord record
    ) {

        this.id =
                new SimpleLongProperty(record.id());

        this.pid =
                new SimpleLongProperty(record.pid());

        this.time =
                new SimpleStringProperty(
                        String.valueOf(
                                record.timestamp()
                        )
                );

        this.process =
                new SimpleStringProperty(
                        record.processName()
                );

        this.user =
                new SimpleStringProperty(
                        record.userName()
                );

        this.type =
                new SimpleStringProperty(
                        record.alertType()
                );

        this.severity =
                new SimpleStringProperty(
                        record.severity()
                );

        this.action =
                new SimpleStringProperty(
                        record.action()
                );

        this.message =
                new SimpleStringProperty(
                        record.message()
                );

        this.exePath =
                new SimpleStringProperty(
                        record.exePath()
                );
    }

    public StringProperty timeProperty() {
        return time;
    }

    public LongProperty pidProperty() {
        return pid;
    }

    public StringProperty processProperty() {
        return process;
    }

    public StringProperty userProperty() {
        return user;
    }

    public StringProperty typeProperty() {
        return type;
    }

    public StringProperty severityProperty() {
        return severity;
    }

    public StringProperty actionProperty() {
        return action;
    }

    public StringProperty messageProperty() {
        return message;
    }

    public StringProperty exePathProperty() {
        return exePath;
    }
}