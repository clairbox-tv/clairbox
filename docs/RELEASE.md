# Release

1. Set `<Version>` in `Directory.Build.props` and merge.
2. Tag the merge commit: `git tag v0.9.0 && git push origin v0.9.0`.
3. The **Release** workflow tests, publishes the single-file `Clairbox-v0.9.0-win-x64.exe`, writes `SHA256SUMS.txt`
   and creates a **draft** release. Until the catalog is signed (`docs/CATALOG_SIGNING.md`) the build is a preview
   and the release is marked pre-release.
4. Check the draft (notes, hash), then publish it.

## Signing the app (SignPath Foundation)

Free code signing for open source projects, once the repository is public and has a release:

1. Apply at signpath.org with the public repository (OSI licence, MIT here).
2. Add the SignPath GitHub app and the `SIGNPATH_API_TOKEN` secret (held by the maintainer, never in the repository).
3. Add a signing step to `release.yml` that sends `Clairbox-*.exe` to SignPath and replaces it with the signed file
   before the hash is computed.

Until then the `.exe` is unsigned: Windows SmartScreen warns on first launch. Before each release, also submit the
file to Microsoft (Defender submission portal) to limit false positives.

## winget

After the first signed release, fill `packaging/winget/*.yaml` (version, URL, `InstallerSha256` from
`SHA256SUMS.txt`) and submit them to `microsoft/winget-pkgs` (for example with `wingetcreate submit`). Later versions:
`wingetcreate update Clairbox.Clairbox --version <v> --urls <url> --submit`.

## Before going public

- Catalog signing key created and the public key set in `CatalogSource.cs`.
- Player cards checked against the official store pages, with dated screenshots.
- Device matrix of `docs/DEVICE_TESTS.md` passed, reports kept.
- GitHub Actions are pinned by commit SHA (Dependabot keeps them up to date). Once public, each release exe gets a
  build provenance attestation: `gh attestation verify Clairbox-v<version>-win-x64.exe --repo clairbox-tv/clairbox`.
- Still to do: an SBOM of the NuGet packages attached to the release.
