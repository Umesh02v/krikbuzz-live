# Krikbuzz Live

A live cricket score dashboard with ball-by-ball updates, innings summaries, fan chat, and match Q&A.

## Dashboard Preview

<img width="1917" height="1001" alt="Screenshot 2026-12-27 150542" src="https://github.com/user-attachments/assets/3078531d-7037-40a1-8483-727180d197fa" />


## Run locally

`mvn spring-boot:run`, then open http://localhost:8080.

Run tests with `mvn test`.

## Configuration

Environment variables: `APP_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, and `LLM_KEY` (optional: `LLM_URL`, `LLM_MODEL`). Without `LLM_KEY`, template commentary and keyword rules are used.

Storage is a file-based H2 database (`./data`); mount that folder when hosting.

## Run two instances

`APP_SECRET=change-me docker compose up --build`, then open ports 8080 and 8081. Only app1 runs the simulator.

## Walkthrough

- Missed balls: the client reconnects with its last sequence number. The server sends the backlog and subscribes it under the broadcast lock, avoiding gaps and duplicates.
- No invented stats: the LLM only picks an intent; SQL produces every number. Commentary containing numbers is discarded.
- At 100k fans: a single node becomes the bottleneck (sockets, memory, and one broadcast loop). Next steps: Redis pub/sub across instances and cached scores.

## Current limitations

Push notifications and offline PWA support are not implemented.
