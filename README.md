# Krikbuzz Live

**[Open the live frontend demo](https://krikbuzz-delta.vercel.app/)** · Try a sample innings, rotate the 3D stadium and replay individual deliveries. The preview runs in your browser while the hosted API is pending. Shared live scores, accounts, chat, predictions and AI require the backend.

Krikbuzz Live is a mobile-friendly cricket match centre with a live scoreboard, interactive Three.js replays, over predictions, a leaderboard, fan chat and scorecard-based Q&A. Mumbai and Chennai play repeating five-over matches under the ID `demo`. The simulator produces a delivery every 2.5 seconds.

**Start here** · [Run the cluster](#two-server-deployment) · [API reference](#api-reference) · [AI setup](#ai-configuration) · [Tests](#verification-and-scale) · [Troubleshooting](#troubleshooting)

## Prerequisites

| Tool | Purpose |
| --- | --- |
| Git | Clone the repository |
| Node.js 20+ and npm | Bundle Vue 3 and Three.js with esbuild |
| JDK 17+ and Maven 3.9 | Run JUnit and package Spring Boot |
| Docker with Compose v2 | Run Java 21 containers, MongoDB 7, Redis 7 and Nginx |
| Python 3.10+ | Optional integration and WebSocket tests |

Start Docker Desktop or Docker Engine. From a terminal, run the following commands once.

```sh
git clone https://github.com/Ch3tanUppin/KrikBuzz.git
cd KrikBuzz
npm ci
npm run build
mvn package
```

Run all remaining commands from the repository root. The frontend build generates `src/main/resources/static/stadium.js`. Maven embeds it in `target/live-1.0.jar`, which the Dockerfile copies into the server image. Repeat both build steps after changing the client.

## Two-server deployment

The demo works without a provider key. To enable AI, copy `.env.example` to `.env` using `Copy-Item .env.example .env` in PowerShell or `cp .env.example .env` in a Unix shell. Skip this step if you already have a configuration file. Set `LLM_KEY` in the copy. Keep secrets out of the frontend and build context.

```sh
docker compose up -d --build
docker compose ps
curl http://127.0.0.1:8098/api/health
```

Wait until both Java services are healthy and the edge service is running. The health endpoint should return `{"status":"ok"}`.

1. Open [Krikbuzz Live](http://127.0.0.1:8098) and watch the score change.
2. Select **Sign in → Create account**. Use a display name, email and password of at least eight characters.
3. Choose a prediction before the next over begins. Open **Leaders** after the over to see points.
4. Open a second browser window to watch the same deliveries and chat. Turn the network off and back on to check replay.
5. Try **Ask the match** with “Who is the top scorer?” and expand the batting scorecard to check the answer.

### How the cluster works

```mermaid
flowchart LR
    Fan[Browser] --> Edge[Nginx]
    Edge -->|HTTP and WebSocket| Writer[Spring Boot writer]
    Edge -->|WebSocket| Reader[Spring Boot reader]
    Writer -->|Persist| DB[(MongoDB)]
    Writer -->|Publish| Redis[(Redis)]
    Redis -->|Notify| Reader
    Reader -->|Replay| DB
    Writer -->|Optional| AI[Groq]
```

Open [the cluster](http://127.0.0.1:8098). Nginx sends HTTP traffic to the writer and balances WebSockets across both instances. Only the writer simulates deliveries, enforces chat limits and accepts predictions. Redis publishes events to the reader, which reads ordered ball snapshots from MongoDB on notification and reconciles every 500 ms. Chat and recap history reload over HTTP on reconnect. The writer remains a single point of failure. Recreate the gateway after replacing application containers to refresh upstream addresses.

Select a delivery to replay it, drag to rotate, or cycle cameras. Flight paths illustrate recorded outcomes. The simulation has no measured trajectory data. Open the batting scorecard for individual runs. The latest completed innings appears at `GET /api/matches/demo/summary`. The model ranks candidate highlights by ID. Java renders three validated facts or a local fallback.

For a temporary HTTPS demo, run `docker run -d --name krikbuzz-public --network krikbuzz_default cloudflare/cloudflared:latest tunnel --no-autoupdate --protocol http2 --url http://edge:80` and read the URL with `docker logs krikbuzz-public`. Stop sharing with `docker stop krikbuzz-public`. The URL expires when the tunnel stops. Run `docker compose down` to stop the cluster while retaining its volume.

## Vercel frontend and hosted backend

The Vercel project serves the browser files. Leave `BACKEND_ORIGIN` unset for a standalone sample innings with interactive replays and a batting scorecard. For live mode, run the Java simulator on a separate persistent host with HTTPS, WebSocket upgrades and MongoDB.

1. Import this repository into Vercel from the root. Use the Other framework preset. The checked-in `vercel.json` builds the client and publishes only `dist/`.
2. On the backend host, build with `docker build -f Dockerfile.cloud -t krikbuzz .`. This image builds from source. Configure `MONGO_URI`, `FRONTEND_ORIGIN` (the exact production Vercel origin with no trailing slash) and optional `LLM_KEY` as server settings. A single instance needs no Redis. For two servers, follow the Compose setup above and pass the same frontend origin to both.
3. Set Vercel's `BACKEND_ORIGIN` to the public HTTPS origin of the API without a path. This value is visible to browsers. Keep all credentials on the backend. Redeploy after changing it.
4. Check the backend's `/api/health` endpoint, then open the production frontend and confirm the score changes. Preview URLs will need their own allowed origin. The same-origin browser console example below is for the local cluster.

## Single-server development

Use Java 17+, Maven 3.9 and Docker. Start MongoDB once, then use `docker start krikbuzz-mongo` on subsequent runs.

```sh
docker run -d --name krikbuzz-mongo -p 127.0.0.1:27018:27017 -v krikbuzz-data:/data/db mongo:7
java -jar target/live-1.0.jar --server.port=8097
```

Open [the match centre](http://127.0.0.1:8097). Sign up to predict and chat. The default port without the override is 8080. Set `PORT`, `MONGO_URI` and `MONGO_DB` to change defaults. Use a dedicated database per running server.

Set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12–72 ASCII characters) before first admin startup. Use a fresh email address. Remove the password from the environment after provisioning. Signup always creates fans. Bearer tokens expire after 24 hours. Browser sign-out clears the local token only.

### Configuration reference

Compose reads `.env` automatically. When starting Java directly, export the variables in the shell first. The standalone server does not load `.env` itself.

| Variable | Standalone default | Purpose |
| --- | --- | --- |
| `PORT` | `8080` | Spring HTTP and WebSocket port |
| `MONGO_URI` | `mongodb://127.0.0.1:27018` | MongoDB connection |
| `MONGO_DB` | `krikbuzz` | Database and Redis channel namespace |
| `REDIS_URL` | Unset | Redis pub/sub connection |
| `REPLICA` | `false` | Set only for the reader after the writer starts |
| `LLM_KEY` | Unset | Server-side provider credential |
| `LLM_MODEL` | `openai/gpt-oss-20b` | Model ID on the configured provider |
| `LLM_URL` | Groq chat completions | Full OpenAI-compatible endpoint |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | No password | Optional initial administrator |

## API reference

Use JSON request bodies and `Content-Type: application/json`. For authenticated routes, send `Authorization: Bearer <token>`. Both authentication endpoints return `token` and `user`.

| Method and path | Access | Request or response |
| --- | --- | --- |
| `GET /api/health` | Public | Service status |
| `POST /api/auth/signup` | Public | Send `email`, `password`, `name` |
| `POST /api/auth/login` | Public | Send `email`, `password` |
| `GET /api/matches` | Public | Match ID, current score and AI configuration flag |
| `GET /api/matches/demo/balls?since=42` | Public | Ordered deliveries with sequence greater than 42 |
| `POST /api/matches/demo/predictions` | Signed in | Send `innings`, `over`, `bucket` |
| `GET /api/matches/demo/leaderboard` | Public | Top 100 by cumulative points |
| `GET /api/matches/demo/chat` | Public | Latest 50 chat messages |
| `POST /api/matches/demo/chat` | Signed in | Send `text` up to 300 characters |
| `POST /api/matches/demo/ask` | Public | Send `question` up to 240 characters |
| `GET /api/matches/demo/summary` | Public | Last completed innings and three highlights |
| `POST /api/matches/demo/simulate` | Admin | Generate an additional delivery |

### Try the API

With the cluster running, paste this into the browser console on the match page. It checks the current score, asks a question and follows new deliveries. Call `socket.close()` to disconnect.

```js
const [match] = await fetch('/api/matches').then(r => r.json())
console.log(match.score)
const answer = await fetch('/api/matches/demo/ask', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ question: 'Who is the top scorer?' })
})
console.log(await answer.json())
const protocol = location.protocol === 'https:' ? 'wss' : 'ws'
const socket = new WebSocket(
  `${protocol}://${location.host}/ws?matchId=demo&since=${match.score.seq}`
)
socket.onmessage = ({ data }) => console.log(JSON.parse(data))
```

The socket emits `ball`, `commentary`, `chat`, `leaderboard` and `summary` events. Advance the replay cursor only for a successfully applied `ball`. A commentary patch updates a previously received sequence.

Prediction buckets are `0-5`, `6-10` and `11+`. An exact pick earns 10 points, an adjacent pick earns 3, and other picks earn zero. A duplicate or locked pick returns HTTP 409. Chat allows five attempts per ten seconds per account. Blocked messages return 422 and excess attempts return 429.

## AI configuration

Set `LLM_KEY` in the server environment to use Groq. Override `LLM_URL` (full chat completions URL) and `LLM_MODEL` for another compatible endpoint. When enabled, chat text, questions and delivery descriptions go to the configured provider. Without credentials or during provider failures, deterministic commentary, supported question patterns and a basic English abuse filter remain available. The filter alone is insufficient for public moderation.

The simulator publishes a factual line immediately. A background worker asks the model to rank verified lines for each new delivery outcome. It caches those choices for the process lifetime, inserts the actual batter and broadcasts a commentary patch keyed by sequence. This avoids 24 provider calls per minute. The model selects wording from a fixed vocabulary. For questions, the model returns an intent. Java computes the response from the latest persisted snapshot. Unknown intents receive a refusal. Try “Who is the top scorer?” or “What is the target?”

## Match semantics

- Read `GET /api/matches` for the current score. Sequence and innings increase across loops. Overs are one-based. A wide scores one and leaves the legal count unchanged.
- Submit the following over during the current one. During over five or at innings end, choose over one of the next innings. An early chase finish can leave an unplayed pick worth zero. The leaderboard accumulates across loops.
- Reconnect to `/ws?matchId=demo&since=42` with the last applied sequence. Registration captures a cutoff under the simulator lock. A per-socket queue streams MongoDB rows through that cutoff before new messages. HTTP recovery uses `/api/matches/demo/balls?since=42`.
- Offline reload uses the cached shell and saved score on localhost or HTTPS. Voice input requires browser speech recognition. Wicket notifications require permission and an open page.

## Verification and scale

Run `mvn test`. For integration tests use a disposable database and the local fallback mode. Install `python -m pip install requests websocket-client` and run `python tests/contract.py`. This creates a test fan, chat and prediction. Set `BASE` to override the local URL. Latency measurements require synchronized clocks.

At 100,000 fans, blocking socket writes, thread growth, outbound bandwidth and simultaneous database replays are likely bottlenecks. Move to nonblocking gateways, cache recent sequence ranges, add writer failover and aggregate leaderboard totals incrementally before scaling.

### Test commands

```sh
mvn test
python -m pip install requests websocket-client
python tests/cluster.py
```

The cluster test targets port 8098 and expects two upstream nodes. It verifies sequence continuity across 50 sockets and times three live deliveries per socket. For the separate API contract test, start the standalone server on port 8097 with a disposable database, then run `python tests/contract.py`. Avoid running the contract test against a shared demo because it writes test data.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Missing stadium | Run `npm ci`, `npm run build`, then `mvn package`. Rebuild the containers and check browser WebGL support. |
| Gateway unavailable | Run `docker compose ps` and `docker compose logs --tail 80 writer reader edge`. Restart the gateway with `docker compose restart edge` after replacing servers. |
| Port 8098 already used | Change the host port in `compose.yaml`, then set `BASE` to the new URL for tests. |
| AI falls back to local facts | Check provider quota, model availability and `LLM_KEY`. Apply changes with `docker compose up -d --force-recreate writer reader edge`. |
| Maven cannot replace the JAR on Windows | Stop the running standalone Java process with Ctrl+C before packaging again. |

## Contributing

See [AGENTS.md](AGENTS.md) for source locations and development conventions. Fork the repository, create a focused branch and submit a pull request describing the change and tests. Include screenshots for visible UI changes. Keep credentials, local databases and generated builds out of commits.
