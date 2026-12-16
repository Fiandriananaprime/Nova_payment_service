# NovaMarket Payment Service

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white) ![Spring Boot 4](https://img.shields.io/badge/Spring-Boot-4-6DB33F?logo=springboot&logoColor=white) ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white) ![Flyway](https://img.shields.io/badge/Flyway-CC0200?logo=flyway&logoColor=white) ![RabbitMQ](https://img.shields.io/badge/RabbitMQ-FF6600?logo=rabbitmq&logoColor=white) ![Stripe](https://img.shields.io/badge/Stripe-635BFF?logo=stripe&logoColor=white)

Payment orchestration and provider integration for NovaMarket. Built with Java 17, Spring Boot 4.1.1, Spring MVC, Spring Data JPA, PostgreSQL, Flyway, RabbitMQ, and Stripe Java SDK.

## Responsibilities

- Create and track payment operations associated with orders.
- Integrate payment providers: Stripe, MVola, and Orange Money provider adapters.
- Process provider callbacks/webhooks and validate configured webhook credentials.
- Handle payout operations through the configured mobile-provider integration.
- Apply idempotency and persist payment state.
- Notify the Order service about payment status changes through the configured callback.

## Provider integration status

The supplied MVola generated JAR is being prepared for private Maven distribution. The current service implementation must not be described as using that JAR until the dependency is added and the adapter is migrated and tested against the official MVola contract. Do not treat local mock-provider success as proof of production-provider certification.

## API and operations

HTTP endpoints are implemented under the payment service controllers. Provider callback URLs and order-status callbacks are configured separately. Actuator exposes health, metrics, and application info; health details are not exposed publicly.

## Requirements

- Java 17+
- Maven 3.9+
- PostgreSQL
- RabbitMQ
- Provider credentials for the payment methods enabled in the target environment
- MockMobileProvider for local payout/callback development, if used

## Local setup

Configure the environment from `.env.example`, then run:

```bash
./mvnw spring-boot:run
```

Windows:

```bat
mvnw.cmd spring-boot:run
```

Build and test:

```bash
./mvnw clean verify
```

## Configuration

Set database and RabbitMQ connection variables, `INTERNAL_SERVICE_TOKEN`, Stripe credentials/webhook secret, MVola callback/token settings, Orange Money credentials and callback URLs, Order service callback URL, OTP secret, payout encryption key, and MockMobileProvider URL/API key as applicable. Never commit secrets.

## Database and messaging

Flyway migrations are in `src/main/resources/db/migration`. RabbitMQ is used for asynchronous payment-related events; PostgreSQL stores payment and payout state.

## Security

Use HTTPS/TLS for provider callbacks and private service-to-service traffic. Verify webhook signatures/tokens before processing events. Keep provider secrets and encryption keys in a secret manager; never log them.

## CI

GitHub Actions runs Maven verification and tests using Java 17. Provider credentials must be mocked or supplied as CI secrets, never hardcoded.
