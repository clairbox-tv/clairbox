namespace Clairbox.Core.Adb;

/// <summary>State reported by <c>adb devices</c>.</summary>
public enum AdbDeviceState
{
    Online,
    Unauthorized,
    Offline,
    Other,
}

/// <summary>One line of <c>adb devices -l</c>.</summary>
public sealed record AdbDevice(string Serial, AdbDeviceState State, string? Model, string? Product);
