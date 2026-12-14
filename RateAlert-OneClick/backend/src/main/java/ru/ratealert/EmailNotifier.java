package ru.ratealert;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
class EmailNotifier {
    private final ObjectProvider<JavaMailSender> sender;
    private final String from;

    EmailNotifier(ObjectProvider<JavaMailSender> sender,
            @Value("${ratealert-mail.from:ratealert@example.test}") String from) {
        this.sender = sender;
        this.from = from;
    }

    boolean send(String address, String text) {
        var mail = sender.getIfAvailable();
        if (mail == null) {
            return false;
        }
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(address);
        message.setSubject("RateAlert: достигнут порог курса");
        message.setText(text);
        mail.send(message);
        return true;
    }
}
