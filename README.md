# Learn Backend

Spring Boot backend for the **Learn** mobile learning app. Handles user accounts, deck/question storage,
solo quiz attempts, and battle session records.

Slide parsing and AI question generation are handled by a separate Python microservice. This backend does
not reimplement that logic — it only exposes an endpoint (`POST /api/decks/{deckId}/questions/bulk`, owner only) through which the app
saves the Python service's generated questions.

> **Scope:** JWT authentication (see [Authentication](#authentication)), core CRUD and real-time Battle Mode
> (see [Battle Mode](#battle-mode)). Analytics endpoints are not implemented yet.

## Tech stack

- Java 17
- Spring Boot 3.3 (Web, Data JPA, Validation, Security)
- JJWT (HS256 access tokens)
- PostgreSQL
- Maven
- Lombok
- Firebase Admin SDK (Battle Mode: Realtime Database broadcast + custom sign-in tokens)

## Environment variables

The application reads its database connection entirely from environment variables — no credentials are
hardcoded anywhere in the repo.

| Variable      | Description                              | Example                                                    |
|---------------|------------------------------------------|------------------------------------------------------------|
| `DB_URL`      | JDBC URL for the PostgreSQL database     | `jdbc:postgresql://your-neon-host/your-db?sslmode=require` |
| `DB_USERNAME` | Database username                        | `learn_user`                                               |
| `DB_PASSWORD` | Database password                        | `changeme`                                                 |
| `PORT`        | (Optional) HTTP port, defaults to `8080` | `8080`                                                     |
| `FIREBASE_CREDENTIALS_PATH` | Path to the Firebase service-account JSON (Battle Mode) | `./firebase-service-account.json` |
| `FIREBASE_CREDENTIALS_JSON` | The whole service-account JSON, base64-encoded (Battle Mode; production). Wins over `FIREBASE_CREDENTIALS_PATH` if both are set | see [Deploying to Render](#deploying-to-render) |
| `FIREBASE_DATABASE_URL` | Realtime Database URL (Battle Mode) | `https://your-project-id-default-rtdb.firebaseio.com` |
| `BATTLES_FAKE_RTDB` | (Optional, local testing only) `true` runs battles against an in-memory RTDB stand-in | `false` |
| `JWT_SECRET`  | **Required.** HS256 signing key for access tokens, at least 32 bytes | output of `openssl rand -base64 48` |
| `FREE_DAILY_GENERATIONS` | (Optional) Free generations per day, see [Generation quota](#generation-quota) | `3` |
| `MAX_REWARDED_PER_DAY` | (Optional) Extra generations a free user can earn from rewarded ads per day | `3` |
| `TICKET_TTL_MINUTES` | (Optional) How long a generation ticket holds its slot | `30` |
| `ALLOW_CLIENT_REWARD` | (Optional, **development only**) `true` enables `POST /api/rewards/claim` | `false` |
| `ADMOB_REWARD_ITEM` | (Optional) If set, AdMob callbacks must carry this `reward_item` | `generation` |
| `PREMIUM_GRANTED_EMAILS` | (Optional) Comma-separated emails given premium by hand at startup (the owner's is always included) | `tester@example.com` |

`JWT_SECRET` is required: the app refuses to start if it is missing or shorter than 32 bytes, with an error saying
so. Generate one with `openssl rand -base64 48` (64 characters). Keep it secret, use a different one per
environment, and note that changing it logs everyone out of their access tokens (refresh tokens keep working).

The `FIREBASE_*` variables are optional (the key via `FIREBASE_CREDENTIALS_JSON` or `FIREBASE_CREDENTIALS_PATH`,
plus `FIREBASE_DATABASE_URL`): without them the app starts normally, logs an error saying battles
aren't configured, and every battle endpoint returns `503 Battles are not configured`.

### Option A: `.env` file (recommended)

The project uses [`spring-dotenv`](https://github.com/paulschwarz/spring-dotenv) to automatically load a
`.env` file at the project root into the Spring environment on startup, so you don't have to export
variables manually every session.

1. Copy the example file:

   ```bash
   cp .env.example .env
   ```

2. Edit `.env` and fill in your real Neon (or other PostgreSQL) credentials:

   ```dotenv
   DB_URL=jdbc:postgresql://your-neon-host/your-db?sslmode=require
   DB_USERNAME=your_username
   DB_PASSWORD=your_password
   JWT_SECRET=<output of: openssl rand -base64 48>
   ```

`.env` is already listed in `.gitignore` and will never be committed — only `.env.example` (with
placeholder values) is tracked in the repo.

### Option B: shell environment variables

If you'd rather not use a `.env` file, you can export the variables directly, e.g. on PowerShell:

```powershell
$env:DB_URL = "jdbc:postgresql://your-neon-host/your-db?sslmode=require"
$env:DB_USERNAME = "your_username"
$env:DB_PASSWORD = "your_password"
```

or on bash/macOS/Linux:

```bash
export DB_URL=jdbc:postgresql://your-neon-host/your-db?sslmode=require
export DB_USERNAME=your_username
export DB_PASSWORD=your_password
```

## Running locally

1. Make sure the PostgreSQL database referenced by `DB_URL` exists and is reachable (e.g. a Neon project).
2. Set up your credentials via `.env` (Option A above) or exported shell variables (Option B).
3. Run:

```bash
mvn spring-boot:run
```

The API will be available at `http://localhost:8080`. Tables are created/updated automatically on startup
against the target database, since `spring.jpa.hibernate.ddl-auto` is set to `update` — no manual schema
setup is needed the first time you point this at a fresh database.

## API overview

Interactive API docs (Swagger UI) are served at `http://localhost:8080/swagger-ui/index.html`, and the raw
OpenAPI spec at `/v3/api-docs`.

| Method | Path                                 | Description                                      |
|--------|--------------------------------------|--------------------------------------------------|
| POST   | `/api/auth/register`                 | Create an account → tokens + user (public, rate limited) |
| POST   | `/api/auth/login`                    | Log in → tokens + user (public, rate limited)    |
| POST   | `/api/auth/refresh`                  | Rotate the refresh token → new token pair (public) |
| POST   | `/api/auth/logout`                   | Revoke a refresh token                           |
| GET    | `/api/users/me`                      | The current user (`isPremium` is effective premium; `premiumSource`) |
| GET    | `/api/quota`                         | Today's generation quota                         |
| POST   | `/api/generations/tickets`           | Take a generation slot → signed ticket for the parser |
| POST   | `/api/generations/tickets/{id}/release` | Give the slot back after a failed/cancelled job |
| POST   | `/api/rewards/claim`                 | Claim a rewarded-ad generation (dev only, `ALLOW_CLIENT_REWARD`) |
| GET    | `/api/rewards/admob-ssv`             | AdMob server-side verification callback (public, signed by Google) |
| GET    | `/api/health`                        | Liveness check (public)                          |
| POST   | `/api/decks`                         | Create a deck (owned by you)                     |
| GET    | `/api/decks/mine`                    | List your decks, newest first                    |
| GET    | `/api/decks/{id}`                    | Fetch a deck (owner only)                        |
| GET    | `/api/decks/{id}/parsed-content`     | Get the deck's stored parser output (owner only) |
| PATCH  | `/api/decks/{id}`                    | Rename a deck (owner only)                       |
| DELETE | `/api/decks/{id}`                    | Delete a deck and everything referencing it (owner only) |
| POST   | `/api/decks/{deckId}/questions/bulk` | Save a batch of AI-generated questions to a deck (owner only) |
| PUT    | `/api/decks/{deckId}/questions`      | Replace all of a deck's questions (owner only)   |
| GET    | `/api/decks/{deckId}/questions`      | List a deck's questions, with answers (owner only) |
| POST   | `/api/quiz-attempts`                 | Submit a completed solo quiz attempt (your deck) |
| GET    | `/api/quiz-attempts/mine`            | Your quiz attempt history                        |
| GET    | `/api/firebase/token`                | Firebase custom token for reading battle state   |
| POST   | `/api/battles`                       | Create a battle (host)                           |
| PATCH  | `/api/battles/{id}/settings`         | Change question count / seconds (host, lobby)    |
| POST   | `/api/battles/join`                  | Join by code                                     |
| POST   | `/api/battles/{id}/leave`            | Leave                                            |
| POST   | `/api/battles/{id}/start`            | Start (host, 2+ players)                         |
| POST   | `/api/battles/{id}/answer`           | Answer the current question                      |
| GET    | `/api/battles/{id}`                  | State snapshot for reconnecting (participants)   |
| GET    | `/api/battles/{id}/results`          | Final ranking and answer review (participants)   |

Everything except the endpoints marked *public*, Swagger UI and `/v3/api-docs` needs
`Authorization: Bearer <accessToken>`. The user always comes from the token; no endpoint takes a user id.

## Authentication

Stateless JWT auth (no sessions, no cookies, CSRF disabled).

| Token | Lifetime | What it is |
|-------|----------|------------|
| Access token | 15 minutes | HS256 JWT signed with `JWT_SECRET`; `sub` = user id, plus `username`. Send as `Authorization: Bearer <token>`. |
| Refresh token | 30 days | Random opaque string (32 bytes, base64url), **not** a JWT. Only its SHA-256 hash is stored, in `refresh_tokens`. |

**Flow**

1. `POST /api/auth/register` or `POST /api/auth/login` → `{ accessToken, refreshToken, user }`.
2. Call the API with `Authorization: Bearer <accessToken>`.
3. When a call returns `401` with `"Access token expired"`, call `POST /api/auth/refresh { refreshToken }` →
   `{ accessToken, refreshToken }`, store **both** (the old refresh token is now revoked), and retry.
4. `POST /api/auth/logout { refreshToken }` (with the access token) revokes that refresh token. The access token
   remains valid until it expires, at most 15 minutes.

**Rules**

- Rotation: every refresh revokes the presented token (`revokedAt`, `replacedBy` = the new token's row) and
  issues a new one.
- Reuse detection: presenting a refresh token that was already revoked (rotated away *or* logged out) means
  someone else has a copy, so **all** of that user's refresh tokens are revoked and every device must log in
  again (`401 Refresh token has been revoked`). Clients must therefore discard a refresh token after using it
  and after logout.
- Login returns the identical `401 Invalid credentials` for an unknown email and a wrong password.
- Rate limit: `POST /api/auth/login` and `POST /api/auth/register` allow 10 attempts per IP per 15 minutes each,
  then `429 Too Many Requests` with a `Retry-After` header. The limit is in memory, per instance. It uses the
  connection's IP: behind a reverse proxy set `server.forward-headers-strategy=native` (or `framework`) so the
  real client IP is used.
- Errors (`401`, `403`, `429`) use the same JSON `ErrorResponse` as every other error:
  `{ timestamp, status, error, message, details }`. `401` messages: `Authentication required` (no token),
  `Access token expired`, `Invalid access token`.
- Tokens and passwords are never logged. Expired refresh-token rows are deleted daily.

**Swagger:** open `/swagger-ui/index.html`, call `POST /api/auth/login`, copy `accessToken`, click **Authorize**
and paste it (without `Bearer `). Every request then sends it.

> Schema change: a new `refresh_tokens` table (id, user_id, token_hash unique, expires_at, revoked_at, created_at,
> replaced_by). `ddl-auto=update` creates it on startup.

## Example requests

### Register

```bash
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "student@example.com",
    "username": "studious_stu",
    "password": "hunter22"
  }'
```

`201 Created` with `{ "accessToken": "...", "refreshToken": "...", "user": { id, email, username, isPremium, createdAt } }`.
`409` if the email or username is taken.

### Log in

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "student@example.com",
    "password": "hunter22"
  }'
```

`200 OK` with the same shape as register, or `401` `Invalid credentials`.

### Refresh and log out

```bash
curl -X POST http://localhost:8080/api/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken": "<refreshToken>"}'

curl -X POST http://localhost:8080/api/auth/logout \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"refreshToken": "<refreshToken>"}'
```

The examples below assume `ACCESS_TOKEN` holds a current access token.

### Create a deck

```bash
curl -X POST http://localhost:8080/api/decks \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "title": "Intro to Cell Biology",
    "subject": "Biology",
    "level": "SECONDARY",
    "sourceFileRef": "slides/cell-biology-101.pdf",
    "parsedContent": "{\"slides\":[{\"index\":1,\"text\":\"The cell is...\"}]}"
  }'
```

`parsedContent` is optional: the Python parser's `/parse` JSON response, sent as a **string**
(e.g. `"parsedContent": "{\"slides\":[...]}"`). It is stored in the `decks.parsed_content` TEXT column but never
returned in deck responses because it can be large. Instead, every `DeckResponse` carries
`"canRegenerate": true|false`, which says whether parsed content is stored.

> Schema change: `parsed_content` is a new nullable column. `ddl-auto=update` adds it on the next startup, and
> existing decks get `NULL` (`canRegenerate: false`).

## Deck management (owner only)

Decks are private. These endpoints return `403 Forbidden` if the authenticated user isn't the deck's owner and
`404` if the deck doesn't exist. List your own decks with `GET /api/decks/mine`.

### Get stored parsed content

```bash
curl -H "Authorization: Bearer $ACCESS_TOKEN" "http://localhost:8080/api/decks/{deckId}/parsed-content"
```

Returns `{"parsedContent": "<json string>"}`, or `409 Conflict` if the deck has no stored parsed content.

### Rename a deck

```bash
curl -X PATCH "http://localhost:8080/api/decks/{deckId}" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"title": "Cell Biology (revised)"}'
```

`title` must not be blank and can be at most 200 characters. Returns the updated `DeckResponse`.

### Delete a deck

```bash
curl -X DELETE -H "Authorization: Bearer $ACCESS_TOKEN" "http://localhost:8080/api/decks/{deckId}"
```

Returns `204 No Content`. In a single transaction it deletes the deck's battle participants, battles, quiz
attempts and questions, then the deck itself. This cannot be undone.

### Replace a deck's questions

```bash
curl -X PUT "http://localhost:8080/api/decks/{deckId}/questions" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"questions": [ ...same shape as /bulk... ]}'
```

Deletes all of the deck's existing questions and saves the new ones in one transaction, returning the new
questions. Existing quiz attempts are kept; their `answersJson` is treated as history.

### Bulk-save AI-generated questions for a deck

```bash
curl -X POST "http://localhost:8080/api/decks/11111111-1111-1111-1111-111111111111/questions/bulk" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "questions": [
      {
        "questionText": "What is the powerhouse of the cell?",
        "options": ["Nucleus", "Mitochondria", "Ribosome", "Golgi apparatus"],
        "correctAnswer": "Mitochondria",
        "difficulty": "EASY",
        "topicTag": "cell-organelles"
      }
    ]
  }'
```

### Submit a solo quiz attempt

```bash
curl -X POST http://localhost:8080/api/quiz-attempts \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "deckId": "11111111-1111-1111-1111-111111111111",
    "score": 8,
    "answersJson": "{\"q1\":\"Mitochondria\"}"
  }'
```

## Generation quota

Generating a quiz (parse + generate, or Regenerate) costs real AI money, so it is metered on the server.

- **Free users:** `FREE_DAILY_GENERATIONS` (3) per day, plus one per rewarded ad watched, up to
  `MAX_REWARDED_PER_DAY` (3) ads a day. **Premium users:** unlimited.
- **Premium** is `users.is_premium` (store purchases; RevenueCat later) **or** `users.premium_granted` (given by
  hand). `GET /api/users/me` returns the effective `isPremium` plus `premiumSource`: `"store"`, `"granted"` or `null`.
  At every startup `premium_granted` is set for the owner's account and any `PREMIUM_GRANTED_EMAILS`. This only
  grants: to take premium away, set the column to `false` (and drop the email from the list).
- **The day** runs 00:00 to 00:00 Africa/Accra (UTC+0). A ticket counts toward the day it was issued.

`GET /api/quota`:

```json
{"premium":false,"dailyLimit":3,"used":1,"bonus":1,"remaining":3,"rewardedRemainingToday":2,"resetsAt":"2027-01-03T00:00:00Z"}
```

`used` = today's tickets that are CONSUMED, or ISSUED and not yet expired. `bonus` = today's reward grants.
`remaining` = `max(0, dailyLimit + bonus − used)`, or `null` for premium. `rewardedRemainingToday` is 0 for premium.

### Tickets: the app's flow

1. Before calling the parser: `POST /api/generations/tickets` with `{"kind":"UPLOAD"}` or
   `{"kind":"REGENERATE","deckId":"..."}` (you must own the deck). → `201 {ticket, ticketId, expiresAt, quota}`,
   or `403 {"code":"QUOTA_EXCEEDED", "quota":{...}}`. The user's row is locked while counting, so two quick
   requests can't both take the last slot.
2. Send `ticket` to the parser. It is an HS256 JWT signed with the same `JWT_SECRET`: `sub` = user id,
   `aud` = `"learn-parser"`, `jti` = ticket id, `kind`, `exp`. The parser should check the signature, `aud` and
   `exp`. (The backend refuses any token with an audience as an access token, so a ticket can't be used to sign in.)
3. On success, save with the ticket id: `POST /api/decks` `{..., "ticketId"}` (UPLOAD) or
   `PUT /api/decks/{id}/questions` `{"questions": [...], "ticketId"}` (REGENERATE, same deck). The ticket is marked
   CONSUMED in the same transaction. It must be yours (else `404 TICKET_NOT_FOUND`), and ISSUED, unexpired, of the
   right kind and for the right deck (else `409 TICKET_NOT_USABLE`). Requests without `ticketId` are still accepted
   for old app versions (logged as a WARN).
4. On failure or cancel: `POST /api/generations/tickets/{id}/release` gives the slot back. It is idempotent; a
   consumed ticket can't be released (409).

Unused tickets expire after `TICKET_TTL_MINUTES` (30): they stop counting at once, and a job marks them EXPIRED
every minute. Premium users get tickets too (never refused), so their usage is recorded.

### Rewarded ads (AdMob server-side verification)

In production a reward is granted only by AdMob's signed callback, never on the app's word.
(`POST /api/rewards/claim` does that for development, with `ALLOW_CLIENT_REWARD=true`; it is off by default.)

The backend checks Google's ECDSA signature against Google's published keys
(`https://www.gstatic.com/admob/reward/verifier-keys.json`, cached for a day and refetched when an unknown `key_id`
shows up). It then requires `user_id` to be an existing user id, a `transaction_id` (unique, so retries grant once)
and, if `ADMOB_REWARD_ITEM` is set, that `reward_item`. It answers 200 to every validly signed callback, including
ones that grant nothing (premium user, daily cap reached, duplicate), and 400 otherwise.

To set it up later:

1. In the AdMob console open **Apps → your app → Ad units → your rewarded ad unit → Advanced settings →
   Server-side verification**, set the callback URL to `https://<your-backend-host>/api/rewards/admob-ssv` and
   save. It must be publicly reachable over HTTPS. If you press *Verify URL*, Google's test callback has no real
   user, so this backend answers 400 to it; that is expected.
2. Name the ad unit's reward item (e.g. `generation`) and set `ADMOB_REWARD_ITEM` to the same value.
3. In the app, before showing the ad, set the SSV user id to the signed-in user's `id` (from `/api/users/me`),
   e.g. on Android `ServerSideVerificationOptions.Builder().setUserId(userId)`.
4. After the ad, call `GET /api/quota` (the callback can take a few seconds to arrive).

## Battle Mode

Real-time multiplayer quizzes for 2–6 players. **Spring Boot is the authority for the whole game**: it picks the
questions, runs the timers, checks answers and keeps score. The **Firebase Realtime Database (RTDB) is only a
broadcast channel** to the phones. The server writes all of it through the Admin SDK; clients only read it, and
write nothing except their own presence flag.

### Firebase setup

1. In the [Firebase console](https://console.firebase.google.com), open (or create) your project and add a
   **Realtime Database** (Build → Realtime Database → Create database).
2. Copy the database URL shown at the top of the Data tab (e.g.
   `https://your-project-id-default-rtdb.firebaseio.com`, or `...firebasedatabase.app` for non-US regions).
3. Project settings → Service accounts → **Generate new private key**. Save the JSON in the project root as
   `firebase-service-account.json`. It is git-ignored (as is any `*service-account*.json`). **Never commit it.**
4. Add to `.env` (in production, use `FIREBASE_CREDENTIALS_JSON` instead of a file; see
   [Deploying to Render](#deploying-to-render)):

   ```dotenv
   FIREBASE_CREDENTIALS_PATH=./firebase-service-account.json
   FIREBASE_DATABASE_URL=https://your-project-id-default-rtdb.firebaseio.com
   ```

5. Install the security rules (below), then restart the app. The log line
   `Firebase initialised for Battle Mode` confirms it.

The phone app signs in to Firebase with `GET /api/firebase/token` (with its access token) →
`{ "token": "...", "serverTime": <epoch ms> }` and `signInWithCustomToken(token)`. The token is minted for the
authenticated user only; its Firebase `uid` is their backend user id. Use `serverTime` to work out the phone's clock offset, because every RTDB time is **server** epoch ms.

> Local testing without Firebase: `BATTLES_FAKE_RTDB=true` runs battles against an in-memory stand-in, so the
> REST endpoints can be exercised in Swagger. Phones get nothing and `/api/firebase/token` returns 503. Don't
> use it in production.

### Security rules

The rules are in [`database.rules.json`](database.rules.json). To install them: Firebase console → **Realtime
Database → Rules** tab → replace the editor's contents with the file's contents → **Publish**.

What they enforce:

- `/battles/{battleId}` can be read only by a signed-in user whose uid is one of that battle's players.
- A client can write **only** `/battles/{battleId}/players/{uid}/connected`, only for its own uid, only a boolean,
  and only once the server has created that player node. That last condition stops anyone from adding themselves
  to a battle to gain read access. Use it for presence:
  `connectedRef.set(true); connectedRef.onDisconnect().set(false)`.
- Nothing else can be written by clients. The server's Admin SDK bypasses the rules.

### Game flow

| Step | Endpoint | Rules |
|------|----------|-------|
| Create | `POST /api/battles` `{ deckId, questionCount?, secondsPerQuestion? }` | Host owns the deck; deck has ≥ 3 questions. `questionCount` 3–20 (default 10; capped at the deck's size), `secondsPerQuestion` 10–30 (default 15). Questions are picked at random with a balanced mix of difficulties. Returns `{ battleId, joinCode, questionCount, secondsPerQuestion, deckTitle, ... }`. `deckId` is included only for the host, in this and every other battle response (join, settings, start, snapshot, results); other players get `deckTitle` only, so they can't look up the deck's answers mid-battle. |
| Settings | `PATCH /api/battles/{id}/settings` `{ questionCount, secondsPerQuestion }` | Host only, WAITING only, `questionCount` ≤ deck size. Re-picks the questions and updates RTDB meta. |
| Join | `POST /api/battles/join` `{ code }` | Case-insensitive. 404 if the code is unknown or that battle is over; 409 if it has started or is full (6). Rejoining just returns the battle. |
| Leave | `POST /api/battles/{id}/leave` | Lobby: removes you; if the host leaves, the battle is cancelled. In a game: you stay in the ranking and score 0 for the remaining questions. |
| Start | `POST /api/battles/{id}/start` | Host only (403), ≥ 2 players (409), WAITING only. |
| Answer | `POST /api/battles/{id}/answer` `{ questionIndex, option }` | `option` is the option's exact text. Accepted only for the current question, once, while `status` is `question`, up to 300 ms after `phaseEndsAt`. The response doesn't say whether you were right. |
| Snapshot | `GET /api/battles/{id}` | Participants only. `{ battleId, serverTime, meta, players }`, the same shape as RTDB. |
| Results | `GET /api/battles/{id}/results` | Participants only, after it finishes. Ranking with `correctCount`, `bestStreak`, `avgAnswerMs`, and every question with the correct answer and your answer. |

All battle endpoints act as the authenticated user (from the access token).

**Phases** (server-timed): `countdown` 5 s → `question` *i* (`secondsPerQuestion`, or sooner once every connected
player still in the game has answered) → `reveal` 3 s → next question … → `finished`.

**Scoring:** correct = `500 + round(500 × (1 − elapsedMs / (secondsPerQuestion × 1000)))`, clamped to 500–1000;
wrong or no answer = 0. `elapsedMs` is measured on the server from the question's `phaseStartedAt`. Rank: higher
score first, then lower total answer time (a missed question counts as the full time). Players equal on both
share a rank (1, 1, 3).

When a battle finishes, each participant's `finalScore`, `rank`, `correctCount`, `bestStreak`, `avgAnswerMs` and
answers are saved. A **quiz attempt** is also recorded for each participant (`score` = number correct,
`answersJson` = `{"source":"battle","battleId":...,"answers":[...]}`), so battles count toward quiz history.

### RTDB structure (written only by the server)

```text
/battles/{battleId}/meta
    code, hostId, deckTitle, deckQuestionCount, questionCount, secondsPerQuestion,
    status: "waiting" | "countdown" | "question" | "reveal" | "finished" | "cancelled",
    currentIndex, phaseStartedAt, phaseEndsAt          (server epoch ms)
/battles/{battleId}/players/{userId}
    name, initials, seat, isHost, score, correctCount, streak, answeredCurrent,
    lastCorrect, lastPoints, lastAnswerMs, fastestCorrect, rank, left,
    connected                                          (the only field clients write)
/battles/{battleId}/questions/{index}   { text, options, difficulty }   written when that question starts; never the answer
/battles/{battleId}/reveal/{index}      { correctAnswer }               written when that question ends
```

During a question, players only see that others have answered (`answeredCurrent`). Correctness, points and the
new scores and ranks are published together at `reveal`.

### Operational notes

- **One backend instance only.** Game timers run in memory (`ScheduledExecutorService`). A second instance
  couldn't advance another instance's games, so scaling out would need a shared scheduler or sticky routing.
- **Restarts end running games.** On startup, any `ACTIVE` battle is marked `CANCELLED` and its RTDB status
  is set to `cancelled`.
- **Cleanup:** lobbies not started within 30 minutes are cancelled. `/battles/{id}` is deleted from RTDB
  10 minutes after a battle finishes or is cancelled.
- A deck can't be deleted while one of its battles is waiting or running (409).
- Schema: `ddl-auto=update` adds the new columns. It can't change the existing `battles.status` check constraint,
  so on startup the app replaces that constraint with one that allows `CANCELLED`.

## Deploying to Render

The repo has a production `Dockerfile`. It builds with the Maven wrapper on JDK 21, then runs the jar on a JRE 21
image as a non-root user. `.dockerignore` keeps `target/`, `.env`, `*service-account*.json` and `.git` out of
the build context, so no secret can end up in the image.

1. Push the repo to GitHub. On [Render](https://render.com): **New → Web Service**, pick the repo, and choose
   **Language: Docker**. Render finds the `Dockerfile` in the root.
2. Under **Environment**, add the variables below.
3. Under **Advanced**, set **Health Check Path** to `/api/health`. That endpoint is public and doesn't touch the
   database, so it's cheap enough for health checks and keep-alive pings.
4. Deploy. Render sets `PORT` itself and the app listens on it (default `8080`). In the logs, look for
   `Started BackendApplication` and `Firebase initialised for Battle Mode (credentials from FIREBASE_CREDENTIALS_JSON, ...)`.

| Variable | Required | Value |
|----------|----------|-------|
| `DB_URL` | yes | Neon JDBC URL, e.g. `jdbc:postgresql://your-neon-host/your-db?sslmode=require` |
| `DB_USERNAME` | yes | Database user |
| `DB_PASSWORD` | yes | Database password |
| `JWT_SECRET` | yes | At least 32 bytes; generate a **new** one for production (`openssl rand -base64 48`). The app won't start without it |
| `FIREBASE_DATABASE_URL` | for battles | Realtime Database URL, e.g. `https://your-project-id-default-rtdb.europe-west1.firebasedatabase.app` |
| `FIREBASE_CREDENTIALS_JSON` | for battles | The service-account JSON file, base64-encoded (below) |

Don't set `PORT` (Render provides it), `FIREBASE_CREDENTIALS_PATH` (there's no key file in the image) or
`BATTLES_FAKE_RTDB`.

**Base64-encode the key file on Windows PowerShell** (run it in the folder that holds the key). This copies the
encoded key to the clipboard, so it's never printed to the screen. Paste it as the value of
`FIREBASE_CREDENTIALS_JSON`:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\firebase-service-account.json")) | Set-Clipboard
```

(macOS/Linux: `base64 -w0 firebase-service-account.json`; on macOS, `base64 -i firebase-service-account.json`.)
The value is never logged. If it isn't valid base64 or isn't a service-account key, the app still starts: it logs
which variable is wrong and battle endpoints return 503.

Production behaviour that's built in:

- `server.forward-headers-strategy=framework`: the app trusts Render's `X-Forwarded-For`, so the login/register
  rate limit counts each real client IP instead of Render's proxy.
- Error responses never include stack traces or exception messages. SQL logging is off.
- The Hikari pool has at most 5 connections, which suits a small instance and Neon's connection limits.
- The JVM sizes its heap to 75% of the container's memory and exits on `OutOfMemoryError`, so Render restarts it.
- The image build skips tests (`-DskipTests`). Run `./mvnw test` before you push.
- Run **one instance only** (see [Operational notes](#operational-notes)). On Render's free tier the service
  sleeps when idle. A sleeping or restarting service ends any running battles, and the first request after it
  wakes is slow. A keep-alive ping to `/api/health` avoids that.

To build and run the image locally:

```bash
docker build -t learn-backend .
docker run --rm -p 8080:8080 --env-file .env learn-backend
```

(With `--env-file`, use `FIREBASE_CREDENTIALS_JSON` rather than a path, because the key file isn't in the image.)

## Project structure

```text
src/main/java/com/learn/backend
├── battle      # Battle Mode engine, rules, scoring, RTDB writer (+ rtdb/ implementations)
├── config      # cross-cutting config (JPA converters, Firebase, OpenAPI, schema fix-ups)
├── controller  # REST controllers
├── dto         # request/response DTOs
├── entity      # JPA entities
├── enums       # shared enums (Level, Difficulty, BattleStatus)
├── exception   # custom exceptions + @RestControllerAdvice handler
├── repository  # Spring Data JPA repositories
├── security    # JWT service and filter, security config, login/register rate limit
└── service     # business logic
```
