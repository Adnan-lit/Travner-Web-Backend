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
| `OPENROUTER_MODELS` | Optional; comma-separated OpenRouter model IDs, default two free chat models, then `openrouter/free`. The first is the default and the rest are fallbacks. |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `MAIL_FROM`, `FRONTEND_URL` | Verification and password-reset email. Leave `SMTP_HOST` empty to skip sending (logged as a warning). |
| `PAYMENT_BKASH_NUMBER`, `PAYMENT_ROCKET_NUMBER`, `PAYMENT_NAGAD_NUMBER` | The shop's receiving number for each mobile wallet (`01XXXXXXXXX`). A wallet appears at checkout only when its number is set; buyers send money there and enter the transaction ID, and an admin confirms it from the order page. |
| `PAYMENT_*_ACCOUNT_TYPE` | `PERSONAL` (buyers use Send Money, the default) or `MERCHANT` (buyers use Payment). |
| `PAYMENT_COD_ENABLED` | `true` by default; set `false` to turn off cash on delivery. |
| `APP_BOOTSTRAP_ADMIN_USERNAME`, `APP_BOOTSTRAP_ADMIN_PASSWORD` | Optional one-time first admin. There is no default admin. |
| `APP_PROMOTE_ADMIN_USERNAME` | Optional and one-time. Gives this existing account the admin role at startup; remove it afterwards. |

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
- `FRONTEND_URL`, `MAIL_FROM`, `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD`:
  email for verification and password reset (any SMTP provider; port 587
  with STARTTLS by default). Without `SMTP_HOST` no email is sent.

The frontend reaches the API through a same-origin Vercel rewrite (the refresh
cookie is `SameSite=Strict`), and chat connects directly to `/ws` on Render.
The STOMP broker and rate limiter are in-memory, so run a **single instance**.

On the free plan Render stops the service after 15 minutes without requests.
The next request then waits about two minutes while it starts again, and chat
WebSockets drop. A paid instance type never sleeps. To keep a free service
awake, have an external uptime monitor request `/actuator/health` every 5 to 10
minutes; running all month uses up to 744 of the 750 free instance hours that
all free services in a Render workspace share. A scheduled GitHub Actions
workflow can't do it: GitHub started this repo's 10-minute schedule only every
few hours.

## AI assistant

`AIService` calls OpenRouter with the models in `OPENROUTER_MODELS` (default
`google/gemma-4-26b-a4b-it:free`, `nvidia/nemotron-3.5-super-vl:free`, then
`openrouter/free`, which routes to a random free model). It sends the chosen
model first and up to two others as fallbacks, which OpenRouter tries in order.
Requests turn reasoning off, because it counts towards the answer's token limit
and can leave the answer empty. An empty answer, a 5xx, a 400 or a timeout is
retried once, starting from the next model; the log names the model and why it
stopped.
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
