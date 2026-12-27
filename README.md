# Krikbuzz Live
Run: `mvn spring-boot:run`, open http://localhost:8080. Test: `mvn test`.
Env: APP_SECRET, ADMIN_EMAIL, ADMIN_PASSWORD, LLM_KEY (optional: LLM_URL, LLM_MODEL). Without LLM_KEY, template commentary and keyword rules are used.
Storage is a file-based H2 database (`./data`); mount that folder when hosting.

Two instances: `APP_SECRET=change-me docker compose up --build`, then open ports 8080 and 8081. Only app1 runs the simulator.

## Walkthrough
- Missed balls: the client reconnects with its last seq. The server sends the backlog and subscribes it under the broadcast lock, so there is no gap or duplicate.
- No invented stats: the LLM only picks an intent; SQL produces every number. Commentary containing numbers is discarded.
- At 100k fans: the single node breaks first (sockets, memory, one broadcast loop). Next steps: Redis pub/sub across instances, cached score.

## Choices
Innings numbers keep increasing as the demo loops. "3 for the next one" means a neighbouring bucket.

## Not built
Push notifications, offline PWA.
