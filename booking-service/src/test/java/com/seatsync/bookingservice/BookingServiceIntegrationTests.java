package com.seatsync.bookingservice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.seatsync.bookingservice.repository.BookingRepository;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Tag("integration")
@Testcontainers
public class BookingServiceIntegrationTests {

    @Container
    private static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @Autowired
    private BookingRepository bookings;

    @DynamicPropertySource
    public static void configureProperties(DynamicPropertyRegistry registry) {
        byte[] signingKey = new byte[32];
        byte[] inventoryKey = new byte[32];
        var random = new java.security.SecureRandom();
        random.nextBytes(signingKey);
        random.nextBytes(inventoryKey);
        registry.add("JWT_SECRET", () -> java.util.Base64.getEncoder().encodeToString(signingKey));
        registry.add("INVENTORY_SIGNING_KEY", () -> java.util.Base64.getEncoder().encodeToString(inventoryKey));
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("eureka.client.enabled", () -> false);
        registry.add("eureka.client.register-with-eureka", () -> false);
        registry.add("eureka.client.fetch-registry", () -> false);
    }

    @Test
    public void bookingSchemaIsQueryable() {
        assertEquals(0, bookings.count());
    }
}
