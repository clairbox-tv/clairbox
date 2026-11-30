using System.Text.Json;
using System.Text.Json.Serialization;
using Clairbox.Core.Catalog;
using Clairbox.CatalogTool;

// Usage: dotnet run --project tools/Clairbox.CatalogTool -- import-cleanyourtv <cleanyourtv checkout> <commit> <catalog.json>
if (args.Length != 4 || args[0] != "import-cleanyourtv")
{
    Console.Error.WriteLine("usage: import-cleanyourtv <cleanyourtv checkout> <commit> <catalog.json>");
    return 2;
}

var (checkout, commit, catalogPath) = (args[1], args[2], args[3]);
var catalog = JsonSerializer.Deserialize<CatalogDocument>(File.ReadAllBytes(catalogPath), CatalogLoader.JsonOptions)
    ?? throw new InvalidDataException("Empty catalog.");
var imported = CleanYourTvImporter.Import(checkout, commit, out var report);
var updated = catalog with
{
    Version = catalog.Version + 1,
    Recipes = [.. catalog.Recipes.Where(recipe => recipe.Match is null), .. imported],
};

var errors = CatalogValidator.Validate(updated);
if (errors.Count > 0)
{
    foreach (var error in errors)
    {
        Console.Error.WriteLine(error);
    }

    return 1;
}

File.WriteAllText(catalogPath, JsonSerializer.Serialize(updated, Writer.Options) + "\n");
Console.WriteLine($"{imported.Count} model lists imported from cleanyourtv@{commit}, catalog version {updated.Version}.");
Console.WriteLine(report);
return 0;

internal static class Writer
{
    public static readonly JsonSerializerOptions Options = new(CatalogLoader.JsonOptions)
    {
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };
}
