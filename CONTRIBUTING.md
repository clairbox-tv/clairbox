# Contributing

Thanks for helping. Clairbox changes other people's TVs, so the rules are strict.

## Rules

1. Commands sent to the box are lists of `ShellToken`. Never build a shell string, never add a free-form shell field.
2. Only reversible changes (`pm disable-user` style). Save the previous value before any change.
3. Network ADB is always closed at the end of a session, including on errors and window close.
4. Never add third-party binaries (adb, APKs) to the repository or releases: download from the official source and
   verify.
5. No telemetry. No new network call without discussion.
6. The catalog never contains playlist, server, portal or add-on URLs, nor apps whose main purpose is to bypass
   blocking measures.
7. Warnings are errors; keep the analyzers green.
8. Every user-facing text of the desktop app goes in `src/Clairbox.Desktop/Resources/Strings.resx` (English) **and**
   the seven translations (`Strings.<lang>.resx`). Colours and spacing come from the tokens in `App.axaml`.

## Commands

```
dotnet build                            # the whole solution, on Windows, macOS or Linux
dotnet test                             # every test (Core, command line, desktop UI in headless mode)
dotnet run --project src/Clairbox.Desktop
dotnet run --project src/Clairbox.Cli -- --help
```

## Layout

- `src/Clairbox.Core`: all logic, cross-platform, unit tested.
- `src/Clairbox.Desktop`: desktop app (Avalonia, Windows, macOS, Linux), UI only.
- `src/Clairbox.Cli`: the `clairbox` command line.
- `tests/Clairbox.Core.Tests`, `tests/Clairbox.Cli.Tests`, `tests/Clairbox.Desktop.Tests` (headless UI, screenshots): xUnit.
- `tools/Clairbox.CatalogTool`: imports CleanYourTV's model lists. Never edit the `debloat-*` recipes by hand.
- `tools/Clairbox.DeviceCheck`: device tests on a real box or emulator (`docs/DEVICE_TESTS.md`).

## Pull requests

- `dotnet test` must pass; CI builds and tests on Windows, macOS and Linux.
- A change to what is sent to boxes needs a test with the fake box (`tests/Clairbox.Core.Tests/Fakes`).
- A new model, app or DNS in the catalog needs a device check report (`docs/DEVICE_TESTS.md`). The catalog is signed
  by the maintainers (`docs/CATALOG_SIGNING.md`): a catalog change is signed again before it is merged.

## Adding your device

Ran the device check on a real box? Add it under `devices/` and open a pull request with the **Add a device**
template (`?template=device.md`): see [devices/README.md](devices/README.md).

## Reporting a box

For a quick report without a pull request, use the **Box report** issue form: model, system version, what you chose, and the device check report if you ran
one. Never paste IP addresses of other people, account names or playlist addresses.
