# Testing and Validation

| Layer | Coverage |
| --- | --- |
| Java / JUnit | Published perft counts, legal moves and search equivalence |
| React / Vitest | Archive, practice cards, pattern rules and storage validation |
| Playwright | Real API gameplay, review, imported games, practice navigation, recovery and persistence |
| Docker / HTTP | Built assets, API startup and health check |

A controlled two-game fixture injects known evaluations to exercise cross-game mistake classification. Those values are test doubles, not measured Stockfish results. Separate browser tests exercise the real worker.

```bash
mvn clean verify
cd web
npm install
npm test
npm run build
npx playwright install chromium
npm run test:e2e
```

The library holds up to 2,000 saved games. Only supported tactical patterns are classified; incomplete analysis does not establish an absence of mistakes. Practice results do not establish an Elo gain.

See [browser test setup](../../web/e2e/README.md) and [benchmark methodology](../benchmarks/README.md).
