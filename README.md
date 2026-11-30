<p align="center"><img src="docs/images/clairbox-logo.png" width="360" alt="Clairbox"></p>

<p align="center">
  <a href="../../releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/clairbox-tv/clairbox?label=release"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue"></a>
  <img alt="Windows, macOS, Linux" src="https://img.shields.io/badge/platform-Windows%20%7C%20macOS%20%7C%20Linux-informational">
  <img alt="8 languages" src="https://img.shields.io/badge/languages-8-success">
  <a href="../../actions/workflows/ci.yml"><img alt="CI" src="https://github.com/clairbox-tv/clairbox/actions/workflows/ci.yml/badge.svg"></a>
</p>

<h3 align="center">Fewer ads on your TV's home screen. Free, open source, and every change can be undone.</h3>

<p align="center">
  <a href="../../releases/latest"><b>Download for Windows, macOS or Linux</b></a> ·
  <a href="#2-prepare-your-box-only-once">Prepare your box</a> ·
  <a href="#tested-devices-add-yours">Add your TV model</a> ·
  <a href="README.fr.md">Français</a>
</p>

<p align="center"><img src="docs/images/clairbox-demo.gif" width="860" alt="Clairbox: find the box, allow the computer, choose, check and run"></p>

# Clairbox

Set up an Android TV, Google TV or Fire TV box from your computer (Windows, macOS or Linux), without the command line: fewer home-screen
ads, the apps you choose, and every change can be undone.

- **No root, nothing uninstalled**: apps are only turned off, and **Undo everything** puts the box back as it was.
- **Lists tested by the community for 456 TV and box models** (from [CleanYourTV](https://github.com/Gathin23/cleanyourtv)).
- **No telemetry, no account**, a catalog signed by the maintainer, a **command line** too.
- In **English, Français, Español, Deutsch, العربية, 简体中文, Português (Brasil), Русский**.

> **Version 1.0.** Windows, macOS and Linux. Tested on emulators (Android TV 9, Google TV 14, Android TV 16), a Xiaomi Mi Box 3
> and a Fire TV Stick 4K Max 2nd gen. The catalog is signed by the maintainer: the app refuses a catalog changed by
> anyone else.

- [What it does](#what-it-does)
- [1. Download Clairbox](#1-download-clairbox)
- [2. Prepare your box (only once)](#2-prepare-your-box-only-once)
  - [Fire TV](#fire-tv)
  - [Google TV](#google-tv)
  - [Android TV 12 or later](#android-tv-12-or-later)
  - [Android TV 9 to 11 (Mi Box 3, Mi Box S…)](#android-tv-9-to-11-mi-box-3-mi-box-s)
- [3. Use Clairbox](#3-use-clairbox)
- [4. Undo everything](#4-undo-everything)
- [Common problems](#common-problems)
- [Tested devices, add yours](#tested-devices-add-yours)
- [Build and run Clairbox yourself (Windows, macOS, Linux, command line)](#build-and-run-clairbox-yourself)

## What it does

A five-step wizard:

1. **Find your box** on the home network.
2. **Allow this computer** on the TV.
3. **Choose a pack**:
   - *Fewer ads* turns off the ad and tracking apps listed for your exact model (lists tested by the CleanYourTV
     community). It never turns off what opens Home, the TV inputs or Settings.
   - *Essential* adds a few useful apps (VLC, a file manager), from the box's store.
   - Options: another home screen (Projectivy), an encrypted DNS that filters ads and trackers (AdGuard or
     Cloudflare security), off by default.
4. **Choose a player** from cards that compare them on the same criteria.
5. **Check and run.** Each change is shown before it is made.

What it **never** does: no root, no uninstall of system apps, no free-form shell commands (only a closed list of
actions), no telemetry, and no playlist, server or portal address in its catalog.

## 1. Download Clairbox

From the [Releases](../../releases) page, get the file for your system and `SHA256SUMS.txt`:

| System | Desktop app | Command line |
|---|---|---|
| Windows | `Clairbox-v<version>-win-x64.exe` | `clairbox-cli-v<version>-win-x64.zip` |
| macOS, Apple silicon (M1 and later) | `Clairbox-v<version>-osx-arm64.tar.gz` | `clairbox-cli-v<version>-osx-arm64.tar.gz` |
| macOS, Intel | `Clairbox-v<version>-osx-x64.tar.gz` | `clairbox-cli-v<version>-osx-x64.tar.gz` |
| Linux (x86-64) | `Clairbox-v<version>-linux-x64.tar.gz` | `clairbox-cli-v<version>-linux-x64.tar.gz` |

- **Check the file** (optional): `Get-FileHash .\Clairbox-*.exe` in PowerShell, or `shasum -a 256 <file>` on macOS and
  Linux, must match `SHA256SUMS.txt`.
- **Windows**: double-click the exe, nothing to install. It is not code-signed yet: SmartScreen shows "Windows
  protected your PC". Click **More info**, then **Run anyway**.
- **macOS**: in Terminal, `tar -xzf Clairbox-*.tar.gz`, `cd Clairbox`, `xattr -dr com.apple.quarantine .` and
  `./Clairbox`. The app is not notarized by Apple: without the `xattr` line, macOS refuses to open it. Building it
  yourself (below) avoids this.
- **Linux**: `tar -xzf Clairbox-*.tar.gz`, then `./Clairbox/Clairbox`. For Chinese and Arabic, install the Noto fonts if they are missing.
- **Command line with Homebrew** (macOS and Linux): `brew install clairbox-tv/tap/clairbox`, then `clairbox --help`.

## 2. Prepare your box (only once)

Clairbox talks to the box through **ADB debugging**, a setting hidden in **Developer options**. The same guide is in
the app (first step, "Prepare your box"): pick your device and it shows the exact path.

In every case, the PC and the box must be **on the same network** (same router, Wi-Fi or cable).

### Fire TV

Fire TV Stick, Fire TV Cube, Fire TV smart TVs (Fire OS 7 and 8). Tested on a Fire TV Stick 4K Max 2nd gen, Fire OS
8.1.8.5.

1. **Hold the Home button** on the remote, then choose **Settings**.
2. Open **My Fire TV**, then **About**.

   ![Fire TV settings, My Fire TV selected (French UI)](docs/images/fire-tv-settings-my-fire-tv.png)

   ![My Fire TV: About, then Developer options once turned on (French UI)](docs/images/fire-tv-my-fire-tv-about.png)

3. Select the **first line** (**Fire TV** on Fire OS 8, the device name on Fire OS 7) and press **OK 7 times**, until
   the TV says you are now a developer.

   ![About, first line "Fire TV" (French UI)](docs/images/fire-tv-about-first-line.png)

4. Press **Back**: **Developer options** now appears in My Fire TV. Open it.
5. Select **ADB debugging** so that it shows **ON**, and confirm.

   ![ADB debugging: ON (French UI)](docs/images/fire-tv-adb-debugging.png)

> If a **Prime Video PIN** is asked when you open My Fire TV, that is parental control: type your PIN.

### Google TV

Chromecast with Google TV, Google TV Streamer, Google TV smart TVs (Sony, TCL, Hisense…).

1. On the home screen, select the **gear icon** at the top right, then **System**.
2. Open **About**, select **Android TV OS build** (at the bottom) and press **OK 7 times**, until the TV says "You
   are now a developer!".

   ![System, then About](docs/images/google-tv-system-about.png)

3. Press **Back**: in **System**, open **Developer options**.

   ![Developer options](docs/images/google-tv-developer-options.png)

4. Turn on **USB debugging**: it also allows the network connection. **Wireless debugging** works too: Clairbox then
   asks for the 6-digit pairing code shown on the TV.

   ![USB debugging and Wireless debugging](docs/images/google-tv-usb-wireless-debugging.png)

### Android TV 12 or later

Android TV boxes and TVs on Android 12 or later, without the Google TV home.

1. Open **Settings**, then **Device Preferences**.
2. Open **About**, select **Android TV OS build** (at the bottom) and press **OK 7 times**, until the TV says "You
   are now a developer!".

   ![About, Android TV OS build](docs/images/android-tv-12-about-build.png)

3. Press **Back**: in **Device Preferences**, open **Developer options**.
4. Turn on **USB debugging**. If your box offers **Wireless debugging**, it works too (6-digit pairing code).

### Android TV 9 to 11 (Mi Box 3, Mi Box S…)

Xiaomi Mi Box 3, Mi Box S (1st gen) and most Android TV boxes on Android 9, 10 or 11.

1. Open **Settings**, then **Device Preferences**.
2. Open **About**, select **Build** (at the bottom) and press **OK 7 times**, until the TV says "You are now a
   developer!".

   ![About, Build](docs/images/android-tv-9-about-build.png)

3. Press **Back**: in **Device Preferences**, open **Developer options** (near the bottom of the list).
4. Turn on **USB debugging**. On some boxes it is called **Network debugging** or **ADB debugging**.

   ![USB debugging](docs/images/android-tv-9-usb-debugging.png)

> The Google TV and Android TV screenshots come from Google's official emulators.

## 3. Use Clairbox

1. **Prepare**: on first launch, Clairbox downloads `adb`, Google's official tool, from dl.google.com and checks it.
2. **Find your box**: click **Search the network** and pick your box. If it does not show up, type its IP address
   (Fire TV: My Fire TV > About > Network; Android TV: Settings > Network & Internet, then your network). The
   "Prepare your box" guide from part 2 is on this screen too.

   ![Step 1: find the box, with the Fire TV guide](docs/images/app-1-find-box-en.png)

3. **Allow this computer**: click **Connect**, then look at the TV. On "**Allow USB debugging?**", tick **Always
   allow from this computer**, then **OK**.

   ![Step 2: allow this computer](docs/images/app-2-allow-en.png)

4. **Choose a pack**, then **a player** (or none). Nothing changes on the box before the last step.

   ![Step 3: pack, home screen and encrypted DNS](docs/images/app-3-choose-en.png)
   ![Step 4: player comparison](docs/images/app-4-player-en.png)

5. **Check and run**: the summary lists every change. For a store app, Clairbox opens its page on the TV, you install
   it with the remote, then confirm in Clairbox.

   ![Step 5: check and run](docs/images/app-5-check-and-run-en.png)

6. **Finish and close access**: leave **Also switch debugging off on the TV (recommended)** ticked. Clairbox closes network access to the
   box and checks from the PC that it is really closed.

## 4. Undo everything

- Apps are **turned off**, never uninstalled, and every setting is saved before it changes.
- Every change is written to a journal on your PC **before** it is sent to the box. **Undo everything** replays it,
  newest first, even after a crash.
- To undo later: turn debugging back on (part 2), start Clairbox **on the same PC**, connect, then **Undo
  everything**. The journal lives in `%LOCALAPPDATA%\Clairbox` (Windows),
  `~/Library/Application Support/Clairbox` (macOS) or `~/.local/share/clairbox` (Linux): keep that PC, or copy that
  folder.
- What you change yourself afterwards (app settings, accounts) is not tracked. As a last resort, a factory reset of
  the box puts everything back as on day one.

## Common problems

| Problem | Fix |
|---|---|
| "No box found" | Check that debugging is on (part 2), that the box is awake (not in standby) and on the same network as the PC. Type its IP address by hand. |
| "The TV did not allow this computer yet" | The "Allow USB debugging?" prompt went by too fast: click **Connect** again and watch the TV. |
| "Connection refused" | Debugging was turned off (often after a restart or an update). Turn it back on and try again. |
| SmartScreen blocks the file | **More info** > **Run anyway**. The file is not code-signed yet. |
| Encrypted DNS "Not offered on this box" | Expected on an untested Fire TV and on Android 8 or older. The Fire TV Stick 4K Max 2nd gen is tested and offers it. |
| Fire TV: the Home button brings back Amazon's home | On Fire OS 8, Amazon does not let another app take the Home button. Projectivy opens from the apps list. |
| An update turned an app or setting back on | Start Clairbox and run the same pack again. |

## Tested devices, add yours

Results per model are in [devices/](devices). To add your box, follow [devices/README.md](devices/README.md): a
report from the device check tool, a few screenshots, and a pull request with the **Add a device** template.

## Build and run Clairbox yourself

Rather not run a downloaded exe, or on a Mac or Linux? Build Clairbox from its source code. It is free and takes about
ten minutes the first time. A program built on your own computer shows neither the SmartScreen warning (Windows) nor
the Gatekeeper block (macOS).

### 1. Install the .NET 8 SDK

- **Windows**: in PowerShell, `winget install Microsoft.DotNet.SDK.8`.
- **macOS**: download the **.NET 8 SDK** installer (Arm64 for an M1/M2/M3/M4 Mac, x64 for an Intel Mac) from
  [dotnet.microsoft.com/download/dotnet/8.0](https://dotnet.microsoft.com/download/dotnet/8.0).
- **Linux**: recent Ubuntu and Debian: `sudo apt install dotnet-sdk-8.0`. Fedora: `sudo dnf install dotnet-sdk-8.0`.
  Other distributions: [Microsoft's instructions](https://learn.microsoft.com/dotnet/core/install/linux).

Close and reopen the terminal, then check: `dotnet --list-sdks` must show a line starting with `8.0`.

### 2. Get the source code

- on the project's GitHub page, green **Code** button > **Download ZIP**, then extract it;
- or with Git: `git clone https://github.com/clairbox-tv/clairbox.git`

Open a terminal in the code folder (the one that holds `Clairbox.sln`). On Windows: in File Explorer, type
`powershell` in the folder's address bar. On macOS and Linux: `cd path/to/clairbox-tv`.

### 3. Start the app (window)

```
dotnet run --project src/Clairbox.Desktop -c Release
```

The first time, .NET downloads what it needs (a minute or two), then the Clairbox window opens.

- **Linux**: needs a graphical session (X11, or Wayland through XWayland). For Chinese and Arabic, install the Noto
  fonts if they are missing (`sudo apt install fonts-noto-core fonts-noto-cjk`). Linux on ARM (Raspberry Pi) is not
  supported, by the app or by the command line: Google only provides adb for Linux on x86_64 (64-bit Intel/AMD).
- **macOS**: the window opens like any app; Cmd+Q quits Clairbox and closes access to the box.

### 4. Or use the command line

The `clairbox` command does what the app does, without a window: handy on a headless Linux or for terminal users. Same
safeguards: the plan is shown and you confirm before anything changes, everything goes into the same journal as the
app, and access to the box is closed at the end, `profile` included (even after Ctrl+C). `undo` also shows what it
will put back and asks before doing it. `--keep-open` (profile, apply, undo) leaves access open only when everything
succeeded, to chain commands.

```
dotnet run --project src/Clairbox.Cli -- find
dotnet run --project src/Clairbox.Cli -- profile --box 192.168.1.20
dotnet run --project src/Clairbox.Cli -- apply --box 192.168.1.20 --pack fewer-ads --dns-host dns.quad9.net
dotnet run --project src/Clairbox.Cli -- undo --box 192.168.1.20
dotnet run --project src/Clairbox.Cli -- close --box 192.168.1.20
```

`--help` after each command lists its options (`--home`, `--player`, `--dns`, `--yes`...). For a `clairbox` command
installed once and for all, publish it (replace `linux-x64` with `osx-arm64`, `osx-x64` or `win-x64`):

```
dotnet publish src/Clairbox.Cli -c Release -r linux-x64 --self-contained true -o ~/clairbox
~/clairbox/clairbox --help
```

On Windows, in PowerShell:

```
dotnet publish src/Clairbox.Cli -c Release -r win-x64 --self-contained true -o "$HOME\clairbox"
& "$HOME\clairbox\clairbox.exe" --help
```

### 5. Optional: make your own Windows exe

```
dotnet publish src/Clairbox.Desktop -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o publish
```

The exe is in the `publish` folder. This is the same command as the official releases; its SHA-256 can still differ
from the published one (the build is not identical bit for bit).

For contributors: `dotnet test` runs every test (Windows, macOS and Linux). See [CONTRIBUTING.md](CONTRIBUTING.md),
[docs/DEVICE_TESTS.md](docs/DEVICE_TESTS.md) and [docs/RELEASE.md](docs/RELEASE.md).

## Trust and privacy

- Clairbox has no telemetry, no account and no analytics. It only downloads Google's `adb` from `dl.google.com` and the
  apps you choose, and talks to the box you chose on your network. The undo journal stays on your computer.
- The release files are not code-signed. To check what you run: compare the SHA-256 with `SHA256SUMS.txt`, check the
  build provenance (`gh attestation verify <file> --repo clairbox-tv/clairbox`), or
  [build Clairbox yourself](#build-and-run-clairbox-yourself).

## License

MIT, see [LICENSE](LICENSE). Model lists from CleanYourTV (MIT): [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Clairbox is not affiliated with Google, Amazon or any box maker.
