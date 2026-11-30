using Clairbox.Core.Catalog;
using Clairbox.Core.Devices;

namespace Clairbox.Core.Recipes;

public enum Availability
{
    Available,

    /// <summary>Not in the store this box uses (Google Play or Amazon Appstore).</summary>
    NotInThisStore,

    /// <summary>The box has no Google Play Store.</summary>
    NoStoreOnBox,
}

/// <summary>Whether a catalog app can be installed on a given box, and why not.</summary>
public static class StoreAvailability
{
    public static Availability For(CatalogApp app, DeviceProfile device)
    {
        if (app.Install.Method == InstallMethods.Apk)
        {
            return Availability.Available;
        }

        var stores = app.Install.Stores ?? [];
        if (device.Family == DeviceFamily.FireOs)
        {
            return stores.Contains(Stores.AmazonAppstore) ? Availability.Available : Availability.NotInThisStore;
        }

        if (device.Suspicions.Contains(SuspicionSignal.NoPlayStore))
        {
            return Availability.NoStoreOnBox;
        }

        return stores.Contains(Stores.GooglePlay) ? Availability.Available : Availability.NotInThisStore;
    }
}
