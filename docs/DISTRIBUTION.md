# Distribution: winget, Homebrew, SignPath

Steps that only the maintainer can do (accounts, submissions), with everything prepared in this repository.

## winget (Windows)

The manifests for 1.0.0 are in `packaging/winget/` and pass `winget validate --manifest packaging/winget`.

1. Install the helper: `winget install wingetcreate`.
2. Submit: `wingetcreate submit packaging/winget` (it opens a pull request on `microsoft/winget-pkgs` from your
   GitHub account).
3. After the merge (a few days), anyone installs Clairbox with `winget install Clairbox.Clairbox`. Add that line to
   the README then.

Next versions: `wingetcreate update Clairbox.Clairbox --version <v> --urls <url of Clairbox-v<v>-win-x64.exe> --submit`.

## Homebrew (macOS and Linux, command line)

The formula is `packaging/homebrew/clairbox.rb` (macOS Apple silicon and Intel, Linux x86-64).

1. Create the public repository `clairbox-tv/homebrew-tap` (the name must start with `homebrew-`).
2. Put the formula there as `Formula/clairbox.rb`.
3. Anyone installs the command line with `brew install clairbox-tv/tap/clairbox`. Add that line to the README then.

Each release: update `version`, the three `url` and `sha256` lines from `SHA256SUMS.txt`.

The desktop app is not in Homebrew: it is not a notarized `.app` bundle yet.

## SignPath Foundation (free code signing for Windows)

1. Turn on multi-factor authentication on GitHub (required).
2. Apply at [signpath.org](https://signpath.org) with the details below.
3. After approval, add the `SIGNPATH_API_TOKEN` secret to the repository (never in a file) and send the IDs given by
   SignPath (organization, project, signing policy, artifact configuration): the signing step is then added to
   `release.yml`, before `SHA256SUMS.txt` is computed.
4. Update the status line of `docs/CODE_SIGNING_POLICY.md`.

Application details:

- **Project**: Clairbox, https://github.com/clairbox-tv/clairbox
- **License**: MIT (OSI approved), no proprietary component.
- **Description**: a beginner-friendly desktop app (Windows, macOS, Linux) and command line that sets up Android TV,
  Google TV and Fire TV boxes over the home network: it turns off ad and tracking apps listed for the exact model,
  opens chosen apps in the box's store, and can set an encrypted DNS. Every change is journaled and reversible.
- **What to sign**: `Clairbox-v<version>-win-x64.exe` (self-contained .NET 8 single-file app) and `clairbox.exe` (command
  line), built by GitHub Actions on `windows-latest` from a version tag.
- **Build**: `.github/workflows/release.yml` (actions pinned by commit SHA, tests on three systems before release).
- **Code signing policy**: `docs/CODE_SIGNING_POLICY.md`.
- **Maintainer**: dertione (GitHub).
