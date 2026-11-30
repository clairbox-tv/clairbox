using System.Text.Json.Serialization;

namespace Clairbox.Core.Recipes;

/// <summary>
/// One step of a recipe. The set of actions is closed on purpose: a catalog can only combine these, never run
/// arbitrary commands.
/// </summary>
[JsonPolymorphic(TypeDiscriminatorPropertyName = "action", UnknownDerivedTypeHandling = JsonUnknownDerivedTypeHandling.FailSerialization)]
[JsonDerivedType(typeof(DisablePackageStep), "disable-package")]
[JsonDerivedType(typeof(SetSettingStep), "set-setting")]
[JsonDerivedType(typeof(InstallAppStep), "install-app")]
[JsonDerivedType(typeof(CheckInternetStep), "check-internet")]
[JsonDerivedType(typeof(OpenAppStep), "open-app")]
public abstract record RecipeStep;

/// <summary>Disables a pre-installed app for the main user (<c>pm disable-user</c>); undone with <c>pm enable</c>.</summary>
public sealed record DisablePackageStep(string Package) : RecipeStep;

/// <summary>Sets an Android setting from the allowed list; the previous value is restored on undo.</summary>
public sealed record SetSettingStep(string Namespace, string Key, string Value) : RecipeStep;

/// <summary>Installs a catalog app from its official source; uninstalled on undo only if Clairbox installed it.</summary>
public sealed record InstallAppStep(string AppId) : RecipeStep;

/// <summary>
/// Checks that the box still reaches the Internet. When it fails, the window undoes the changes of the same recipe
/// (used after a private DNS change, which cuts the connection if the resolver cannot be reached).
/// </summary>
public sealed record CheckInternetStep : RecipeStep;

/// <summary>
/// Opens an installed catalog app on the TV (its launcher entry), so that the app itself guides the user. Changes
/// nothing on the box, so there is nothing to undo and nothing in the journal. Never stops the app first.
/// </summary>
public sealed record OpenAppStep(string AppId) : RecipeStep;
