package ru.ratealert;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.web.server.WebServer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class BrowserLauncherTest {
    private static final URI ADDRESS = URI.create("http://127.0.0.1:8123/");
    private final BrowserLauncher launcher = new BrowserLauncher();

    @Test
    void opensBrowserAtActualWebServerPort() throws IOException {
        var desktop = mock(Desktop.class);
        when(desktop.isSupported(Desktop.Action.BROWSE)).thenReturn(true);
        var event = readyEvent();

        try (var graphics = mockStatic(GraphicsEnvironment.class);
             var desktops = mockStatic(Desktop.class)) {
            graphics.when(GraphicsEnvironment::isHeadless).thenReturn(false);
            desktops.when(Desktop::isDesktopSupported).thenReturn(true);
            desktops.when(Desktop::getDesktop).thenReturn(desktop);

            launcher.open(event);

            verify(desktop).browse(ADDRESS);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void usesXdgOpenWhenDesktopIsUnavailableOnLinux(boolean headless) {
        var event = readyEvent();
        withOs("Linux", () -> {
            try (var graphics = mockStatic(GraphicsEnvironment.class);
                 var desktops = mockStatic(Desktop.class);
                 var processes = mockConstruction(ProcessBuilder.class, (process, context) ->
                         assertArrayEquals(new String[]{"xdg-open", ADDRESS.toString()},
                                 (String[]) context.arguments().getFirst()))) {
                graphics.when(GraphicsEnvironment::isHeadless).thenReturn(headless);
                desktops.when(Desktop::isDesktopSupported).thenReturn(false);

                launcher.open(event);

                assertEquals(1, processes.constructed().size());
                verify(processes.constructed().getFirst()).start();
            }
        });
    }

    @Test
    void leavesBrowserClosedWhenBrowseActionIsUnavailableOnWindows() throws IOException {
        var desktop = mock(Desktop.class);
        var event = readyEvent();
        withOs("Windows 11", () -> {
            try (var graphics = mockStatic(GraphicsEnvironment.class);
                 var desktops = mockStatic(Desktop.class);
                 var processes = mockConstruction(ProcessBuilder.class)) {
                graphics.when(GraphicsEnvironment::isHeadless).thenReturn(false);
                desktops.when(Desktop::isDesktopSupported).thenReturn(true);
                desktops.when(Desktop::getDesktop).thenReturn(desktop);

                launcher.open(event);

                verify(desktop, never()).browse(any());
                assertEquals(List.of(), processes.constructed());
            }
        });
    }

    @Test
    void handlesBrowserOpeningFailure() throws IOException {
        var desktop = mock(Desktop.class);
        when(desktop.isSupported(Desktop.Action.BROWSE)).thenReturn(true);
        doThrow(new IOException("test browser failure")).when(desktop).browse(ADDRESS);
        var event = readyEvent();

        try (var graphics = mockStatic(GraphicsEnvironment.class);
             var desktops = mockStatic(Desktop.class)) {
            graphics.when(GraphicsEnvironment::isHeadless).thenReturn(false);
            desktops.when(Desktop::isDesktopSupported).thenReturn(true);
            desktops.when(Desktop::getDesktop).thenReturn(desktop);

            assertDoesNotThrow(() -> launcher.open(event));

            verify(desktop).browse(ADDRESS);
        }
    }

    private ApplicationReadyEvent readyEvent() {
        var context = mock(ConfigurableApplicationContext.class,
                withSettings().extraInterfaces(WebServerApplicationContext.class));
        var server = mock(WebServer.class);
        var event = mock(ApplicationReadyEvent.class);
        when(server.getPort()).thenReturn(8123);
        when(((WebServerApplicationContext) context).getWebServer()).thenReturn(server);
        when(event.getApplicationContext()).thenReturn(context);
        return event;
    }

    private void withOs(String name, org.junit.jupiter.api.function.Executable action) {
        String previous = System.getProperty("os.name");
        try {
            System.setProperty("os.name", name);
            assertDoesNotThrow(action);
        } finally {
            if (previous == null) {
                System.clearProperty("os.name");
            } else {
                System.setProperty("os.name", previous);
            }
        }
    }
}
