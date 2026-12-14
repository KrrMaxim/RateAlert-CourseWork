package ru.ratealert;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TelegramNotifierTest {
    private static final String URL = "https://api.telegram.org/bottest-token/sendMessage";
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void postsMessageAndChatIdAsJson() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"chat_id\":42")))
                .andExpect(content().string(containsString("\"text\":\"Rate changed\"")))
                .andRespond(withSuccess());

        new TelegramNotifier("test-token", builder.build()).send("Rate changed", 42L);

        server.verify();
    }

    @Test
    void skipsHttpWhenChatIdOrTokenIsMissing() {
        new TelegramNotifier("test-token", builder.build()).send("Rate changed", 0L);
        new TelegramNotifier(" ", builder.build()).send("Rate changed", 42L);

        server.verify();
    }

    @Test
    void handlesTelegramHttpFailure() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertDoesNotThrow(() ->
                new TelegramNotifier("test-token", builder.build()).send("Rate changed", 42L));

        server.verify();
    }
}
