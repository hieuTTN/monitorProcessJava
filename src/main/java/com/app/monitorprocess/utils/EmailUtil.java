package com.app.monitorprocess.utils;

import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.util.Properties;
import java.util.concurrent.CompletableFuture;


public class EmailUtil {

    private final String host = "smtp.gmail.com";
    private final String port = "587"; // TLS Port
    private String username = "havietanh24099@gmail.com";
    private String password = "bdzb lwog vtfe qgrt";


    private void send(String toEmail, String subject, String bodyContent) throws MessagingException {
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", port);
        props.put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3");

        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(username, password);
            }
        });
        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(username));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(toEmail));
        message.setSubject(subject);
        message.setContent(bodyContent, "text/html; charset=utf-8");
        Transport.send(message);
    }

    public void sendEmail(String toEmail, String subject, String bodyContent) {
        CompletableFuture.runAsync(() -> {
            try {
                send(toEmail,subject,bodyContent);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}
