# WealthLens agent guide

This is an index, not another ruleset. Follow the linked sources; do not copy their commands, limits, or conventions into this file.

## Always read

- [`CLAUDE.md`](CLAUDE.md) — engineering standards, architecture, domain invariants, and the main command reference.
- [`.claude/hooks/pre-commit-gate.sh`](.claude/hooks/pre-commit-gate.sh) — executable commit gate.

## Find the owning source

- **Current work and item process:** [`docs/taxplanning-build/CHECKPOINT.md`](docs/taxplanning-build/CHECKPOINT.md), [`00-START-HERE.md`](docs/taxplanning-build/00-START-HERE.md), [`BACKLOG.md`](docs/taxplanning-build/BACKLOG.md), and [`DECISIONS.md`](docs/taxplanning-build/DECISIONS.md).
- **Build, test tiers, coverage, and CI:** [`pom.xml`](pom.xml) and [`.github/workflows/cicd.yaml`](.github/workflows/cicd.yaml).
- **Test execution and integration fixtures:** [`junit-platform.properties`](src/test/resources/junit-platform.properties) and [`AbstractIntegrationTest.java`](src/test/java/com/thiru/wealthlens/integration/AbstractIntegrationTest.java).
- **Current module behavior:** [`docs/README.md`](docs/README.md), then the relevant `docs/modules/<module>.md`; verify behavior against the code.
- **Module boundaries and architectural checks:** the module's `package-info.java`, [`WealthLensModulithTest.java`](src/test/java/com/thiru/wealthlens/WealthLensModulithTest.java), and [`ArchitectureTest.java`](src/test/java/com/thiru/wealthlens/architecture/ArchitectureTest.java).
- **Configuration, schemas, and deploy actions:** `src/main/resources/application*.yaml`, `src/main/resources/db/migration/`, and [`post-deployment-runbook.md`](docs/taxplanning-build/post-deployment-runbook.md).
- **API contracts:** the relevant controller and the contract tests under `src/test/java/com/thiru/wealthlens/architecture/` and `src/test/java/com/thiru/wealthlens/integration/`; [`api-collection/`](api-collection/) is a submodule.
- **Rule packs, Gazette work, deployments, and YouTrack:** [`docs/taxplanning-build/tools/`](docs/taxplanning-build/tools/) and [`docs/taxplanning-build/sources/`](docs/taxplanning-build/sources/).
