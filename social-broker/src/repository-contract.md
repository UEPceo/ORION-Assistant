# Durable repository contract

The broker deliberately accepts a repository port instead of silently using process memory.
A production adapter must implement the methods used by `SocialOAuthBroker` with durable,
transactional storage:

- `createTransaction` and atomic `consumeTransaction` (single-use state).
- `saveAccount`, owner-scoped `getAccount`, `listAccounts`, and `deleteAccount`.
- `createAppCode` and atomic `consumeAppCode` (single-use, 60-second handoff).
- `createSession`, `getSession`, and `revokeSession`.
- `saveApproval`, `consumeApproval`, `saveReceipt`, and `getReceipt` for the publish gate.

The included `MemoryBrokerRepository` is test-only. It is not safe for a serverless or
multi-instance deployment and must never be used in production.

Account tokens are encrypted with AES-256-GCM before being passed to the repository.
The encryption key must be a dedicated 32-byte key from the hosting secret manager, not
an app secret or a user-supplied password. Rotate keys with a versioned keyring and rewrap
stored token envelopes during a controlled migration.
