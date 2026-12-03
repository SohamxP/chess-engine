# PlySense

PlySense is a chess improvement platform for playing against a custom Java engine, reviewing games, and practicing mistakes from your own games.

[Live demo](https://openfile-chess.onrender.com/) · [Demo walkthrough](docs/demo/README.md) · [Architecture](docs/architecture/README.md) · [Benchmarks](docs/release/v1.0.md)

## Features

- Play as White or Black against a Java chess opponent with three search depths, legal move highlighting, standard algebraic notation, undo, promotion and draw handling.
- Import and export standard PGN games, replay moves and review decisions with browser-local Stockfish.
- Identify recurring tactical mistakes across distinct saved games, then practice positions in Decision Lab with adaptive spaced recall.
- Store games and evaluations locally, with JSON backup and restore.

## Architecture

```text
React / TypeScript UI
    -> Spring Boot REST API -> custom Java chess engine
    -> Stockfish WASM Web Worker -> local evaluation cache
    -> IndexedDB game library + localStorage practice cards
```

The Java engine plays the game; Stockfish independently reviews it. Analysis is performed on the user's device without a hosted AI analysis API. The Docker image bundles the web app and API on one origin.

See [architecture and storage decisions](docs/architecture/README.md).

## Chess Engine

The custom Java engine generates legal moves and handles castling, en passant, promotion and draw rules. It uses negamax, alpha-beta pruning, iterative deepening, quiescence search and a history-aware transposition table. The search depth depends on the chosen difficulty.

Perft tests compare legal move counts against published reference positions. Search comparison tests check that the optimized algorithm agrees with the reference search.

## Performance

A depth-2 comparison in GitHub Actions used three fixed positions, two warmups and seven measured runs per position. Reusing legal move generation reduced median search latency by 24–29% while preserving selected moves, scores and search statistics.

| Position | Before | After |
| --- | ---: | ---: |
| Starting | 5.975 ms | 4.256 ms |
| Tactical | 6.301 ms | 4.765 ms |
| Pawn endgame | 0.376 ms | 0.282 ms |

These are preliminary measurements on shared CI hardware, not a claim about all devices, search depths or playing strength.

[Release measurements](docs/release/v1.0.md) · [Reproduce benchmark](docs/benchmarks/README.md)

## Tech Stack

Java 25, Spring Boot, React, TypeScript, Stockfish WASM, Web Workers, chess.js, IndexedDB, Maven, Docker and GitHub Actions.

## Run Locally

Requirements: JDK 25, Maven, Node.js 22 and npm.

Terminal 1 (repository root):

```bash
mvn spring-boot:run
```

Terminal 2:

```bash
cd web
npm install
npm run dev
```

Open http://localhost:5173. Vite proxies API requests to port 8080.

## REST API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/api/games` | Create a match |
| GET | `/api/games/{id}` | Read game state |
| POST | `/api/games/{id}/moves` | Submit a legal move |
| POST | `/api/games/{id}/ai` | Compute opponent move |
| POST | `/api/games/{id}/undo` | Undo a turn |
| POST | `/api/games/{id}/resign` | Resign |
| POST | `/api/games/{id}/offers/draw` | Offer draw |
| POST | `/api/games/{id}/claims` | Claim eligible draw |
| DELETE | `/api/games/{id}` | Discard session |

## Testing

```bash
mvn clean verify
cd web
npm install
npm test
npm run build
npx playwright install chromium
npm run test:e2e
```

JUnit checks chess rules and search results; Vitest checks client logic and persistence; Playwright covers game and review flows. CI also builds and smoke-tests the Docker image. See [browser tests](web/e2e/README.md) and [validation](docs/validation/README.md).

## Deployment

The root Dockerfile packages the React app and Java API together. Render configuration is in `render.yaml`.

```bash
docker build -t plysense .
docker run --rm -p 10000:10000 plysense
```

## Limitations

- Live Java game sessions are in memory and lost on server restart.
- The browser-local library holds up to 2,000 saved games; PGN previews are limited to 50 per batch. No account, multiplayer or cross-device sync.
- Browser data can be cleared; export backups when needed.
- Mistake detection is limited to three supported tactical categories. Spaced practice is rule-based and has not been shown to improve Elo.
- Stockfish reviews run locally and may take time, particularly on mobile devices.

