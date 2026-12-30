# `bom-wire-contract`

Pure Java 21 library (`0.1.0-SNAPSHOT`) defining the canonical interplanetary wire envelope v1 and Ed25519 cryptography shared by `bom-mars-core` and `bom-earth-correspondent`.

## Design Constraints

- **Zero framework dependencies:** depends solely on `jackson-databind` and `jackson-datatype-jsr310` (no Spring, JDBC, or web starters).
- **Fail-closed signature verification:** `WireEnvelopeVerifier` checks envelope integrity, `payloadSha256`, key status/window, and Ed25519 signature validity.

## Packages

- `com.bankofmars.wire.envelope` — `WireEnvelope`, `WireEnvelopeCodec`, `CanonicalJson`, `Planet`, `WireMessageKind`
- `com.bankofmars.wire.crypto` — `Ed25519KeyCodec`, `Ed25519Signer`, `KeyRing`, `KeyStatus`, `SigningKeyRecord`, `VerificationResult`, `WireEnvelopeVerifier`

## Tests

Includes JUnit 5 unit tests and jqwik property-based tests (`WireSecurityPropertiesTest`):

```bash
mvn -f backend/pom.xml -pl bom-wire-contract test -B
```
