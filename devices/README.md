# Tested devices

One folder per box model, named `<maker>-<model code>` in lower case (for example `amazon-aftkrt`). Each folder
holds what a real box showed, so others know what to expect and maintainers can extend the catalog.

## Add your device

1. Run the device check on your box (see `docs/DEVICE_TESTS.md`), for example:

   ```
   dotnet run --project tools/Clairbox.DeviceCheck -- check --box <ip> --pack fewer-ads --reboot --report report.md
   ```

   Add `--dns dns-cloudflare-security` to also test the encrypted DNS (`--force-dns` on a Fire TV model that is not
   offered yet). The check undoes everything at the end.
2. Create `devices/<maker>-<model>/` with:
   - `README.md`: model, system version, what you ran, what worked, anything that stopped working;
   - the report(s) from step 1;
   - optional screenshots (`.png`), without personal information on screen.
3. Open a pull request with the **Add a device** template.

Reports keep only the private DNS fields, never the home network's addresses. Check your files anyway before
sending: no IP addresses, account names, playlist or server addresses.

| Device | System | Fewer ads | Encrypted DNS | Folder |
|---|---|---|---|---|
| Fire TV Stick 4K Max 2nd gen (AFTKRT) | Fire OS 8.1.8.5 | list in the catalog | tested, offered | [amazon-aftkrt](amazon-aftkrt) |
