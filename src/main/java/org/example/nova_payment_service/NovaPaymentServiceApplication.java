package org.example.nova_payment_service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class NovaPaymentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NovaPaymentServiceApplication.class, args);
    }

}
