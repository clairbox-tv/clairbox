# Third-party notices

## CleanYourTV model lists

The per-model lists of pre-installed apps to turn off (`catalog/catalog.json`, recipes whose id starts with
`debloat-`, each with its `source`) come from [CleanYourTV](https://github.com/Gathin23/cleanyourtv) by Gathin and its
contributors, `examples/<model>/debloat.txt` and `debloat-keep-cast.txt`, imported as data at the commit named in each
`source`. Clairbox leaves out the protected system packages and the apps people use, and checks again on the box
before turning anything off. The safety rules in `src/Clairbox.Core/Recipes/Safety.cs` and the box checks in
`RecipeEngine` are ported from CleanYourTV's `tools/disable.sh`.

Licence: MIT, full text in [licenses/cleanyourtv-MIT.txt](licenses/cleanyourtv-MIT.txt).

Clairbox is an independent Windows app and is not affiliated with CleanYourTV. If your TV is not listed yet,
contribute its list to CleanYourTV ([guide](https://github.com/Gathin23/cleanyourtv/blob/main/CONTRIBUTING.md)): it
helps both tools.
