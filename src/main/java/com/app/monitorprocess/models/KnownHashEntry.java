package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * 1 mục trong CSDL hash đáng tin cậy - dùng cho cả 2 tiêu chí "Không có hash trong database"
 * và "File thực thi thay đổi" trong Risk Scoring.
 */
@Setter
@Getter
public class KnownHashEntry {

    private String exePath = "";

    private String sha256 = "";

    private String description = "";

}
