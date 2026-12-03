# PlySense Architecture

```mermaid
flowchart LR
    UI[React / TypeScript] --> API[Spring Boot REST]
    API --> Engine[Java chess engine]
    API --> Sessions[In-memory matches]
    UI --> Worker[Stockfish Web Worker]
    Worker --> Cache[IndexedDB analysis cache]
    UI --> Games[IndexedDB game library]
    Games --> Training[Decision Lab]
    Cache --> Training
    Training --> Cards[localStorage practice cards]
```

## Engine and review

Java owns live game rules, move generation and the computer opponent. Stockfish is a separate browser-local reviewer. The engine uses iterative deepening, negamax, alpha-beta pruning, quiescence search and history-aware transposition caching. [Benchmark methodology](../benchmarks/README.md) explains how legal-move reuse is compared against the original search.

## Browser persistence

Saved games and versioned analysis results use IndexedDB; practice cards use localStorage. Existing legacy saved games are migrated without deleting the old source. The library holds up to 2,000 games; PGN previews are capped at 50 per batch.

JSON backups include saved games, practice cards and durable cached evaluations. Restore validates the file and adds records without overwriting existing IDs. Writes across separate browser stores are not atomic; partial imports can be reported and retried. See [storage details](../storage/README.md).

## Design decisions

- Local analysis avoids server-side compute and keeps games on the user's device, at the cost of device-dependent performance and no automatic sync.
- Mistake detection uses legal-board evidence and verified engine evaluations rather than treating every score drop as a known tactical cause.
- Rule-based practice scheduling uses recurring patterns and past attempts; it is not a trained model or evidence of improved chess skill.
- In-memory live sessions keep deployment simple but cannot survive a server restart.

[Validation and tests](../validation/README.md) · [Release measurements](../release/v1.0.md)
