## Summary
<!-- Briefly describe what changed and why. -->

## Type of Change
- [ ] Feature
- [ ] Bug fix
- [ ] Refactor / chore
- [ ] Documentation / ADR

## Verification
<!-- List commands run and key outcomes. -->
- [ ] `npm run typecheck && npm run lint && npm run test && npm run build` (if touching `frontend/`)
- [ ] `mvn -f backend/pom.xml test -B` (if touching `backend/`)
- [ ] Spectral lint passed (if touching `docs/api/openapi.yaml`)
- [ ] No secrets, `.env` files, or generated artifacts committed
