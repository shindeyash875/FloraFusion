# FloraFusion

Plant-store application with a Next.js storefront, Spring Boot REST API, and PostgreSQL persistence.

## Features

- Product catalog for plants, pots, and seeds.
- Customer accounts, Google sign-in, shopping cart, wishlist, orders, and PDF invoices.
- Gemini product recommendations.
- Transactional email through a configurable provider.
- Razorpay Test Mode checkout with server-created payment orders, HMAC signature verification, captured-payment checks, and replay protection.
- Shiprocket API integration. Credentials were checked using authentication only; no real shipment was booked.
- Optional n8n promotional-email workflow, separate from the core application.

## Local setup

Prerequisites: Node.js, Java 21, Maven, and PostgreSQL. The PowerShell helper defaults to PostgreSQL 18 on Windows; supply its installation path if yours differs.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -BackendPort 8081
```

The helper builds the backend, creates a dedicated local PostgreSQL cluster, applies Flyway migrations, verifies the API, and starts or reuses the frontend.

- Storefront: http://localhost:3000
- REST API: http://localhost:8081/api/v1
- Swagger UI: http://localhost:8081/swagger-ui.html

See [LOCAL_SETUP.md](LOCAL_SETUP.md) for credentials and integration setup. Each developer supplies their own keys in ignored local environment files. `owner@example.com` is an example address, not a configured sender or recipient. Configure `CAMPAIGN_TEST_RECIPIENT` explicitly before testing optional campaign delivery.

## Verification

The Razorpay gateway has ten regression cases covering signatures, amount/currency/order matching, capture status, checkout binding, and duplicate confirmation. TypeScript checks and local end-to-end Test Mode checkout were verified during development. Run the backend tests in your own environment after making changes.

```powershell
cd backend
mvn.cmd test
```

Live-email tests require an explicit `FLORA_RUN_LIVE_EMAIL_TESTS=true` opt-in. Do not enable them unless you intend to send mail.

## Development data

Demo customer: `yash@florafusion.com`. Demo administrator: `admin@florafusion.com`. The seed password is `Password@123`; use these only for development.

No private API keys, real environment files, databases, dependencies, or build output are included. Online payments are deliberately restricted to Razorpay test credentials.