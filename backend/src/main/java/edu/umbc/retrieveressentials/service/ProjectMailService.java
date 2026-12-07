package edu.umbc.retrieveressentials.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;

@Service
public class ProjectMailService {
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();
    private final String from;
    private final boolean configured;
    public ProjectMailService(@Value("${MAIL_HOST:}") String host,
            @Value("${MAIL_PORT:587}") int port,
            @Value("${MAIL_USERNAME:}") String username,
            @Value("${MAIL_PASSWORD:}") String password,
            @Value("${MAIL_FROM:}") String from) {
        this.from = from;
        configured = !host.isBlank() && !username.isBlank() && !password.isBlank() && !from.isBlank();
        sender.setHost(host); sender.setPort(port); sender.setUsername(username); sender.setPassword(password);
        var props = sender.getJavaMailProperties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.ssl.checkserveridentity", "true");
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
    }
    public boolean configured() { return configured; }
    public void send(String to, String subject, String body) {
        if (!configured) throw new IllegalStateException("Project mail is not configured");
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from); message.setTo(to); message.setSubject(subject); message.setText(body);
        sender.send(message);
    }
}
