package com.fashionapp.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

/**
 * FR-38: SMTP sender built from MAIL_HOST·MAIL_PORT·MAIL_USERNAME·MAIL_PASSWORD (app.mail.*).
 * No bean when MAIL_HOST is blank — the server still starts and {@link com.fashionapp.infra.MailGateway}
 * answers mail APIs with 503 MAIL_UNAVAILABLE. Spring Boot's own spring.mail.* auto-configuration is not used,
 * because it would also create a sender for an empty host.
 */
@Configuration
public class MailConfig {

    @Bean
    @ConditionalOnExpression("!'${app.mail.host:}'.isBlank()")
    public JavaMailSender javaMailSender(@Value("${app.mail.host}") String host,
                                         @Value("${app.mail.port:587}") int port,
                                         @Value("${app.mail.username:}") String username,
                                         @Value("${app.mail.password:}") String password) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host.trim());
        sender.setPort(port);
        sender.setDefaultEncoding("UTF-8");
        Properties props = sender.getJavaMailProperties();
        if (!username.isBlank()) {
            sender.setUsername(username);
            sender.setPassword(password);
            props.put("mail.smtp.auth", "true");
        }
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        return sender;
    }
}
