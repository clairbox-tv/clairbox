# Code signing policy

**Status: application to SignPath Foundation in preparation.** Until it is approved, the release files are not
code-signed; their SHA-256 is published in `SHA256SUMS.txt` with each release.

Once approved: free code signing provided by [SignPath.io](https://about.signpath.io), certificate by
[SignPath Foundation](https://signpath.org).

## What is signed

- The Windows desktop app `Clairbox-v<version>-win-x64.exe` and the Windows command line `clairbox.exe`, built by the
  GitHub Actions workflow `.github/workflows/release.yml` of this repository from a version tag.
- Nothing is signed outside that workflow: no file built on a personal computer is ever sent for signing.
- Third-party programs are never signed with this certificate, and never shipped: Clairbox downloads Google's `adb`
  from Google's own repository and checks it, and installs apps from the box's store or from their publisher.

## Team roles

| Role | Members |
|---|---|
| Committers and reviewers | [dertione](https://github.com/dertione) |
| Approvers (approve each signing request) | [dertione](https://github.com/dertione) |

Every member uses multi-factor authentication on GitHub and on SignPath. Every change reaches `main` through a pull
request that runs the tests on Windows, macOS and Linux.

## Privacy

Clairbox does not transfer any information to other networked systems unless the user asks for it:

- it downloads Google's platform tools (`adb`) from `dl.google.com`, and the apps the user chooses from their
  publisher or from the box's store;
- it talks to the TV box the user chose, on the local network;
- it has no telemetry, no account, no analytics and no advertising.

The undo journal and the settings stay on the user's computer.
