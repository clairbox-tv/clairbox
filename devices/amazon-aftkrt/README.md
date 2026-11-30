# Amazon Fire TV Stick 4K Max (2nd gen), AFTKRT

- Device: `karat`, Android 11 (API 30), Fire OS 8.1.8.5
- Tested: 2026-11-27, Clairbox 0.9 (main 66e1417 to 57bc4f8)

## Results

| What | Result |
|---|---|
| Install from Clairbox (pack, player) | Works (tested by the maintainer) |
| Encrypted DNS, Cloudflare security | Used after the change and after a restart; clock right; undo clean |
| Encrypted DNS, AdGuard | Validated by the system after the change and after a restart; the test name was already blocked by the home network, so the effect could not be measured on its own |
| Strict mode (unreachable DNS host) | `unknown host`: no fallback to plain DNS |

## Notes

- The home screen key always opens Amazon's home on Fire OS 8; another home screen does not replace it.
- An Amazon update may reset the private DNS setting: check it again after an update.
