package com.seatsync.notificationservice.service;

import com.seatsync.notificationservice.dto.PasswordResetEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class NotificationServiceTests {
    @ParameterizedTest
    @CsvSource({
            "http://localhost:5173, http://localhost:5173",
            "https://staging.example.test/, https://staging.example.test",
            "https://app.example.test, https://app.example.test"
    })
    void usesConfiguredFrontendInResetEmail(String configuredUrl, String origin) {
        var mail = mock(JavaMailSender.class);
        var service = new NotificationService(mail, new PasswordResetLinkFactory(configuredUrl));
        var request = new PasswordResetEvent();
        request.setEmail("customer@example.test");
        request.setUserName("Customer");
        request.setToken("reset+value&test");

        service.sendPasswordResetEmail(request);

        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertTrue(message.getValue().getText().lines().anyMatch(line ->
                line.equals(origin + "/reset-password?token=reset%2Bvalue%26test")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "app.example.test", "ftp://app.example.test", "https://app.example.test/path",
            "https://app.example.test?next=other", "https://app.example.test#fragment",
            "https://user:password@app.example.test", "https://app.example.test:70000"
    })
    void rejectsInvalidFrontendOrigin(String invalidUrl) {
        assertThrows(IllegalArgumentException.class, () -> new PasswordResetLinkFactory(invalidUrl));
    }
}
