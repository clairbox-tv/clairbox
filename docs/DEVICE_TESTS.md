# Device tests

`tools/Clairbox.DeviceCheck` runs on a real box or an emulator what the wizard would do, then checks it:

1. reads the box (model, system, home screen) and plans like the wizard;
2. applies every step; store installs only open the store page, then go back to Home;
3. checks that each turned-off app is really off and each setting really set;
4. with a private DNS: asks the box to resolve a name that the chosen resolver blocks, before and after, to prove the
   box *uses* the DNS and not only stores the setting (`doubleclick.net` for AdGuard, `malware.testcategory.com` for
   Cloudflare security);
5. with `--reboot`: restarts the box, waits for it, and checks again (apps still off, home screen present, DNS
   still used, box clock);
6. undoes everything and compares the box with how it started. Any difference fails the test.

The tool keeps its own journal in `%LOCALAPPDATA%\Clairbox\devicecheck`. If a run is interrupted, `undo` puts
everything back. It never uninstalls an app it did not install and never clears app data.

```
dotnet run --project tools/Clairbox.DeviceCheck -- profile --box 192.168.1.20
dotnet run --project tools/Clairbox.DeviceCheck -- check --box 192.168.1.20 --pack fewer-ads --dns dns-adguard --reboot
dotnet run --project tools/Clairbox.DeviceCheck -- check --serial emulator-5554 --pack essential --home home-projectivy
dotnet run --project tools/Clairbox.DeviceCheck -- check --box 192.168.1.20 --profile my-choices.clairbox
dotnet run --project tools/Clairbox.DeviceCheck -- undo --box 192.168.1.20
```

Each `check` writes a Markdown report (`devicecheck-<model>-<time>.md`) and returns 0 on PASS.

## Matrix for v0.9

| Device | System | Checks |
|---|---|---|
| Android TV emulator | Android 9 (API 28) | essential, fewer-ads (no list expected), DNS AdGuard + reboot, undo |
| Google TV emulator | Android 14 (API 34) | same, plus pairing code (Android 11+) in the app |
| Android TV emulator | Android 16 | same |
| Mi Box 3 | Android 9 | fewer-ads with its tested list, Projectivy, DNS + reboot. Only with the owner's written go-ahead |
| Chromecast with Google TV | Android 12/14 | fewer-ads, DNS + reboot |
| Nvidia Shield | Android 11 | fewer-ads, DNS + reboot |
| Fire TV Stick 4K Max (1st gen AFTKA, 2nd gen AFTKRT) | Fire OS 7 / 8 | essential, fewer-ads, DNS with `--force-dns --reboot` (see below) |
| Generic S905 box | Android 9-11 | fewer-ads (expect "no list"), suspicion signals |

Emulators: the `emulator-5554` serial works with `--serial`. Emulators have no store page for most apps; a store step
that cannot open is reported, not hidden.

## Fire TV and private DNS

Fire OS hides the private DNS menu, and reports disagree on whether the setting is used. Clairbox offers it only on
Fire TV models listed in `DeviceProfile.FireTvPrivateDnsModels`, each after this test passed on a real box, and
tells the user that an Amazon update may turn it off:

```
check --box <ip> --dns dns-cloudflare-security --force-dns --reboot
check --box <ip> --dns dns-adguard --force-dns --reboot
```

The report must show `the box uses the new DNS` after the run **and** after the restart, with Internet still
working and the box clock right. One known risk: after a restart, a box whose clock is wrong cannot check the
resolver's certificate and loses all name resolution; the restart step is there to catch it.

Also check by hand, once per firmware, that the box does not silently fall back to plain DNS: set the host to a name
that does not exist, then resolve a normal name. "unknown host" means strict mode (good); an answer means the box
falls back and private DNS is not reliable there.

Results:

| Model | Fire OS | Result |
|---|---|---|
| AFTKRT (4K Max 2nd gen) | 8 | 2026-11-27: Cloudflare security used after the run and after a restart, AdGuard validated (test name already blocked by the home network), clock right, undo clean. Strict mode checked by hand: "unknown host" (no fallback to plain DNS). Offered. |
| AFTKA (4K Max 1st gen) | 7 | Not tested: not offered. |

```
adb shell settings put global private_dns_specifier invalid.example
adb shell ping -c 1 -W 3 example.com
adb shell settings put global private_dns_mode off
adb shell settings delete global private_dns_specifier
```
