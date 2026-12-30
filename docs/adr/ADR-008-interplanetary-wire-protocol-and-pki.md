# ADR-008: Mars↔Earth Wire Envelope, Ed25519 & Dual-Key Rotation

- **Status:** Accepted
- **Date:** 2026-12-24

## Context
Baseline docs used **symmetric HMAC** for interplanetary settlement messages (`BRAINSTORM.md:221`), gave no wire schema, no key management/rotation plan across a 14-sol blackout, and no transport security standard. Symmetric HMAC fails **non-repudiation** and means compromising either endpoint lets an attacker forge settlements arbitrarily.

## Decision
1. **Canonical Wire Envelope (`v1`):**
   ```json
   {
     "envelopeVersion": 1,
     "originPlanet": "MARS",
     "messageSeq": 10482,
     "earthRef": "bom-m2e-...",
     "kind": "MARS_TO_EARTH_PAYMENT",
     "priority": 30,
     "departedAtUtc": "2026-12-24T17:15:00Z",
     "distanceKm": 146460000,
     "modelledOwltMs": 488540,
     "amountMinor": 15000,
     "currency": "UNI",
     "settlementCurrency": "USD",
     "fxRate": "1.00000000",
     "toEarthAccountRef": "tok_ext_...",
     "payloadSha256": "...",
     "keyId": "mars-ed25519-2026-q4",
     "signatureB64": "..."
   }
   ```
   *(Raw PII and free-text notes are NOT embedded in the canonical clearing envelope; external correspondent mappings align conceptually with **ISO 20022** `pacs.008` / `pacs.002` / `camt.053`.)*
2. **Asymmetric Signing = Ed25519 (no symmetric HMAC for interbank legs).**
   - Private keys live in KMS/HSM (never in DB or source); public keys are registered in `signing_keys`.
   - Provides cryptographic non-repudiation: Earth correspondent cannot forge Mars payment instructions, and vice versa.
3. **Dual-Key Overlap for 14-Sol Conjunction Rotation:**
   - Rotate keys every 90 days (never scheduled inside `[moratorium_start - 7d, moratorium_end + 7d]`).
   - Old key remains `VERIFY_ONLY` for **`verify_until >= rotation_at + 21 days`** (covers 14-sol moratorium + drain + retries) so messages signed pre-blackout verify cleanly post-blackout.
4. **Deduplication & Out-of-Order Handling:**
   - Receiver enforces `UNIQUE (origin_planet, message_seq)` and `UNIQUE (earth_ref)`.
   - Duplicate `earth_ref` + matching `payload_sha256` → idempotent re-send of original signed ACK.
   - Duplicate `earth_ref` + mismatched `payload_sha256` → reject + alert Sev-1 security event.
   - Sequence gaps do **not** block individual unrelated transfers; missing seq numbers trigger an automated gap-repair pull / recon alert after `2× OWLT + grace`.
5. **Transport Security:**
   - Earth terrestrial legs: **TLS 1.3 + mTLS**.
   - Conceptual deep-space link layer: **CCSDS SDLS / DTN Bundle Protocol Security (`BPSec`)** over store-and-forward relays (simulated in v1 via in-process light-time delay channel).
6. **Causality Rule:** Sender **never** displays `EARTH_RECEIVED` / `MARS_RECEIVED` until the signed return ACK physically arrives after round-trip light time. No faster-than-light notifications.

## Alternatives Considered
- **Symmetric HMAC-SHA256:** Rejected — no non-repudiation; single-host compromise breaks both planets.
- **Unsequenced REST webhooks without signing:** Rejected — vulnerable to replay, reordering, and silent loss.

## Consequences
- Cryptographically auditable bilateral settlement; safe key rotation even across solar conjunction.
- Requires small `signing_keys` lifecycle job and strict canonical JSON serialization before signing.
