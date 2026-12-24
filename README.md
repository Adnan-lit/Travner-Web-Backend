# Travner Backend

Spring Boot 3.5 / Java 21 REST + STOMP API for Travner: community posts,
marketplace, chat, itineraries, travel buddies, local guides and an
OpenRouter-backed AI travel assistant. Data lives in MongoDB (files in GridFS).

## Run locally

Requirements: JDK 21 and MongoDB **running as a replica set** (Atlas clusters
are; for a local `mongod` start it with `--replSet rs0` and run `rs.initiate()`
once). Checkout and cart updates use `@Transactional` and fail on a standalone
server; the backend logs a startup `WARN` and reports
`mongoReplicaSet.replicaSet=false` on `/actuator/health` in that case.

```bash
cp env.example .env   # loaded automatically by spring-dotenv
./mvnw spring-boot:run
```

The API listens on `http://localhost:8080`.

All variables are documented in [`env.example`](env.example). The important ones:

| Variable | Notes |
|---|---|
| `MONGODB_URI`, `MONGODB_DATABASE` | Required. Put pool/timeout options in the URI. |
| `SPRING_PROFILES_ACTIVE` | `dev` locally, `prod` in deployment. |
| `JWT_PRIVATE_KEY_PEM`, `JWT_PUBLIC_KEY_PEM` | Set in production, otherwise tokens are invalidated on every restart. |
| `CORS_ALLOWED_ORIGINS`, `WS_ALLOWED_ORIGINS` | Exact frontend origins. |
| `OPENROUTER_API_KEY` | Optional; enables `/api/ai/**`. Without it those endpoints answer 503 `AI_UNAVAILABLE`. |
| `OPENROUTER_MODELS` | Optional; comma-separated OpenRouter model IDs, default `openrouter/free`. The first is the default and the rest are fallbacks. |
| `BREVO_API_KEY`, `MAIL_FROM`, `FRONTEND_URL` | Verification and password-reset email, sent through Brevo's HTTPS API. `MAIL_FROM` must be a sender verified in Brevo. |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD` | Used for email only when `BREVO_API_KEY` is empty; Render's free plan blocks SMTP. With neither set, no email is sent (logged as a warning). |
| `PAYMENT_BKASH_NUMBER`, `PAYMENT_ROCKET_NUMBER`, `PAYMENT_NAGAD_NUMBER` | The shop's receiving number for each mobile wallet (`01XXXXXXXXX`). A wallet appears at checkout only when its number is set; buyers send money there and enter the transaction ID, and an admin confirms it from the order page. |
| `PAYMENT_*_ACCOUNT_TYPE` | `PERSONAL` (buyers use Send Money, the default) or `MERCHANT` (buyers use Payment). |
| `PAYMENT_COD_ENABLED` | `true` by default; set `false` to turn off cash on delivery. |
| `APP_BOOTSTRAP_ADMIN_USERNAME`, `APP_BOOTSTRAP_ADMIN_PASSWORD` | Optional one-time first admin. There is no default admin. |

## Deploy to Render

The service is defined in [`render.yaml`](render.yaml) (Docker, Singapore,
health check on `/actuator/health`). In Render choose **New → Blueprint**, point
it at this repo, then fill in the secrets it asks for:

- `MONGODB_URI`: an Atlas connection string (Atlas is a replica set, which is
  required). Put the Atlas cluster in the same region and allow Render's
  outbound IPs in the Atlas network access list.
- `JWT_PRIVATE_KEY_PEM` / `JWT_PUBLIC_KEY_PEM`: paste the PEM files as-is
  (multi-line values are fine). Generate them once:

  ```bash
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
  openssl pkey -in jwt-private.pem -pubout -out jwt-public.pem
  ```

- `CORS_ALLOWED_ORIGINS` and `WS_ALLOWED_ORIGINS`: the exact Vercel origin,
  e.g. `https://travner.vercel.app`.
- `OPENROUTER_API_KEY`: optional.
- `FRONTEND_URL`, `MAIL_FROM`, `BREVO_API_KEY`: email for verification and
  password reset. Render's free plan blocks SMTP ports, so the backend sends
  through Brevo's HTTPS API (the free plan sends 300 emails a day):
  1. Create a free account at <https://www.brevo.com>, then add and verify
     the address `MAIL_FROM` names as a sender. Until you authenticate a
     domain of your own in Brevo, it replaces a free-mail sender, such as a
     Gmail address, with an address of its own.
  2. Create an API key in Brevo and set it as `BREVO_API_KEY`.
  3. In Brevo, under Settings > Security > Authorized IPs, add the service's
     outbound IPs (Render: the service's Connect menu, Outbound tab) or turn
     off IP blocking for API keys. Brevo first authorizes the IPs a new key is
     used from, then blocks unknown IPs once it has seen no new one for 30 days.
  4. Ask for a password reset, then check the inbox or Brevo's transactional
     logs. The `prod` profile logs only warnings and errors, so Render's logs
     show a failed send (`Failed to send ... via Brevo`) but not a good one.

  `SMTP_HOST`, `SMTP_USERNAME` and `SMTP_PASSWORD` still work when
  `BREVO_API_KEY` is empty, e.g. locally or on a paid instance.

The frontend reaches the API through a same-origin Vercel rewrite (the refresh
cookie is `SameSite=Strict`), and chat connects directly to `/ws` on Render.
The STOMP broker and rate limiter are in-memory, so run a **single instance**.

## AI assistant

`AIService` calls OpenRouter with the models in `OPENROUTER_MODELS` (default
`openrouter/free`, which routes to a currently free model). It sends the chosen
model first and up to two others as fallbacks, which OpenRouter tries in order.
Free model IDs come and go: if a listed model disappears, the next one answers,
and `/api/ai/health` shows when OpenRouter last answered and last failed.

Get a key at <https://openrouter.ai/keys> and set `OPENROUTER_API_KEY`. When
OpenRouter fails, the API answers 503 with code `AI_UNAVAILABLE`, and the failure
is not cached. Each account may send 10 AI requests a minute and 30 a day.
`/api/ai/models` and `/api/ai/health` need a signed-in user:

```bash
curl -H "Authorization: Bearer $ACCESS_TOKEN" http://localhost:8080/api/ai/health
```

## Tests

```bash
./mvnw test
```

Integration tests start a MongoDB replica set through Testcontainers and are
skipped when Docker is unavailable.
