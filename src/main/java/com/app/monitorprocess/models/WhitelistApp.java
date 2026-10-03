package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Một "ứng dụng" trong whitelist.
 *
 * <p>Một ứng dụng có thể bao gồm nhiều executable/process liên quan.
 * isAccept quyết định toàn bộ nhóm này có được phép hoạt động hay không.</p>
 */
@Getter
@Setter
public class WhitelistApp {

    private String appName = "";

    private String imageUrl = "";

    private Boolean isAccept = false;

    private List<WhitelistEntry> whitelistEntries = new ArrayList<>();
}
