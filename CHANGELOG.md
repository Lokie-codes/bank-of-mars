# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and history below is derived directly from Git commits. No tagged Git releases have been published yet.

## [Unreleased]

### Added
- `.dockerignore`, `.github/dependabot.yml`, `.github/CODEOWNERS`, `.github/workflows/security.yml`, `SECURITY.md`, `CODE_OF_CONDUCT.md`, and `CHANGELOG.md`.
- POSIX bash load-harness runners (`backend/bom-load-harness/run-stress-bench.sh` and `backend/bom-load-harness/run-load-suite.sh`).
- Backend CI Docker build verification job for `mars-core.Dockerfile` and `earth-correspondent.Dockerfile`, plus SHA-pinned GitHub Actions across workflows.
- Frontend CI OpenAPI contract drift check, `VITE_DEMO_MODE=true` build smoke check, and non-blocking production dependency audit step.

### Changed
- Hardened `backend/infra/docker-compose.yml` (and load/chaos overlays) for local-dev safety: explicit local-dev notice, loopback-only `127.0.0.1:` port bindings, and `mem_limit` caps.
- Excluded `StressBenchmarkHarnessIT` from PR/push verification in `backend-ci.yml`, removed the placeholder `schemathesis-fuzz` job, and aligned the manual k6 job with `backend/bom-load-harness/k6/intense-smoke.js` on port `18080`.
- Updated `.gitignore` to ignore `**/.jqwik-database` and local AI tooling directories, and removed tracked `.jqwik-database` files from Git.
- Updated `backend/bom-load-harness/` default Mars Core URLs to port `18080` and documented POSIX `.sh` runners alongside PowerShell `.ps1` scripts.

## Repository History (Untagged Commits)

### 2026-12-30
- **Public-release polish (`84a57b1`)**: Added Frontend CI workflow, `CONTRIBUTING.md`, GitHub issue/PR templates, README badges, Tempo fix, and updated Prometheus screenshots.
- **Live demo & documentation (`5846478`)**: Added live demo mode, Grafana/Prometheus/portal screenshots, Vercel deployment link, and updated `.gitignore`.
- **Frontend portal & v2.2 sync (`5a46c95`)**: Added React frontend portal (`frontend/`), synced v2.2 backend/docs, and refactored READMEs.

### 2026-12-26
- **Backend v1 & infrastructure (`90e7c34`)**: Implemented modular monolith (`bom-mars-core`), `bom-earth-correspondent`, `bom-wire-contract`, Docker Compose observability stack, automated tests, and k6 load suite.

### 2026-12-25
- **Showcase SPA (`5a2e21c`)**: Built Slate monograph showcase SPA, domain core, and design system (`web/`).
- **Architecture consolidation (`443ee67`)**: Consolidated v2.0 architecture, ADRs (`ADR-001`–`ADR-012`), database schemas, OpenAPI contract, `.gitignore`, and `LICENSE`.

### 2026-12-24
- **Initial design & brainstorm (`00570a6`, `02b7212`, `82f0e91`)**: Initialized repository with currency/time brainstorms, product design, branding logo, early OpenAPI spec, and SQL schema drafts.
