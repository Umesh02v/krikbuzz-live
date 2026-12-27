# Krikbuzz Live

A real-time cricket match centre built with Java 17, Spring Boot, WebSockets, JDBC, H2/PostgreSQL, and Redis pub/sub.

![Krikbuzz Live dashboard](assets/krikbuzz-dashboard.jpg)

## Run locally

```bash
mvn spring-boot:run
``

Open [http://localhost:8080](http://localhost:8080). Run tests with `mvn test`.

The demo match has the fixed id `demo`. The simulator emits a delivery every 2.5 seconds and continues into the next innings after an innings ends.

## Features

- Fan signup/login with BCrypt password hashes, signed bearer tokens, and server-enforced fan/admin roles.
- Persistent, sequenced ball-by-ball delivery records and a live scorecard (runs, wickets, legal-ball overs, and run rate).
- WebSocket endpoint `/ws?matchId=demo&since=<seq>`; reconnect replays stored deliveries after the supplied sequence before joining live fan-out.
- Over predictions with one call per fan/innings/over, locking at over start, and 10/3/0 scoring.
- Per-match fan chat, five-message-per-ten-second rate limiting, and moderation that rejects abusive messages with HTTP 422.
- Asynchronous ball commentary and innings summaries. The LLM is given ball outcome data for commentary; match statistics and Q&A answers are calculated from SQL records.
- Ask the match, leaderboard, chat history, and responsive mobile-first dashboard. Browser speech input is available where supported.

## API contract

- `GET /api/health`
- `POST /api/auth/signup` with `{email,password,name}`
- `POST /api/auth/login` with `{email,password}`
- `GET /api/matches`
- `GET /api/matches/demo/balls?since=<seq>`
- WebSocket `/ws?matchId=demo&since=<seq>`
- `POST /api/matches/demo/predictions` with `{innings,over,bucket}`; bucket is `0-5`, `6-10`, or `11+`
- `GET /api/matches/demo/leaderboard`
- `GET /api/matches/demo/chat` and `POST /api/matches/demo/chat` with `{text}`
- `POST /api/matches/demo/ask` with `{question}`
- Admin-only `POST /api/matches/demo/simulate`

Authenticated requests use `Authorization: Bearer <token>`.

## Configuration

Set `APP_SECRET` to a long random secret in any persistent deployment. Optional admin provisioning uses `ADMIN_EMAIL` and `ADMIN_PASSWORD`. Set `LLM_KEY`; optional `LLM_URL` and `LLM_MODEL` configure an OpenAI-compatible provider. Without an LLM key, deterministic template commentary and keyword-based Q&A fallbacks are used.

By default, local development uses a file-backed H2 database at `./data`.

## Two-instance deployment

Set `APP_SECRET` and optionally `LLM_KEY`, then run:

```bash
docker compose up --build
```

The compose stack uses PostgreSQL and Redis. App instances are exposed on ports 8080 and 8081; only app1 runs the simulator. Redis pub/sub distributes events and Redis-backed rate limiting is used when enabled.

## Engineering notes

- **Reconnect safety:** each delivery has a monotonically increasing `seq`. The server serializes WebSocket registration and event fan-out, queues the backlog first, and tracks each client's last sequence to skip duplicates and repair gaps from persisted balls.
- **Grounded answers:** the LLM selects an answer intent only. SQL supplies all scores, wickets, boundaries, extras, and player totals; unsupported questions receive a refusal.
- **Load considerations:** one JVM eventually becomes limited by socket count, heap, outbound queues, and broadcast throughput. Redis pub/sub helps distribute events, but a 100k-fan deployment needs load testing, horizontally scaled stateless API nodes, bounded per-client backpressure, connection management, and likely a dedicated streaming layer.

## Tests and CI

Run `mvn test`. GitHub Actions runs the Maven test suite on pushes and pull requests to `main`.

## Not implemented yet

Push notifications and an offline PWA are not currently included. The demo simulator is synthetic data, not a live cricket data provider.
