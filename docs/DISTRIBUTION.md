# Distribution: winget and Homebrew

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
