package com.app.monitorprocess.models;

import lombok.Getter;
import lombok.Setter;

/**
 * Kết quả trả về sau khi thực hiện 1 thao tác can thiệp tiến trình (Stop/Continue/Kill/Restart).
 */
@Setter
@Getter
public class ProcessActionResult {

    private boolean success;

    private String message = "";

    public static ProcessActionResult ok(String message) {
        ProcessActionResult r = new ProcessActionResult();
        r.success = true;
        r.message = message;
        return r;
    }

    public static ProcessActionResult fail(String message) {
        ProcessActionResult r = new ProcessActionResult();
        r.success = false;
        r.message = message;
        return r;
    }

}
