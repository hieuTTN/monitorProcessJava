package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * Một mục trong danh sách "chỉ cho phép chạy 1 số tiến trình nhất định".
 * expectedSha256 để rỗng nghĩa là chỉ kiểm tra theo tên.
 */
@Getter
@Setter
public class WhitelistEntry {

    private String processName = "";

    private String expectedSha256 = "";
    
}
