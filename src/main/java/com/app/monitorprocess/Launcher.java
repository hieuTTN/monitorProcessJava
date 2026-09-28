package com.app.monitorprocess;

import com.app.monitorprocess.models.WhitelistEntry;
import javafx.application.Application;

public class Launcher {

    public static void main(String[] args) {
        WhitelistEntry wh = new WhitelistEntry();
        wh.setExpectedSha256("hehhe");
        System.out.println("================ "+wh.getExpectedSha256());
        Application.launch(HelloApplication.class, args);
    }

}
