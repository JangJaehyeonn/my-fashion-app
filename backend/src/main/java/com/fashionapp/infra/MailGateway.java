package com.fashionapp.infra;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * FR-38: sends Korean plain-text mail through SMTP. Unavailable when MAIL_HOST is blank (no {@link JavaMailSender} bean).
 * Never logs the recipient address or the body (codes and login ids live there).
 */
@Slf4j
@Component
public class MailGateway {

    private final ObjectProvider<JavaMailSender> senderProvider;
    private final String from;
    private final String username;
    private final Executor background = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "mail-sender");
        thread.setDaemon(true);
        return thread;
    });

    public MailGateway(ObjectProvider<JavaMailSender> senderProvider,
                       @Value("${app.mail.from:}") String from,
                       @Value("${app.mail.username:}") String username) {
        this.senderProvider = senderProvider;
        this.from = from;
        this.username = username;
    }

    public boolean isAvailable() {
        return senderProvider.getIfAvailable() != null;
    }

    /** 503 MAIL_UNAVAILABLE when mail is not configured. */
    public void requireAvailable() {
        if (!isAvailable()) {
            throw new CustomException(ErrorCode.MAIL_UNAVAILABLE);
        }
    }

    /**
     * Sends without waiting. Used where the reply must not depend on whether an account exists (find id, password reset):
     * waiting for SMTP only when a mail is sent would reveal the account through response time.
     */
    public void sendInBackground(String to, String subject, String text) {
        background.execute(() -> send(to, subject, text));
    }

    /** true when the SMTP server accepted the message. Failures are logged without address or body. */
    public boolean send(String to, String subject, String text) {
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            return false;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        String sendFrom = from.isBlank() ? username : from;
        if (!sendFrom.isBlank()) {
            message.setFrom(sendFrom);
        }
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            sender.send(message);
            return true;
        } catch (MailException e) {
            log.warn("mail send failed: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
