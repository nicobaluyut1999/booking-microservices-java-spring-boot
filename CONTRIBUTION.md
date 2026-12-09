# Contributing

Thank you for considering a contribution. This document describes how changes are proposed, reviewed and merged.

## Before you start

- For anything larger than a typo or an obvious bug fix, open an
  [issue](https://github.com/nicobaluyut1999/booking-microservices-java-spring-boot/issues) first so the approach can be
  agreed before you invest time.
- Security problems must not be reported in public issues; see
  [docs/operations/security.md](docs/operations/security.md#reporting-a-vulnerability).

## Development setup

You need JDK 21 and Docker. Build and run everything as described in
[docs/development/local-development.md](docs/development/local-development.md).

```bash
./mvnw -B verify    # compiles all modules and runs all tests; integration tests need Docker
```

## Making a change

1. Fork the repository and create a branch from `main` (`fix/booking-duplicate-check`, `feat/seat-release`, ...).
2. Keep the change focused. Follow the existing structure: one folder per feature, domain logic in aggregates and
   value objects, infrastructure in `buildingblocks`.
3. Add or update tests. A bug fix should come with a test that fails without the fix. Integration tests extend
   `TestBase`; see [docs/development/testing-strategy.md](docs/development/testing-strategy.md).
4. Schema changes go into a new Flyway migration (`V<n>__description.sql`); never edit a migration that has been
   released.
5. Update the documentation in `docs/` and the README when behavior, configuration or endpoints change.
6. Run `./mvnw -B verify` locally before opening the pull request.

## Pull requests

- Describe what changed and why, and link the issue.
- CI must pass: the build and all tests, the Docker Compose validation, and CodeQL.
- At least one review from a code owner (see [`.github/CODEOWNERS`](.github/CODEOWNERS)) is required.

## Commit messages

The repository follows [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/). Pull request titles use
the same format, because the release drafter groups changes by type:

| Prefix | Use for |
|---|---|
| `feat:` | A new feature |
| `fix:` | A bug fix |
| `docs:` | Documentation only |
| `test:` | Tests only |
| `refactor:` | Code change that neither fixes a bug nor adds a feature |
| `perf:` | Performance improvement |
| `build:` / `ci:` | Build system, dependencies, CI configuration |
| `chore:` | Maintenance that does not fit the above |

Example: `fix(booking): reject a second active booking for the same passenger and flight`.

## Releases

Release notes are drafted automatically from merged pull requests by
[Release Drafter](https://github.com/release-drafter/release-drafter). A maintainer reviews and publishes the draft as
a GitHub release. No packages are published to a registry.

## Code of conduct

Be respectful and constructive in issues, reviews and discussions.

## Resources

- [How to Contribute to Open Source](https://opensource.guide/how-to-contribute/)
- [About pull requests](https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/proposing-changes-to-your-work-with-pull-requests/about-pull-requests)
