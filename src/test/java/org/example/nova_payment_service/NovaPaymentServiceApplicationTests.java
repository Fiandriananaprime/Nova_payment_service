package org.example.nova_payment_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:nova_payment_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "internal.service-token=test-internal-service-token-with-more-than-32-characters",
        "security.otp-secret=test-otp-secret-with-more-than-32-characters",
        "security.payout-encryption-key=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
        "ORANGE_BASIC_AUTH=Basic dGVzdA==",
        "SMS_WEBHOOK_URL=http://localhost:4010",
        "SMS_API_KEY=test-sms-api-key",
        "spring.rabbitmq.host=localhost",
        "spring.rabbitmq.port=5672",
        "spring.rabbitmq.username=guest",
        "spring.rabbitmq.password=guest",
        "management.health.rabbit.enabled=false"
})
class NovaPaymentServiceApplicationTests {

    @Test
    void contextLoads() {
    }
}
