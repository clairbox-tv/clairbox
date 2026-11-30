using System.Globalization;

namespace Clairbox.Cli;

/// <summary>Every message of the command line, in English and French (a small local table: no resource file shared with the desktop app).</summary>
internal enum T
{
    UsageTop,
    UsageFind,
    UsageProfile,
    UsageApply,
    UsageUndo,
    UsageClose,
    ErrUnknownCommand,
    ErrUnknownOption,
    ErrMissingValue,
    ErrMissingBox,
    ErrBadBox,
    ErrUnexpectedArgument,
    ErrPackAndRecipes,
    ErrDnsAndHost,
    ErrBadDnsHost,
    ErrNothingChosen,
    ErrUnknownChoice,
    ErrNeedYes,
    ErrCatalog,
    PreviewCatalog,
    ErrAdbUnavailable,
    ErrAdbMissingFile,
    ToolsDownloading,
    ToolsReady,
    Scanning,
    FoundNone,
    FoundCount,
    FoundPairing,
    FoundWireless,
    FoundPort,
    Connecting,
    ConnectFailed,
    AcceptOnTv,
    WaitingAccept,
    NotAccepted,
    Connected,
    ProfileModel,
    ProfileFamily,
    ProfileHome,
    ProfilePrivateDns,
    ProfileLists,
    ProfileNone,
    ProfileSuspicion,
    SuspicionTestKeys,
    SuspicionAdbSecure,
    SuspicionNoPlayStore,
    SuspicionAdbOpen,
    UndoTitle,
    UndoConfirm,
    UndoDeclined,
    ErrNeedYesUndo,
    KeepOpenIgnored,
    PlanTitle,
    PlanDisableMany,
    PlanDisable,
    PlanInstallApk,
    PlanInstallStore,
    PlanOpenApp,
    PlanDnsHost,
    PlanDnsMode,
    PlanSetting,
    PlanCheckInternet,
    PlanEmpty,
    WarnLowStorage,
    WarnLeftOut,
    WarnNoModelList,
    Confirm,
    ConfirmYes,
    Declined,
    Running,
    ResultApplied,
    ResultSkipped,
    ResultFailed,
    ResultDisabled,
    ResultOpened,
    ResultOpenFailed,
    ResultInstalled,
    ResultPassed,
    DnsUndone,
    WaitingStore,
    NotInstalledYet,
    RunDone,
    RunStopped,
    KeepChanges,
    UndoCount,
    UndoNothing,
    UndoDone,
    UndoFailed,
    Closing,
    Closed,
    StillOpen,
    AlreadyClosed,
    KeptOpen,
    Interrupted,
    ClosingPleaseWait,
    Unexpected,
    FailFileNotVerified,
    FailDownload,
    FailProtected,
    FailNotAllowed,
    FailNotInStore,
    FailNoStoreOnBox,
    FailRefused,
}

internal static class Texts
{
    private static readonly Dictionary<T, (string En, string Fr)> Table = new()
    {
        [T.UsageTop] = (
            """
            clairbox: clean and set up an Android TV, Google TV or Fire TV box over network ADB. Every change can be undone.

            usage: clairbox <command> [options]

            commands:
              find      look for boxes on the home network
              profile   connect to a box and show what it is
              apply     plan, confirm and apply a pack or recipes
              undo      put back every change recorded in the journal
              close     close network access to a box

            Run 'clairbox <command> --help' for the options of a command.
            --version shows the version.

            exit codes: 0 done, 1 unexpected error, 2 wrong command line, 3 adb unavailable, 4 cannot connect or not
            accepted on the TV, 5 apply stopped on a failed step, 6 undo incomplete, 7 network access still open,
            8 not confirmed, 9 no box found, 130 interrupted.
            """,
            """
            clairbox : nettoie et configure une box Android TV, Google TV ou Fire TV par ADB réseau. Chaque changement peut être annulé.

            usage : clairbox <commande> [options]

            commandes :
              find      cherche des box sur le réseau local
              profile   se connecte à une box et dit ce que c'est
              apply     planifie, demande confirmation et applique un pack ou des recettes
              undo      remet tout ce que le journal a enregistré
              close     ferme l'accès réseau à une box

            'clairbox <commande> --help' donne les options d'une commande.
            --version affiche la version.

            codes de sortie : 0 fait, 1 erreur inattendue, 2 ligne de commande incorrecte, 3 adb indisponible, 4 connexion
            impossible ou pas acceptée sur la TV, 5 apply arrêté sur une étape en échec, 6 undo incomplet, 7 accès réseau
            encore ouvert, 8 non confirmé, 9 aucune box trouvée, 130 interrompu.
            """),
        [T.UsageFind] = (
            """
            usage: clairbox find [--adb <path>]

            Scans the home network (TCP port 5555 and adb mDNS) and lists the boxes found. Read only.
              --adb <path>   use this adb instead of the one Clairbox downloads
            """,
            """
            usage : clairbox find [--adb <chemin>]

            Parcourt le réseau local (port TCP 5555 et mDNS d'adb) et liste les box trouvées. Lecture seule.
              --adb <chemin>   utilise cet adb au lieu de celui que Clairbox télécharge
            """),
        [T.UsageProfile] = (
            """
            usage: clairbox profile --box <ip[:port]> [--keep-open] [--keep-debugging] [--adb <path>]

            Connects (accept the connection on the TV if asked) and shows the model, the family, the home screen, whether a
            private DNS is possible and the tested model lists. Changes none of your settings. Network access is closed at
            the end, unless --keep-open is given (to chain with apply without turning debugging on again).
              --keep-open        leave network access open, only when everything succeeded
              --keep-debugging   close network access but leave USB debugging on
            """,
            """
            usage : clairbox profile --box <ip[:port]> [--keep-open] [--keep-debugging] [--adb <chemin>]

            Se connecte (acceptez sur la TV si elle le demande) et affiche le modèle, la famille, l'accueil, si un DNS privé
            est possible et les listes testées pour ce modèle. Ne change aucun de vos réglages. L'accès réseau est fermé à
            la fin, sauf avec --keep-open (pour enchaîner avec apply sans réactiver le débogage).
              --keep-open        laisse l'accès réseau ouvert, seulement si tout a réussi
              --keep-debugging   ferme l'accès réseau mais laisse le débogage USB activé
            """),
        [T.UsageApply] = (
            """
            usage: clairbox apply --box <ip[:port]> [choices] [--yes] [--skip-store] [--keep-open] [--keep-debugging] [--adb <path>]

            choices (at least one):
              --pack <id>        a pack: fewer-ads, essential
              --recipes <a,b>    recipes picked by hand (not with --pack)
              --home <id>        a new home screen recipe
              --dns <id>         a private DNS recipe (not with --dns-host)
              --dns-host <name>  a custom private DNS: the provider's DNS-over-TLS host name (dns.quad9.net)
              --player <id>      a player app

            Shows the plan, then asks [y/N] unless --yes is given. Without a terminal on input, --yes is required.
            A store app waits for you to install it with the TV remote, then press Enter (type s to skip);
            --skip-store skips them all.
            Network access is closed at the end, on errors and on Ctrl+C too; --keep-open leaves it open only when everything succeeded.
              --keep-debugging   close network access but leave USB debugging on
            """,
            """
            usage : clairbox apply --box <ip[:port]> [choix] [--yes] [--skip-store] [--keep-open] [--keep-debugging] [--adb <chemin>]

            choix (au moins un) :
              --pack <id>        un pack : fewer-ads, essential
              --recipes <a,b>    des recettes choisies à la main (pas avec --pack)
              --home <id>        une recette d'écran d'accueil
              --dns <id>         une recette de DNS privé (pas avec --dns-host)
              --dns-host <nom>   un DNS privé personnalisé : le nom d'hôte DNS-over-TLS du fournisseur (dns.quad9.net)
              --player <id>      une appli de lecture

            Affiche le plan, puis demande [o/N] sauf avec --yes. Sans terminal en entrée, --yes est obligatoire.
            Une appli du store attend que vous l'installiez avec la télécommande, puis appuyiez sur Entrée (s pour passer) ;
            --skip-store les passe toutes.
            L'accès réseau est fermé à la fin, même en cas d'erreur ou de Ctrl+C ; --keep-open ne le laisse ouvert que si tout a réussi.
              --keep-debugging   ferme l'accès réseau mais laisse le débogage USB activé
            """),
        [T.UsageUndo] = (
            """
            usage: clairbox undo --box <ip[:port]> [--yes] [--keep-open] [--keep-debugging] [--adb <path>]

            Puts back, newest first, every change the journal still holds for this box (made here or in the desktop app).
            Shows what will be put back, then asks [y/N] unless --yes is given. Without a terminal on input, --yes is
            required. Network access is closed at the end; --keep-open leaves it open only when everything succeeded.
            """,
            """
            usage : clairbox undo --box <ip[:port]> [--yes] [--keep-open] [--keep-debugging] [--adb <chemin>]

            Remet, du plus récent au plus ancien, tous les changements que le journal garde pour cette box (faits ici ou dans
            l'appli de bureau). Affiche ce qui va être remis, puis demande [o/N] sauf avec --yes. Sans terminal en entrée,
            --yes est obligatoire. L'accès réseau est fermé à la fin ; --keep-open ne le laisse ouvert que si tout a réussi.
            """),
        [T.UsageClose] = (
            """
            usage: clairbox close --box <ip[:port]> [--keep-debugging] [--adb <path>]

            Closes network debugging on the box and checks from this computer that the port is closed.
              --keep-debugging   leave USB debugging on
            """,
            """
            usage : clairbox close --box <ip[:port]> [--keep-debugging] [--adb <chemin>]

            Ferme le débogage réseau de la box et vérifie depuis cet ordinateur que le port est fermé.
              --keep-debugging   laisse le débogage USB activé
            """),
        [T.ErrUnknownCommand] = ("Unknown command: {0}", "Commande inconnue : {0}"),
        [T.ErrUnknownOption] = ("Unknown option for '{0}': {1}", "Option inconnue pour '{0}' : {1}"),
        [T.ErrMissingValue] = ("{0} needs a value.", "{0} attend une valeur."),
        [T.ErrMissingBox] = ("--box <ip[:port]> is required.", "--box <ip[:port]> est obligatoire."),
        [T.ErrBadBox] = ("Not an address: {0} (expected 192.168.1.20 or 192.168.1.20:5555).", "Ce n'est pas une adresse : {0} (attendu 192.168.1.20 ou 192.168.1.20:5555)."),
        [T.ErrUnexpectedArgument] = ("Unexpected argument: {0}", "Argument inattendu : {0}"),
        [T.ErrPackAndRecipes] = ("--pack and --recipes cannot be combined.", "--pack et --recipes ne se combinent pas."),
        [T.ErrDnsAndHost] = ("--dns and --dns-host cannot be combined.", "--dns et --dns-host ne se combinent pas."),
        [T.ErrBadDnsHost] = (
            "Not a DNS-over-TLS host name ({0}): type the provider's host name, for example dns.quad9.net, not an address or a URL.",
            "Ce n'est pas un nom d'hôte DNS-over-TLS ({0}) : saisissez le nom d'hôte du fournisseur, par exemple dns.quad9.net, pas une adresse ni une URL."),
        [T.ErrNothingChosen] = ("Choose something to apply: --pack, --recipes, --home, --dns, --dns-host or --player.", "Choisissez quoi appliquer : --pack, --recipes, --home, --dns, --dns-host ou --player."),
        [T.ErrUnknownChoice] = ("The catalog has no {0} '{1}'. Available: {2}", "Le catalogue n'a pas de {0} '{1}'. Disponibles : {2}"),
        [T.ErrNeedYes] = (
            "Nothing was changed: input is not a terminal, so the plan cannot be confirmed. Add --yes to apply without asking.",
            "Rien n'a été changé : l'entrée n'est pas un terminal, le plan ne peut pas être confirmé. Ajoutez --yes pour appliquer sans demander."),
        [T.ErrCatalog] = ("The catalog was refused: {0}", "Le catalogue a été refusé : {0}"),
        [T.PreviewCatalog] = ("Preview build: the catalog is not signed.", "Version de prévisualisation : le catalogue n'est pas signé."),
        [T.ErrAdbUnavailable] = ("Cannot get adb: {0}", "adb est introuvable : {0}"),
        [T.ErrAdbMissingFile] = ("Cannot start adb ({0}).", "Impossible de démarrer adb ({0})."),
        [T.ToolsDownloading] = ("Downloading Google's platform-tools (adb), checked against Google's checksum...", "Téléchargement des platform-tools de Google (adb), vérifiés avec la somme de contrôle de Google..."),
        [T.ToolsReady] = ("adb ready (platform-tools {0}).", "adb prêt (platform-tools {0})."),
        [T.Scanning] = ("Looking for boxes on the home network...", "Recherche de box sur le réseau local..."),
        [T.FoundNone] = (
            "No box found. Turn on network debugging on the TV, or pass its address with --box.",
            "Aucune box trouvée. Activez le débogage réseau sur la TV, ou donnez son adresse avec --box."),
        [T.FoundCount] = ("{0} box(es) found:", "{0} box trouvée(s) :"),
        [T.FoundPairing] = ("pairing screen open: needs a 6-digit code (adb pair), not supported by this command line", "écran d'appairage ouvert : demande un code à 6 chiffres (adb pair), non géré par cette ligne de commande"),
        [T.FoundWireless] = ("wireless debugging", "débogage sans fil"),
        [T.FoundPort] = ("network debugging (port 5555)", "débogage réseau (port 5555)"),
        [T.Connecting] = ("Connecting to {0}...", "Connexion à {0}..."),
        [T.ConnectFailed] = ("Cannot connect to {0}: {1}", "Connexion impossible à {0} : {1}"),
        [T.AcceptOnTv] = (
            "Accept the connection on the TV: choose \"Always allow from this computer\" (or Allow). Waiting up to {0} s...",
            "Acceptez la connexion sur la TV : choisissez « Toujours autoriser cet ordinateur » (ou Autoriser). J'attends jusqu'à {0} s..."),
        [T.WaitingAccept] = ("  still waiting for the TV...", "  j'attends toujours la TV..."),
        [T.NotAccepted] = ("The connection was not accepted on the TV in time. Run the command again and accept on the TV.", "La connexion n'a pas été acceptée sur la TV à temps. Relancez la commande et acceptez sur la TV."),
        [T.Connected] = ("Connected to {0}.", "Connecté à {0}."),
        [T.ProfileModel] = ("Model: {0} ({1}), Android {2} (API {3})", "Modèle : {0} ({1}), Android {2} (API {3})"),
        [T.ProfileFamily] = ("Family: {0}", "Famille : {0}"),
        [T.ProfileHome] = ("Home screen: {0}", "Écran d'accueil : {0}"),
        [T.ProfilePrivateDns] = ("Private DNS possible: {0}", "DNS privé possible : {0}"),
        [T.ProfileLists] = ("Model lists: {0}", "Listes pour ce modèle : {0}"),
        [T.ProfileNone] = ("none", "aucune"),
        [T.ProfileSuspicion] = ("Worth checking: {0}", "À vérifier : {0}"),
        [T.SuspicionTestKeys] = ("built with public test keys", "construite avec des clés de test publiques"),
        [T.SuspicionAdbSecure] = ("accepts debugging without asking for permission", "accepte le débogage sans demander d'autorisation"),
        [T.SuspicionNoPlayStore] = ("no Google Play Store", "pas de Google Play Store"),
        [T.SuspicionAdbOpen] = ("network debugging was already open before Clairbox", "le débogage réseau était déjà ouvert avant Clairbox"),
        [T.UndoTitle] = ("To put back on {0}:", "À remettre sur {0} :"),
        [T.UndoConfirm] = ("Put these changes back? [y/N] ", "Remettre ces changements ? [o/N] "),
        [T.UndoDeclined] = ("Not confirmed: nothing was put back.", "Non confirmé : rien n'a été remis."),
        [T.ErrNeedYesUndo] = (
            "Nothing was put back: input is not a terminal, so the undo cannot be confirmed. Add --yes to undo without asking.",
            "Rien n'a été remis : l'entrée n'est pas un terminal, l'annulation ne peut pas être confirmée. Ajoutez --yes pour annuler sans demander."),
        [T.KeepOpenIgnored] = (
            "--keep-open is only honoured when everything succeeded: network access is closed anyway.",
            "--keep-open n'est respecté que si tout a réussi : l'accès réseau est fermé quand même."),
        [T.PlanTitle] = ("Plan for {0}:", "Plan pour {0} :"),
        [T.PlanDisableMany] = ("Turn off {0} services the box does not need (can be turned back on)", "Désactiver {0} services dont la box n'a pas besoin (réactivables)"),
        [T.PlanDisable] = ("Turn off {0}", "Désactiver {0}"),
        [T.PlanInstallApk] = ("Install {0} (downloaded from its publisher, checksum verified)", "Installer {0} (téléchargé chez son éditeur, somme de contrôle vérifiée)"),
        [T.PlanInstallStore] = ("Install {0} from the store, with the TV remote", "Installer {0} depuis le store, avec la télécommande"),
        [T.PlanOpenApp] = ("Open {0} on the TV", "Ouvrir {0} sur la TV"),
        [T.PlanDnsHost] = ("Use private DNS {0}", "Utiliser le DNS privé {0}"),
        [T.PlanDnsMode] = ("Turn on private DNS", "Activer le DNS privé"),
        [T.PlanSetting] = ("Set {0} to {1}", "Régler {0} sur {1}"),
        [T.PlanCheckInternet] = ("Check that the box still reaches the Internet (undone if not)", "Vérifier que la box accède encore à Internet (annulé sinon)"),
        [T.PlanEmpty] = ("Nothing to do on this box: the choices do not apply to it.", "Rien à faire sur cette box : les choix ne la concernent pas."),
        [T.WarnLowStorage] = ("Less than 500 MB free: installs may fail.", "Moins de 500 Mo libres : les installations peuvent échouer."),
        [T.WarnLeftOut] = ("Some steps were left out because they do not apply to this box.", "Certaines étapes sont écartées car elles ne concernent pas cette box."),
        [T.WarnNoModelList] = ("No tested list exists for this model yet.", "Aucune liste testée n'existe encore pour ce modèle."),
        [T.Confirm] = ("Apply these changes? [y/N] ", "Appliquer ces changements ? [o/N] "),
        [T.ConfirmYes] = ("y|yes", "o|oui|y|yes"),
        [T.Declined] = ("Not confirmed: nothing was changed.", "Non confirmé : rien n'a été changé."),
        [T.Running] = ("Applying...", "Application..."),
        [T.ResultApplied] = ("  ok    {0}", "  ok    {0}"),
        [T.ResultSkipped] = ("  skip  {0} (nothing to do)", "  passé {0} (rien à faire)"),
        [T.ResultFailed] = ("  FAIL  {0}: {1}", "  ÉCHEC {0} : {1}"),
        [T.ResultDisabled] = ("  ok    {0} services turned off, {1} left as they were", "  ok    {0} services désactivés, {1} laissés tels quels"),
        [T.ResultOpened] = ("  ok    {0} opened on the TV", "  ok    {0} ouvert sur la TV"),
        [T.ResultOpenFailed] = ("  skip  {0} could not be opened", "  passé {0} n'a pas pu être ouvert"),
        [T.ResultInstalled] = ("  ok    {0} installed", "  ok    {0} installé"),
        [T.ResultPassed] = ("  skip  {0} not installed (skipped)", "  passé {0} non installé (ignoré)"),
        [T.DnsUndone] = ("  undone  the private DNS cut the Internet: previous setting put back", "  annulé  le DNS privé a coupé Internet : réglage précédent remis"),
        [T.WaitingStore] = (
            "The store page of {0} is open on the TV. Install it with the remote, then press Enter here (s + Enter to skip): ",
            "La page du store de {0} est ouverte sur la TV. Installez-la avec la télécommande, puis appuyez sur Entrée ici (s + Entrée pour passer) : "),
        [T.NotInstalledYet] = ("{0} is not installed yet.", "{0} n'est pas encore installé."),
        [T.RunDone] = ("Done.", "Terminé."),
        [T.RunStopped] = ("Stopped at a failed step.", "Arrêté sur une étape en échec."),
        [T.KeepChanges] = ("What was applied is kept. Put it back with 'clairbox undo --box {0}'.", "Ce qui a été appliqué est conservé. Remettez-le avec 'clairbox undo --box {0}'."),
        [T.UndoCount] = ("{0} change(s) to put back.", "{0} changement(s) à remettre."),
        [T.UndoNothing] = ("Nothing to put back for this box.", "Rien à remettre pour cette box."),
        [T.UndoDone] = ("{0} change(s) put back.", "{0} changement(s) remis."),
        [T.UndoFailed] = ("Not put back: {0}", "Non remis : {0}"),
        [T.Closing] = ("Closing network access...", "Fermeture de l'accès réseau..."),
        [T.Closed] = ("Network access is closed (checked from this computer).", "L'accès réseau est fermé (vérifié depuis cet ordinateur)."),
        [T.StillOpen] = (
            "Port(s) {0} still answer: turn network debugging off in the TV's developer options.",
            "Le(s) port(s) {0} répondent encore : désactivez le débogage réseau dans les options pour les développeurs de la TV."),
        [T.AlreadyClosed] = ("The box does not answer: network access is already closed.", "La box ne répond pas : l'accès réseau est déjà fermé."),
        [T.KeptOpen] = (
            "Network access was left open (--keep-open). Close it with 'clairbox close --box {0}'.",
            "L'accès réseau a été laissé ouvert (--keep-open). Fermez-le avec 'clairbox close --box {0}'."),
        [T.Interrupted] = ("Interrupted.", "Interrompu."),
        [T.ClosingPleaseWait] = ("Closing network access first, please wait...", "Fermeture de l'accès réseau d'abord, patientez..."),
        [T.Unexpected] = ("Unexpected error: {0}", "Erreur inattendue : {0}"),
        [T.FailFileNotVerified] = ("the downloaded file did not match the catalog (nothing installed)", "le fichier téléchargé ne correspond pas au catalogue (rien installé)"),
        [T.FailDownload] = ("download failed", "téléchargement impossible"),
        [T.FailProtected] = ("protected: Clairbox never turns this off", "protégé : Clairbox ne le désactive jamais"),
        [T.FailNotAllowed] = ("not on the list of allowed settings", "pas dans la liste des réglages autorisés"),
        [T.FailNotInStore] = ("not offered in this box's store", "pas proposé dans le store de cette box"),
        [T.FailNoStoreOnBox] = ("this box has no Google Play Store", "cette box n'a pas de Google Play Store"),
        [T.FailRefused] = ("the box refused: {0}", "la box a refusé : {0}"),
    };

    /// <summary>True when the user's language is French: the culture, else (invariant mode) the usual locale variables.</summary>
    public static bool IsFrench(CultureInfo culture, Func<string, string?>? environment = null)
    {
        if (culture.TwoLetterISOLanguageName == "fr")
        {
            return true;
        }

        if (culture.TwoLetterISOLanguageName != "iv")
        {
            return false;
        }

        environment ??= Environment.GetEnvironmentVariable;
        foreach (var name in new[] { "LC_ALL", "LC_MESSAGES", "LANG" })
        {
            if (environment(name) is { Length: > 0 } value)
            {
                return value.StartsWith("fr", StringComparison.OrdinalIgnoreCase);
            }
        }

        return false;
    }

    public static IEnumerable<T> Keys => Table.Keys;

    public static string Get(T key, bool french) => french ? Table[key].Fr : Table[key].En;

    public static string Format(T key, bool french, params object[] args) =>
        string.Format(CultureInfo.InvariantCulture, Get(key, french), args);
}
