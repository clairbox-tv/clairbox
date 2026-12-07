# Release

This covers the desktop app. The Android phone app (Google Play edition) has its own process: [ANDROID_RELEASE.md](ANDROID_RELEASE.md).

1. Set `<Version>` in `Directory.Build.props` through a pull request and merge it.
2. If the catalog changed, it must be signed again before the release (`docs/CATALOG_SIGNING.md`); the tests fail
   otherwise.
3. Tag the merge commit: `git tag -a v<version> -m "Clairbox <version>" && git push origin v<version>`.
4. The **Release** workflow tests, publishes the desktop app and the command line for Windows, macOS (Apple silicon and
   Intel) and Linux, writes `SHA256SUMS.txt`, attaches a build provenance attestation (public repository) and creates
   a **draft** release.
5. Check the draft (notes, hashes), then publish it.
6. Update winget and Homebrew (`docs/DISTRIBUTION.md`).

## Trust without code signing

The apps are not code-signed: Windows SmartScreen and macOS Gatekeeper warn on first launch. Users who want to check
what they run can:

- compare the file's SHA-256 with `SHA256SUMS.txt`;
- check the build provenance: `gh attestation verify <file> --repo clairbox-tv/clairbox`;
- build Clairbox themselves from the source code (README, "Build and run Clairbox yourself").

Before each release, the Windows exe can also be submitted to Microsoft (Defender submission portal) to limit false
positives.

## Checks kept over time

- Player cards checked against the official store pages, with dated screenshots.
- Device matrix of `docs/DEVICE_TESTS.md` passed, reports kept in `devices/`.
- GitHub Actions pinned by commit SHA (Dependabot keeps them up to date).
- Still to do: an SBOM of the NuGet packages attached to the release.
