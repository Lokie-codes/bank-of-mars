# ADR-010: Privacy, GDPR Art. 17(3)(b), Compliance & OST Jurisdiction

- **Status:** Accepted
- **Date:** 2026-12-24

## Context
Baseline docs claimed "PII lives only in profile tables" while storing names, notes, and external account refs inside immutable `ledger_entries.memo`, `transfers.note`, `audit_log` JSONB, `outbox_events`, and `idempotency_keys`. They also claimed GDPR-style erasure without citing statutory AML retention overrides, ignored the 1967 Outer Space Treaty, ignored terrestrial licensing, and had zero sanctions re-screening after a 14-sol blackout.

## Decision
1. **Strict PII Boundary + Crypto-Shredding:**
   - Immutable tables (`ledger_entries`, `transfers`, `outbox_events`, `audit_log`, `idempotency_keys`, `earth_settlements`) **MUST NOT store plaintext PII** (allowlisted fields + opaque UUIDs/tokens only).
   - Customer free-text notes live in separate **`transfer_notes`** (`note_enc BYTEA`, nullable on erasure).
   - KYC identity attributes live exclusively in **`kyc_profiles`** encrypted with KMS envelope encryption / per-user DEK (`dek_key_id`); dedupe uses keyed HMAC blind index (`doc_blind_index`).
2. **GDPR Erasure vs. Financial Retention (`Art. 17(3)(b)`):**
   - Non-essential data (`transfer_notes`, marketing/contact preferences) erased promptly on request.
   - AML/KYC/tax/ledger records are **legally retained** under **GDPR Art. 17(3)(b)** (`retention_until = account_closure + 7 years`), restricted from processing, and crypto-shredded once `retention_until` expires.
   - Cross-planet transfers of EU/UK personal data are anchored conceptually under **GDPR Chapter V** Standard Contractual Clauses (since Mars habitats are not adequacy-listed jurisdictions).
3. **Outer Space Treaty (1967) & Terrestrial Anchor Model:**
   - **Art. II** forbids national sovereignty on Mars — there is no sovereign "Martian bank charter."
   - **Art. VI** requires state authorization and continuing supervision of private space actors.
   - **Art. VIII** assigns jurisdiction over each launched habitat module to its **State of Registry** (Gale and Hellas modules could fall under *different* terrestrial laws!).
   - *Therefore:* Bank of Mars operates legally via a **terrestrial anchor entity** (e.g., UK FCA EMI / US FinCEN MSB + MTL or EU MiCA EMT model, holding segregated trust/SPV reserves on Earth), with contracts governing colony-side redemption and disputes. *(In v1 this is modeled conceptually — real-world deployment requires full licensing & legal opinion.)*
4. **Sanctions & Travel Rule — Conjunction-Safe:**
   - **Creation screening (`CREATION`)** runs on both planets as appropriate; **T+0 pre-drain re-screening (`T0_PRE_DRAIN_RESCREEN`)** runs automatically before *any* queued transfer departs after a solar conjunction moratorium! Anyone sanctioned during the 14-sol blackout is held in `aml_alerts` before funds move.
   - **Stale Mars-side list rule:** during moratorium, Mars continues local low-value M2M transfers within risk-tier caps using the last synced list; outbound/high-value alerts require post-moratorium review or Mars-local compliance officer sign-off.
   - Wire metadata reserves fields for **FATF Recommendation 16 (Travel Rule)** originator/beneficiary compliance at the Earth correspondent adapter (encrypted out-of-band, never in the public ledger).
5. **Account Security & Anti-Enumeration:**
   - `POST /auth/register` returns uniform `202 Accepted` (no `409` email-exists oracle).
   - Login tracks `failed_login_count` / `locked_until` (`423 Locked`).
   - Rate limiting fails **closed** (`503`) on auth/money endpoints if Redis drops (or falls back to bounded in-memory limiter with tightened caps — never silently open!).

## Alternatives Considered
- **Delete rows from `ledger_entries` on erasure:** Rejected — destroys double-entry integrity and violates AML law.
- **Skip T+0 re-screening post-blackout:** Rejected — creates a 14-day sanctions evasion window.

## Consequences
- Reconciles GDPR, AML retention, and immutable ledgers cleanly by schema design.
- Clearly states regulatory reality without pretending Mars is a legal vacuum.
