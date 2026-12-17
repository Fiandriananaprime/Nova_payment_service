# TESTING — Nova_payment_service

## Stack and scope
- Java 17 / Spring Boot 4 / Maven, JUnit 5, Mockito, Spring test utilities.
- Tests cover commission calculation, checkout initiation/reservations, payment/payout methods, provider and Stripe webhooks, refunds, payouts, validation, internal service token verification, gateway auth filter, and controller delegation/status mapping.
- Verified on 2026-12-16: `mvn test` -> **35 tests, 0 failures, 0 errors, 0 skipped**. (The Spring test context logs scheduled-task errors from background jobs during the test run, but the Maven test result is success.)

## Commands
```bash
mvn test
mvn -Dtest=PaymentControllersTest test
mvn -Dtest=GatewayServiceAuthFilterTest test
```

## Test inventory
| File | Coverage |
| --- | --- |
| `controller/PaymentControllersTest.java` (new) | PaymentMethodController, PayoutMethodController, PayoutController, OrderCheckoutController token/delegation, AdminPaymentController list/get/summary/refund status mapping, Stripe/Provider webhook controllers, InternalPathController, MockPayoutWebhookController key/validation/routing. |
| `security/GatewayServiceAuthFilterTest.java` (new) | Public probe/webhook prefixes, short token 503, missing/wrong token 401, valid token pass-through. |
| `security/InternalServiceTokenVerifierTest.java` (existing) | Internal service verifier behavior. |
| `service/CommissionCalculatorTest.java` (existing) | Commission arithmetic/rounding. |
| `service/OrderCheckoutServiceTest.java` (existing) | Internal order payment initiation logic. |
| `service/PayoutMethodServiceTest.java` (existing) | Payout method lifecycle. |
| `service/ProviderWebhookServiceTest.java` (existing) | Mvola/Orange webhook handling. |
| `service/RefundServiceTest.java` (existing) | Refund workflow/callback handling. |
| `service/StripeWebhookServiceTest.java` (existing) | Stripe webhook signature/processing behavior. |
| `validator/PayoutUpdateValidationTest.java` (existing) | Payout update validation constraints. |
| `NovaPaymentServiceApplicationTests.java` (existing) | Spring context smoke test. |

## Endpoint map covered
- Buyer payment methods: `/api/buyer/payment-methods` GET/POST, `/:paymentMethodId` PATCH/DELETE, `/:paymentMethodId/confirm` POST.
- Seller payouts/methods: `/api/seller/payout-methods` GET/POST, `/:payoutMethodId` PATCH/DELETE; `/seller/payouts` GET/POST.
- Admin: `/api/admin/payments/transactions` GET, `/transactions/:id` GET/POST refund, `/summary` GET.
- Internal: `/internal/orders/:orderId/payments` POST; `/internal/sellerBalance/:sellerId` POST.
- Webhooks: `/webhooks/stripe`, `/webhooks/mvola/:callbackToken`, `/webhooks/orange-money`, `/internal/webhooks/mock-payout`.
- Gateway filter public prefixes verified: `/health`, `/ready`, `/actuator/health*`, `/api/webhooks/*`, `/webhooks/*`, mock payout webhook paths.

## Mocks and isolation
- Controllers use Mockito mocks for services; security filter tests use Spring mock servlet request/response.
- Existing service tests mock providers/repositories; no live payment provider or database is called.
- No production secrets are used; test values are synthetic.

## Known gaps and limitations
- No live PostgreSQL, Stripe/Mvola/Orange provider, RabbitMQ, or seller/auth/store service integration.
- HTTP tests are direct controller invocations and filter tests; full MockMvc mapping of every controller route is not implemented.
- `@SpringBootTest` starts scheduled background tasks that log errors when test doubles are absent; this is noisy but does not fail the suite.
- UI is out of scope.

## Coverage method
- Surefire reports are generated under `target/surefire-reports`. JaCoCo is not configured yet.
