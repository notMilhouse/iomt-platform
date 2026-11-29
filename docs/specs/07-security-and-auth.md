# Security, Authentication & Transport Hardening Specification

## 1. Scope

This specification defines the security architecture for Phase 5.1–5.2 across `HubService`, the Web Dashboard, and Eclipse Mosquitto:
- User authentication and role-based access control (JWT + Spring Security).
- Household/account scoping for profiles, biometric embeddings, and measurements.
- Encrypted LAN transport (MQTTS over port `8883` and HTTPS via Nginx).

---

## 2. Authentication & Authorization Model (`HubService`)

### 2.1 Database Schema (`V2__auth_and_users.sql`)

```mermaid
erDiagram
    household ||--o{ app_user : "contains"
    household ||--o{ profile : "owns"
    app_user ||--o{ refresh_token : "issues"

    household {
        uuid id PK
        varchar_100 name "NOT NULL"
        timestamptz created_at "NOT NULL"
    }

    app_user {
        uuid id PK
        uuid household_id FK "NOT NULL"
        varchar_255 email "UNIQUE NOT NULL"
        varchar_255 password_hash "NOT NULL (BCrypt)"
        varchar_20 role "ADMIN | MEMBER"
        boolean enabled "NOT NULL default true"
        timestamptz created_at "NOT NULL"
    }

    refresh_token {
        uuid id PK
        uuid user_id FK "NOT NULL ON DELETE CASCADE"
        varchar_128 token_hash "UNIQUE NOT NULL (SHA-256)"
        timestamptz expires_at "NOT NULL"
        boolean revoked "NOT NULL default false"
        timestamptz created_at "NOT NULL"
    }
```

- `profile` adds `household_id UUID NOT NULL REFERENCES household(id) ON DELETE CASCADE` (backfilled to a default household during migration).
- `app_user.password_hash` uses **BCrypt** (`strength = 12`).
- Refresh tokens are persisted only as SHA-256 hashes (`token_hash`) with rotation on refresh and revocation on logout.

### 2.2 JWT Token Strategy
- **Algorithm**: HMAC-SHA256 (`HS256`) with a 256-bit+ secret supplied via `JWT_SECRET` (or `RS256` asymmetric keypair for multi-service verification).
- **Access Token**: Short-lived (`15 min`), sent as `Authorization: Bearer <token>`, carrying claims `{ sub: userId, email, role, householdId, iat, exp }`.
- **Refresh Token**: Long-lived (`7 days`), issued as an `HttpOnly; SameSite=Strict; Secure` cookie on `/api/auth/refresh` (minimizing XSS exposure).

### 2.3 Auth Endpoints (`/api/auth`)

| Method & Path | Access | Request | Response |
|---|---|---|---|
| `POST /api/auth/register` | Public (or Admin-only when `app.auth.open-registration=false`) | `{ email, password, householdName? }` | `201 Created` `{ accessToken, user }` + refresh cookie |
| `POST /api/auth/login` | Public | `{ email, password }` | `200 OK` `{ accessToken, user }` + refresh cookie |
| `POST /api/auth/refresh` | Refresh Cookie | — | `200 OK` `{ accessToken, user }` (rotates refresh token) |
| `POST /api/auth/logout` | Authenticated | — | `204 No Content` (revokes refresh token & clears cookie) |
| `GET /api/auth/me` | Authenticated | — | `200 OK` `{ id, email, role, householdId }` |

### 2.4 Route Authorization Matrix

| Route Pattern | Required Role | Scoping Rule |
|---|---|---|
| `/api/auth/**`, `/actuator/health` | Public | — |
| `/swagger-ui/**`, `/v3/api-docs/**` | Public in `dev`, `ADMIN` in `prod` | Controlled by Spring profile |
| `/api/profiles/**`, `/api/embeddings/**`, `/api/measurements/**` | `MEMBER` or `ADMIN` | Strictly filtered to caller's `householdId` |
| `/api/events/stream` (SSE) | `MEMBER` or `ADMIN` | Authenticated via short-lived one-time SSE ticket (`POST /api/auth/sse-ticket` -> `?ticket=...`) so long-lived JWTs never appear in URL query logs |
| `/api/devices/**`, `/actuator/prometheus` | `ADMIN` | Household/cluster scope |

---

## 3. Web Dashboard Authentication Flow

- **Auth Context (`src/context/AuthContext.tsx`)**: Holds in-memory `accessToken` and current `user` (never stored in `localStorage`). On app boot, silently calls `POST /api/auth/refresh` to restore an active session via the `HttpOnly` cookie.
- **API Client Interceptor**: Attaches `Authorization: Bearer <accessToken>` automatically; on `401 Unauthorized`, attempts a single silent refresh and retries the original request before redirecting to `/login`.
- **Views**: Clean `LoginPage` and `RegisterPage` components, plus an account/logout menu in the dashboard header.
- **SSE Authentication**: Calls `POST /api/auth/sse-ticket` (30s TTL, single-use) before opening `new EventSource('/api/events/stream?ticket=...')`.

---

## 4. Transport Encryption (MQTTS & HTTPS)

### 4.1 Local LAN Certificate Provisioning (`prod/fog/certs/`)
- A helper script (`prod/fog/generate-certs.sh`) generates a local Root CA (`ca.crt`, `ca.key`) and server certificates (`mosquitto.crt`, `nginx.crt`) with SAN entries for Docker service names (`mosquitto`, `web-dashboard`) and local LAN hostnames/IPs.
- All generated `.key` and `.crt` files live in an untracked `certs/` directory / Docker volume.

### 4.2 Mosquitto TLS Listener (`8883`)
```conf
listener 8883
protocol mqtt
cafile /mosquitto/certs/ca.crt
certfile /mosquitto/certs/mosquitto.crt
keyfile /mosquitto/certs/mosquitto.key
tls_version tlsv1.3
```
- `HubService` connects using `ssl://mosquitto:8883` with custom JVM truststore (`MQTT_TRUSTSTORE_PATH`).
- Python Edge Client connects using `--tls-ca-cert /path/to/ca.crt --broker-port 8883`.
- ESP32-S3 firmware embeds `ca.crt` in flash (`CONFIG_BROKER_CERTIFICATE_OVERRIDDEN`) and uses `mqtts://`.

### 4.3 Nginx HTTPS Reverse Proxy
- Optional TLS server block listening on `443` (with HTTP `80 -> 443` redirect) terminating TLS with `nginx.crt` / `nginx.key` and enabling `Secure` cookies and `getUserMedia` webcam access over LAN IP addresses (browsers require HTTPS for `getUserMedia` on non-`localhost` origins).
