# Catalog signing

The catalog (`catalog/catalog.json`) lists the apps Clairbox may install and the recipes it may run. The app
refuses it unless it is signed with the maintainers' key, except in preview builds, which show a red warning.

## Rules checked by the app

- `schemaVersion` must be 1, unknown members are refused, `version` never goes down on a PC, `expires` is in the
  future.
- Steps are only `disable-package` (never a protected system, Play or home screen package), `set-setting`
  (only `global/private_dns_mode` and `global/private_dns_specifier`), `install-app`, `open-app` (after the
  `install-app` of the same app) and `check-internet`.
- Apps come from the box's own store (`store`) or from the publisher's HTTPS APK pinned by SHA-256 and size
  (`apk`). No field can carry a playlist, server, portal or add-on address.

## One-time setup (maintainer)

```
minisign -G -p clairbox-catalog.pub -s clairbox-catalog.key
```

Keep `clairbox-catalog.key` and its password offline, never in the repository. The base64 line of
`clairbox-catalog.pub` is in `PublicKey` (`src/Clairbox.Core/Catalog/EmbeddedCatalog.cs`), key id `6F37D278BE655AEC`.

`.gitattributes` keeps `catalog/catalog.json` byte for byte on every system (no line ending conversion): sign the
file as it is in the repository.

## Each catalog change

1. Raise `version` by one and check `expires`.
2. Sign: `minisign -S -s clairbox-catalog.key -m catalog/catalog.json -t "clairbox catalog v<version>"`.
3. Commit `catalog/catalog.json` and `catalog/catalog.json.minisig` together.
4. Release builds use `-p:ClairboxPreview=false`, so an unsigned or badly signed catalog stops them from changing
   anything.

## Player cards

- A player enters the catalog only if it is on an official store, from an identifiable publisher, and ships no
  content. It is installed from that store (`stores`), never from a copy hosted by the project.
- Every card uses the same closed list of criteria (`PlayerFeatures`). A criterion is listed only when the
  publisher's official page states it; keep a dated capture of that page and set `checkedOn`. An empty line on a card
  means "not stated", never "no".
- At most one card is the maintainers' own app (`ours`): it comes first, with a discreet badge, and stands next to
  at least three other players. Nothing is chosen in advance and "No player" is always offered.

## Model lists (fewer ads)

The `debloat-*` recipes are generated, never edited by hand:

```
git clone https://github.com/Gathin23/cleanyourtv ../cleanyourtv
dotnet run --project tools/Clairbox.CatalogTool -- import-cleanyourtv ../cleanyourtv <commit> catalog/catalog.json
```

The tool replaces every model list, raises `version`, and refuses to write a catalog that does not pass the checks.
Then sign the catalog as above. Attribution is in `THIRD_PARTY_NOTICES.md`.

## Private DNS

Only resolvers that filter (ads, trackers or malicious sites) are offered, described for privacy. Every DNS recipe
ends with `check-internet`; when the box no longer reaches the Internet, Clairbox puts the previous setting back.
Private DNS is offered on Fire TV only for models tested with `--force-dns` (`docs/DEVICE_TESTS.md`): today the
Fire TV Stick 4K Max 2nd gen (AFTKRT).
