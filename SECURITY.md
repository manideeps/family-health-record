# Security policy

This app stores family health records, so security reports are very welcome.

## Reporting a vulnerability

Please **do not open a public issue** for a security problem. Report it privately instead:

1. Open the repository's **Security** tab.
2. Choose **Report a vulnerability** and describe the problem.

Please include:

- what an attacker could do, and what they need first (physical access to an unlocked phone, a malicious app on the same phone, network position, and so on);
- the steps to reproduce it, and the app version or commit you tested;
- the Android version and device or emulator.

**Never include real health information** in a report, a screenshot or a sample file. Use the built-in Sample preview or made-up data.

This is a personal open-source project maintained in spare time. I aim to acknowledge a report within a week and will keep you informed while it is being fixed. Please give a reasonable time for a fix before disclosing publicly. I'm happy to credit you in the fix unless you prefer to stay anonymous.

## Supported versions

There are no releases yet. Only the latest commit on `main` gets fixes.

## Scope

In scope, for example:

- reading the encrypted database, attachments or stored API keys without the device's protections;
- weaknesses in the encrypted sync bundles and Drive sync files (Argon2id key derivation, AES-256-GCM);
- health data reaching logs, crash output, Android backups, notifications on the lock screen, or other apps;
- the app sending data anywhere other than the services the user configured (Anthropic, Google AI Studio, Google Drive).

Out of scope:

- problems that need a rooted or already-compromised device;
- the security of the third-party services themselves, or of the user's own Google Cloud or API-key setup;
- missing hardening that has no demonstrated impact.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the security design and its invariants.
