# Local setup and troubleshooting

Follow the numbered steps in [README.md](README.md) first. The Windows helper starts Next.js on `3000`, Spring Boot on `8081` and a dedicated PostgreSQL cluster on `54329`.

## Generated configuration

On the first run, `scripts/start-local.ps1` creates ignored `backend/.env` and `.env.local` files, with a random database password and JWT secret. Private PostgreSQL data and logs go under `scratch/local-runtime/`. Do not commit or delete that directory as a troubleshooting shortcut.

Keep generated database values when adding your provider credentials. The examples describe manual configuration and intentionally contain placeholders.

## Restarting services

From the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -BackendPort 8081
```

The helper reuses running processes. After backend code or environment changes, stop the backend belonging to this checkout before rerunning it. Inspect the recorded process first:

```powershell
$backendProcessId = [int](Get-Content .\scratch\local-runtime\backend.pid)
Get-Process -Id $backendProcessId
```

Verify that this is the project's Java process before using `Stop-Process -Id $backendProcessId`. If another application legitimately needs `8081`, use `-BackendPort 8082`; the helper updates the frontend API URL.

For frontend-only development with the backend already running, use `npm.cmd run dev`. The `.cmd` suffix avoids PowerShell blocking `npm.ps1` or `npx.ps1`.

## Manual PostgreSQL configuration

For an existing PostgreSQL database instead of the helper's cluster:

1. Create an empty database named `flora_fusion` owned by your development database user.
2. Copy `backend/.env.example` to `backend/.env`. Set the JDBC URL, username, password and a new JWT secret. Set `EMAIL_PROVIDER=mock` if no email provider is configured.
3. Copy `.env.example` to `.env.local`. Set `NEXT_PUBLIC_API_URL=http://localhost:8081/api/v1`; replace provider placeholders when enabling those features.
4. From `backend`, run `mvn.cmd spring-boot:run`. Flyway applies migrations automatically.
5. In another terminal at the project root, run `npm.cmd ci`, then `npm.cmd run dev`.

Do not run the dedicated-cluster helper with conflicting manual database configuration. Preserve committed Flyway migrations, including historical tables no longer used by an active feature, so existing databases can upgrade consistently.

## Provider setup

| Integration | Dashboard | Configuration |
| --- | --- | --- |
| Gemini | https://aistudio.google.com/api-keys | Backend `GEMINI_API_KEY`; choose an available model |
| Google | https://console.cloud.google.com/auth/clients | Same client ID in frontend/backend; authorize local origins and deployed callback |
| Resend | https://resend.com/api-keys | Backend key, `EMAIL_PROVIDER=resend` and allowed sender |
| Razorpay | https://dashboard.razorpay.com/ | Matching Test Mode ID/secret; only the ID is public |
| Shiprocket | https://app.shiprocket.in/ | API-user email/password, pickup location, `SHIPROCKET_TEST_MODE=true` |

## Troubleshooting

- **Website unavailable:** check local processes; try `http://127.0.0.1:3000` if `localhost` fails.
- **Startup failure:** inspect `scratch/local-runtime/postgres.log`, `backend.stdout.log` and `backend.stderr.log`; check installation paths and ports.
- **Google redirect mismatch:** compare exact scheme, host, port and callback with the OAuth client's configuration.
- **CORS errors:** set backend `CORS_ALLOWED_ORIGINS` to the frontend origin, without a trailing slash.
- **No email:** mock mode does not send. Resend's test sender restricts recipients; inspect provider logs and sender verification.
- **Shipping:** keep the courier-dispatch guard enabled for demonstrations. It does not prevent all provider API calls: creating a shipping order can still affect your Shiprocket account.

## Demo verification

The deployed frontend and catalog API have returned successful responses; the catalog exposes 31 products. Google sign-in and Razorpay Test Mode checkout were reported working in the deployed demo. Gemini and Resend were exercised locally; retest after changing deployment credentials. Shiprocket authentication was checked without creating a real shipment.
