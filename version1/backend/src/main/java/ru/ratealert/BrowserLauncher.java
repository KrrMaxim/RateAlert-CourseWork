package ru.ratealert;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.net.URI;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ratealert.open-browser", havingValue = "true")
class BrowserLauncher {
    @EventListener
    void open(ApplicationReadyEvent event) {
        var context = (WebServerApplicationContext) event.getApplicationContext();
        var address = URI.create("http://127.0.0.1:" + context.getWebServer().getPort() + "/");
        System.out.println("Открыть RateAlert: " + address);

        try {
            if (!GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(address);
            } else if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("linux")) {
                new ProcessBuilder("xdg-open", address.toString()).start();
            }
        } catch (IOException | RuntimeException e) {
            LoggerFactory.getLogger(BrowserLauncher.class).warn("Откройте ссылку вручную: {}", address);
        }
    }
}
