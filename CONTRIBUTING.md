# Contributing

Thanks for your interest in Family Health Record. Bug reports, fixes, translations and ideas are all welcome.

## Before you start

- **For anything bigger than a small fix, open an issue first** so we can agree on the approach before you spend time on it.
- Security problems go through private reporting, not issues: see [SECURITY.md](SECURITY.md).
- This app handles health data, so changes are reviewed with privacy and safety first, features second.

## Never commit real health data or secrets

This is the one hard rule. Do not put any of these in code, tests, issues, pull requests or screenshots:

- real medical records, prescriptions, lab reports or photos of them, even of yourself;
- API keys, OAuth client secrets, keystores, family passphrases or access tokens;
- real names, dates of birth or contact details.

For development and screenshots use **Settings → Sample preview** (a fictional family in temporary memory) or clearly made-up data. A sample document should say "SAMPLE" on it.

## Set up

Follow [Getting started](README.md#getting-started) in the README. Optional integrations (AI reading, Google Drive) need your own keys and Google Cloud project; see [docs/SETUP.md](docs/SETUP.md). You don't need them for most changes.

## Make your change

- **Read the design docs first.**
  - [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) lists the safety invariants, for example: an AI extraction is only a draft, and nothing becomes a record without the user's confirmation.
  - UI follows [docs/DESIGN-V3.md](docs/DESIGN-V3.md), whose design tokens and components are fixed.
- **Medical reference data needs a source.** Growth tables, vaccine schedules and catalog entries must cite an authoritative source; see [docs/REFERENCE-DATA.md](docs/REFERENCE-DATA.md). The app must not present invented or unverified clinical rules as fact.
- **Keep pull requests small and focused**, one topic each. Match the existing Kotlin style (`kotlin.code.style=official`).
- **Add or update tests** for behaviour you change.

## Test

```sh
./gradlew :app:testDebugUnitTest
```

CI runs the debug build and these unit tests on every pull request. If you change UI flows, also run the instrumented tests:

```sh
./gradlew :app:connectedDebugAndroidTest
```

Run instrumented tests **on an emulator, never on a phone that holds real data**: they install test builds and create test records.

## Open a pull request

Fill in the pull request template. Mention anything you could not test, such as Google Drive sync, which needs a real Google account.

## Licence

By contributing, you agree that your contribution is licensed under the [Apache License 2.0](LICENSE), the same as the project.
