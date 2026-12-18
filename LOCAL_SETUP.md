# Local full-stack setup

The frontend runs on port 3000, with the Spring Boot API on port 8081 and a dedicated PostgreSQL database. These services have been started and verified. After code changes, rebuild and restart to load the new backend.

## Start the database and backend

Open PowerShell on your device in this project folder and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1
```

This process-level execution-policy setting applies to this invocation only. It does not change the machine's saved policy.

The script builds/tests the backend, excluding a test that sends live emails to the original developer. It creates a separate PostgreSQL cluster bound to `127.0.0.1:54329`, creates `flora_fusion`, lets Flyway apply the five migrations and seed the catalog, starts Spring Boot on port 8081, checks the health and product APIs, and then connects the frontend to the backend. It preserves existing external-service settings. It does not change your existing PostgreSQL installation's databases or password.

Local database files, logs and generated credentials are under `scratch/local-runtime/`, which Git ignores. Backend credentials are in `backend/.env`; frontend public configuration is in `.env.local`. Keep these private. If startup fails, read `scratch/local-runtime/backend.stdout.log` and `backend.stderr.log`, or the Maven output. Do not delete a database directory to retry.

Once the script succeeds:

- Storefront: http://localhost:3000
- API health: http://localhost:8081/actuator/health
- Swagger: http://localhost:8081/swagger-ui.html
- Database host: `127.0.0.1`, port `54329`, database `flora_fusion`, user `flora_local`

The repository seeds `admin@florafusion.com` with password `Password@123`. This is a documented development account, not a production credential. Actual login still needs verification after startup.

## Obtain your own external-service credentials

Create keys yourself in the provider dashboard and save them directly into the local files. Restart the backend after changing `backend/.env`. Next.js normally reloads after `.env.local` changes.

| Feature | Provider dashboard and setup | Local configuration | Remaining limitation |
| --- | --- | --- | --- |
| Gemini AI | https://aistudio.google.com/apikey — sign in, choose/create a project, create an API key | `backend/.env`: `GEMINI_API_KEY`; choose a model available in your project's dashboard as `GEMINI_MODEL` | Without a key, the backend uses its local recommendation engine. Confirm model access before testing. |
| Google sign-in | https://console.cloud.google.com/auth/clients — configure Branding/Audience, create a **Web application** OAuth client; add `http://localhost:3000` and `http://127.0.0.1:3000` as authorized JavaScript origins | Client ID goes in both `backend/.env` as `GOOGLE_CLIENT_ID` and `.env.local` as `NEXT_PUBLIC_GOOGLE_CLIENT_ID` | Use the Client ID, not an OAuth client secret, in frontend configuration. Add your account as a test user when required by the consent configuration. |
| Transactional email | https://resend.com/api-keys — create an account/key; use the provider's allowed test sender/recipient until your own sending domain is verified | `backend/.env`: `EMAIL_PROVIDER=resend`, `RESEND_API_KEY`, `EMAIL_FROM` | Current `EMAIL_PROVIDER=mock` captures mail without delivering it. Registration verification/password reset require delivered mail for normal use. |
| Razorpay test payments | https://dashboard.razorpay.com/ — use **Test Mode**, open account settings/API keys and generate test credentials | Backend: `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`; frontend: `NEXT_PUBLIC_RAZORPAY_KEY_ID` | The test-only integration now creates server-priced Razorpay orders, persists checkout bindings, verifies HMAC signatures and captured status/amount/currency, and prevents duplicate fulfillment. Ten gateway regression tests pass. Rebuild/restart to apply Flyway V6, then complete one Test Mode checkout. Live keys are deliberately rejected. |
| Shiprocket | https://app.shiprocket.in/ — create/configure your account and pickup location; follow its API-user setup | Backend: `SHIPROCKET_EMAIL`, `SHIPROCKET_PASSWORD`, `SHIPROCKET_PICKUP_LOCATION` | Test mode stays enabled. Real shipments require provider setup and explicit authorization. |
| n8n campaigns | https://app.n8n.cloud/ — create an instance/workflow and configure the repository's workflow/webhook | Backend: `N8N_WEBHOOK_URL`, `N8N_WEBHOOK_SECRET`, `N8N_INTERNAL_SECRET` | Do not activate email campaigns until recipients and sending are explicitly approved. |

Creating keys does not complete an integration by itself. Each provider needs a real test after configuration. No external credentials have been obtained or verified by the assistant yet, and no live emails, charges, or shipments have been authorized.

Official setup references:

- https://ai.google.dev/gemini-api/docs/api-key
- https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid
- https://resend.com/docs/dashboard/api-keys/introduction
- https://razorpay.com/docs/payments/dashboard/account-settings/api-keys/


## Verified local services

PostgreSQL and the backend have been started successfully with 31 products. Gemini returned source=gemini. A Resend test email was received by the user. Google sign-in was reported working by the user. Razorpay test credentials authenticated successfully in a read-only API check; a complete payment through checkout is still pending after rebuilding the payment integration.
