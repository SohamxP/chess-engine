# Local Game Storage

See [architecture](../architecture/README.md#browser-persistence) for the storage overview.

- IndexedDB holds up to 2,000 game snapshots. Legacy localStorage saves are migrated non-destructively; existing IndexedDB IDs take precedence.
- Import and save operations use serialized transactions. Full or unavailable storage produces an error instead of evicting games.
- JSON backups include games, practice cards and durable cached evaluations. Restore validates the file first, is additive and does not overwrite existing IDs.
- Games restore in one transaction; cards and evaluations are separate stores, so cross-store restore is not atomic. A reported partial restore can be retried.
- Backup limits: 50 MiB, 2,000 games, 180 cards and up to 2,400 cached evaluations.

Browser tests in `web/e2e/library.e2e.ts` cover legacy migration, deleted records, pagination, additive restore and rejecting corrupt backups. No cloud sync is provided.
