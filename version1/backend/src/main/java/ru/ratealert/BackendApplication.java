package ru.ratealert;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling

public class BackendApplication {
    public static void main(String[] args) {
        var application = new SpringApplication(BackendApplication.class);
        application.setHeadless(false);
        application.run(args);
    }
}
