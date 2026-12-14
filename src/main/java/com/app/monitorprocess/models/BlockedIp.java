package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/** Một IP bị chặn kết nối SSH đến. */
@Getter
@Setter
public class BlockedIp {
    private String ip = "";
    private String note = "";
    private String createdAt = "";
}