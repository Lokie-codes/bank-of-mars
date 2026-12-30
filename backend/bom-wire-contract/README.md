# `bom-wire-contract`

Pure Java 21 library (`0.1.0-SNAPSHOT`) defining the canonical interplanetary wire protocol (`WireEnvelope` v1) and Ed25519 signing/verification primitives shared by `bom-mars-core` and `bom-earth-correspondent`.

## Design Invariants

- **Zero framework or DB dependencies:** Only `jackson-databind` and `jackson-datatype-jsr310` at runtime.
- **Deterministic canonicalization:** `CanonicalJson` produces stable byte representations so SHA-256 digests and signatures match identically across JVM instances.
- **Fail-closed verification:** `WireEnvelopeVerifier` rejects unknown keys, expired/revoked key windows, `payloadSha256` mismatches, and invalid Ed25519 signatures.

## Packages

| Package | Key Types |
| --- | --- |
| `com.bankofmars.wire.envelope` | `WireEnvelope`, `WireEnvelopeCodec`, `CanonicalJson`, `Planet`, `WireMessageKind` |
| `com.bankofmars.wire.crypto` | `Ed25519KeyCodec`, `Ed25519Signer`, `KeyRing`, `KeyStatus`, `SigningKeyRecord`, `VerificationResult`, `WireEnvelopeVerifier` |

## Tests

Runs JUnit 5 unit tests and `jqwik` property-based tests (`WireSecurityPropertiesTest` verifies tampering invalidates both digest and signature):

```bash
mvn -f backend/pom.xml -pl bom-wire-contract test -B
```
