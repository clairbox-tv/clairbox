<p align="center"><img src="docs/images/clairbox-logo.png" width="360" alt="Clairbox"></p>

<p align="center">
  <a href="../../releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/clairbox-tv/clairbox?label=release"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue"></a>
  <img alt="Windows, macOS, Linux" src="https://img.shields.io/badge/platform-Windows%20%7C%20macOS%20%7C%20Linux-informational">
  <img alt="8 languages" src="https://img.shields.io/badge/languages-8-success">
  <a href="../../actions/workflows/ci.yml"><img alt="CI" src="https://github.com/clairbox-tv/clairbox/actions/workflows/ci.yml/badge.svg"></a>
</p>

<h3 align="center">Moins de pubs sur l'accueil de votre TV. Gratuit, open source, et tout se défait.</h3>

<p align="center">
  <a href="../../releases/latest"><b>Télécharger pour Windows, macOS ou Linux</b></a> ·
  <a href="#2-préparer-votre-box-une-seule-fois">Préparer votre box</a> ·
  <a href="#appareils-testés-ajouter-le-vôtre">Ajouter votre modèle de TV</a> ·
  <a href="README.md">English</a>
</p>

<p align="center"><img src="docs/images/clairbox-demo.gif" width="860" alt="Clairbox : trouver la box, autoriser l'ordinateur, choisir, vérifier et lancer"></p>

# Clairbox

Configurez une box Android TV, Google TV ou Fire TV depuis votre ordinateur (Windows, macOS ou Linux), sans ligne de commande : moins de pubs
sur l'accueil, les applis de votre choix, et tout se défait.

- **Sans root, rien n'est désinstallé** : les applis sont seulement désactivées, et **Tout annuler** remet la box comme avant.
- **Des listes testées par la communauté pour 456 modèles de TV et de box** (issues de [CleanYourTV](https://github.com/Gathin23/cleanyourtv)).
- **Aucune télémétrie, aucun compte**, un catalogue signé par le mainteneur, et aussi une **ligne de commande**.
- En **English, Français, Español, Deutsch, العربية, 简体中文, Português (Brasil), Русский**.

> **Version 1.0.** Windows, macOS et Linux. Testée sur émulateurs (Android TV 9, Google TV 14, Android TV 16), une Xiaomi
> Mi Box 3 et un Fire TV Stick 4K Max 2e génération. Le catalogue est signé par le mainteneur : l'appli refuse un
> catalogue modifié par quelqu'un d'autre.

- [Ce que fait Clairbox](#ce-que-fait-clairbox)
- [1. Télécharger Clairbox](#1-télécharger-clairbox)
- [2. Préparer votre box (une seule fois)](#2-préparer-votre-box-une-seule-fois)
  - [Fire TV](#fire-tv)
  - [Google TV](#google-tv)
  - [Android TV 12 ou plus récent](#android-tv-12-ou-plus-récent)
  - [Android TV 9 à 11 (Mi Box 3, Mi Box S…)](#android-tv-9-à-11-mi-box-3-mi-box-s)
- [3. Utiliser Clairbox](#3-utiliser-clairbox)
- [4. Tout annuler](#4-tout-annuler)
- [Problèmes fréquents](#problèmes-fréquents)
- [Appareils testés, ajouter le vôtre](#appareils-testés-ajouter-le-vôtre)
- [Compiler et lancer Clairbox vous-même (Windows, macOS, Linux, ligne de commande)](#compiler-et-lancer-clairbox-vous-même)

## Ce que fait Clairbox

Un assistant en 5 étapes :

1. **Trouver la box** sur le réseau de la maison.
2. **Autoriser ce PC** sur la TV.
3. **Choisir un pack** :
   - *Moins de pubs* désactive les applis de pub et de pistage listées pour votre modèle exact (listes testées par la
     communauté CleanYourTV). Il ne touche jamais à ce qui ouvre l'accueil, les entrées TV ou les Paramètres.
   - *Essentiel* ajoute quelques applis utiles (VLC, un gestionnaire de fichiers), depuis le store de la box.
   - En option : un autre écran d'accueil (Projectivy), un DNS chiffré qui filtre pubs et pisteurs (AdGuard ou
     Cloudflare sécurité), désactivé par défaut.
4. **Choisir un lecteur** parmi des fiches qui les comparent sur les mêmes critères.
5. **Vérifier et lancer.** Chaque changement est affiché avant d'être fait.

Ce que Clairbox ne fait **jamais** : pas de root, pas de désinstallation d'applis système, pas de commande libre
(seulement une liste fermée d'actions), pas de télémétrie, et aucune adresse de liste de lecture, de serveur ou de
portail dans son catalogue.

## 1. Télécharger Clairbox

Sur la page [Releases](../../releases), téléchargez le fichier de votre système et `SHA256SUMS.txt` :

| Système | Appli (fenêtre) | Ligne de commande |
|---|---|---|
| Windows | `Clairbox-v<version>-win-x64.exe` | `clairbox-cli-v<version>-win-x64.zip` |
| macOS, puce Apple (M1 et suivantes) | `Clairbox-v<version>-osx-arm64.tar.gz` | `clairbox-cli-v<version>-osx-arm64.tar.gz` |
| macOS, Intel | `Clairbox-v<version>-osx-x64.tar.gz` | `clairbox-cli-v<version>-osx-x64.tar.gz` |
| Linux (x86-64) | `Clairbox-v<version>-linux-x64.tar.gz` | `clairbox-cli-v<version>-linux-x64.tar.gz` |

- **Vérifier le fichier** (facultatif) : `Get-FileHash .\Clairbox-*.exe` dans PowerShell, ou `shasum -a 256 <fichier>`
  sous macOS et Linux, doit donner l'empreinte de `SHA256SUMS.txt`.
- **Windows** : double-cliquez sur l'exe, rien à installer. Il n'est pas encore signé : SmartScreen affiche
  « Windows a protégé votre ordinateur ». Cliquez **Informations complémentaires**, puis **Exécuter quand même**.
- **macOS** : dans le Terminal, `tar -xzf Clairbox-*.tar.gz`, `cd Clairbox`, `xattr -dr com.apple.quarantine .` puis
  `./Clairbox`. L'appli n'est pas notarisée par Apple : sans la ligne `xattr`, macOS refuse de l'ouvrir. La compiler
  vous-même (plus bas) évite cette étape.
- **Linux** : `tar -xzf Clairbox-*.tar.gz`, puis `./Clairbox/Clairbox`. Pour le chinois et l'arabe, installez les polices Noto si elles manquent.
- **Ligne de commande avec Homebrew** (macOS et Linux) : `brew install clairbox-tv/tap/clairbox`, puis `clairbox --help`.

## 2. Préparer votre box (une seule fois)

Clairbox parle à la box par le **débogage ADB**, un réglage caché dans les **Options pour les développeurs**. Le
même guide est dans l'appli (première étape, « Préparer votre box ») : choisissez votre appareil, il affiche le
chemin exact.

Dans tous les cas, le PC et la box doivent être **sur le même réseau** (même box internet, en Wi-Fi ou en câble).

### Fire TV

Fire TV Stick, Fire TV Cube, TV Fire TV (Fire OS 7 et 8). Testé sur Fire TV Stick 4K Max 2e gén., Fire OS 8.1.8.5.

1. **Maintenez la touche Accueil** de la télécommande, puis choisissez **Paramètres**.
2. Ouvrez **Ma Fire TV**, puis **À propos**.

   ![Paramètres du Fire TV, Ma Fire TV sélectionné](docs/images/fire-tv-settings-my-fire-tv.png)

   ![Ma Fire TV : À propos, puis Options pour les développeurs une fois activé](docs/images/fire-tv-my-fire-tv-about.png)

3. Sélectionnez la **première ligne** (**Fire TV** sur Fire OS 8, le nom de l'appareil sur Fire OS 7) et appuyez
   **7 fois sur OK**, jusqu'au message indiquant que vous êtes développeur.

   ![À propos, première ligne « Fire TV »](docs/images/fire-tv-about-first-line.png)

4. Faites **Retour** : **Options pour les développeurs** apparaît dans Ma Fire TV. Ouvrez-le.
5. Sélectionnez **Débogage ADB** pour qu'il affiche **ACTIVÉ**, puis confirmez.

   ![Débogage ADB : ACTIVÉ](docs/images/fire-tv-adb-debugging.png)

> Si un **code PIN Prime Video** est demandé à l'ouverture de Ma Fire TV, c'est le contrôle parental : tapez votre
> code.

### Google TV

Chromecast avec Google TV, Google TV Streamer, TV Google TV (Sony, TCL, Hisense…).

1. Sur l'accueil, sélectionnez l'**icône d'engrenage** en haut à droite, puis **Système**.
2. Ouvrez **À propos**, sélectionnez **Build Android TV** (tout en bas) et appuyez **7 fois sur OK**, jusqu'au
   message « Vous êtes désormais développeur ! ».

   ![Système, puis À propos](docs/images/google-tv-system-about.png)

3. Faites **Retour** : dans **Système**, ouvrez **Options pour les développeurs**.

   ![Options pour les développeurs](docs/images/google-tv-developer-options.png)

4. Activez **Débogage USB** : il autorise aussi la connexion par le réseau. Le **Débogage sans fil** marche aussi :
   Clairbox demande alors le code d'association à 6 chiffres affiché sur la TV.

   ![Débogage USB et Débogage sans fil](docs/images/google-tv-usb-wireless-debugging.png)

### Android TV 12 ou plus récent

Box et TV Android TV sous Android 12 ou plus récent, sans l'accueil Google TV.

1. Ouvrez **Paramètres**, puis **Préférences relatives à l'appareil**.
2. Ouvrez **À propos**, sélectionnez **Build Android TV** (tout en bas) et appuyez **7 fois sur OK**, jusqu'au
   message « Vous êtes désormais développeur ! ».

   ![À propos, Build Android TV](docs/images/android-tv-12-about-build.png)

3. Faites **Retour** : dans **Préférences relatives à l'appareil**, ouvrez **Options pour les développeurs**.
4. Activez **Débogage USB**. Si votre box propose le **Débogage sans fil**, il marche aussi (code d'association à
   6 chiffres).

### Android TV 9 à 11 (Mi Box 3, Mi Box S…)

Xiaomi Mi Box 3, Mi Box S (1re génération) et la plupart des box Android TV sous Android 9, 10 ou 11.

1. Ouvrez **Paramètres**, puis **Préférences relatives à l'appareil**.
2. Ouvrez **À propos**, sélectionnez **Build** (tout en bas) et appuyez **7 fois sur OK**, jusqu'au message
   « Vous êtes désormais développeur ! ».

   ![À propos, Build](docs/images/android-tv-9-about-build.png)

3. Faites **Retour** : dans **Préférences relatives à l'appareil**, ouvrez **Options pour les développeurs**
   (vers le bas de la liste).
4. Activez **Débogage USB**. Sur certaines box, il s'appelle **Débogage réseau** ou **Débogage ADB**.

   ![Débogage USB](docs/images/android-tv-9-usb-debugging.png)

> Les captures Google TV et Android TV viennent des émulateurs officiels de Google, en anglais. Les noms en gras
> ci-dessus sont ceux de l'interface en français, repris des traductions d'Android.

## 3. Utiliser Clairbox

1. **Préparer** : au premier lancement, Clairbox télécharge `adb`, l'outil officiel de Google, depuis
   dl.google.com, et le vérifie.
2. **Trouver la box** : cliquez **Chercher sur le réseau** et choisissez votre box dans la liste. Si elle n'apparaît
   pas, tapez son adresse IP (Fire TV : Ma Fire TV > À propos > Réseau ; Android TV : Paramètres > Réseau et Internet,
   puis votre réseau). Le guide « Préparer votre box » de la partie 2 est aussi sur cet écran.

   ![Étape 1 : trouver la box, avec le guide Fire TV](docs/images/app-1-find-box-fr.png)

3. **Autoriser ce PC** : cliquez **Se connecter**, puis regardez la TV. Sur « **Autoriser le débogage USB ?** »,
   cochez **Toujours autoriser sur cet ordinateur**, puis **OK**.

   ![Étape 2 : autoriser cet ordinateur](docs/images/app-2-allow-fr.png)

4. **Choisir un pack**, puis **un lecteur** (ou aucun). Rien n'est modifié sur la box avant la dernière étape.

   ![Étape 3 : pack, écran d'accueil et DNS chiffré](docs/images/app-3-choose-fr.png)
   ![Étape 4 : comparaison des lecteurs](docs/images/app-4-player-fr.png)

5. **Vérifier et lancer** : le résumé liste chaque changement. Pour une appli du store, Clairbox ouvre sa page sur la
   TV et vous l'installez avec la télécommande, puis vous confirmez dans Clairbox.

   ![Étape 5 : vérifier et lancer](docs/images/app-5-check-and-run-fr.png)

6. **Terminer et fermer l'accès** : laissez cochée **Désactiver aussi le débogage sur la TV (recommandé)**. Clairbox ferme l'accès
   réseau à la box et vérifie depuis le PC qu'il est bien fermé.

## 4. Tout annuler

- Les applis sont **désactivées**, jamais désinstallées, et chaque réglage est sauvegardé avant d'être changé.
- Chaque changement est noté dans un journal sur votre PC **avant** d'être envoyé à la box. **Tout annuler** le
  rejoue à l'envers, même après un plantage.
- Pour annuler plus tard : réactivez le débogage sur la box (partie 2), relancez Clairbox **sur le même PC**,
  connectez-vous, puis **Tout annuler**. Le journal est dans `%LOCALAPPDATA%\Clairbox` (Windows),
  `~/Library/Application Support/Clairbox` (macOS) ou `~/.local/share/clairbox` (Linux) : gardez ce PC, ou copiez
  ce dossier.
- Ce que vous changez vous-même ensuite (réglages d'une appli, comptes) n'est pas suivi. En dernier recours, une
  réinitialisation d'usine de la box remet tout comme au premier jour.

## Problèmes fréquents

| Problème | Solution |
|---|---|
| « Aucune box trouvée » | Vérifiez que le débogage est activé (partie 2), que la box est allumée (pas en veille) et sur le même réseau que le PC. Tapez son adresse IP à la main. |
| « La TV n'a pas encore autorisé cet ordinateur » | La fenêtre « Autoriser le débogage USB ? » est passée trop vite : cliquez à nouveau **Se connecter** et regardez la TV. |
| « Connexion refusée » | Le débogage a été coupé (souvent après un redémarrage ou une mise à jour). Réactivez-le, puis réessayez. |
| SmartScreen bloque le fichier | **Informations complémentaires** > **Exécuter quand même**. Le fichier n'est pas encore signé. |
| DNS chiffré « Pas proposé sur cette box » | Normal sur un Fire TV non testé et sous Android 8 ou moins. Le Fire TV Stick 4K Max 2e gén. est testé et le propose. |
| Fire TV : l'accueil Amazon revient avec la touche Accueil | Sur Fire OS 8, Amazon ne laisse pas remplacer l'accueil par la touche Accueil. Projectivy s'ouvre depuis la liste des applis. |
| Une mise à jour a réactivé une appli ou un réglage | Relancez Clairbox et refaites le même pack. |

## Appareils testés, ajouter le vôtre

Les résultats par modèle sont dans [devices/](devices). Pour ajouter votre box, suivez
[devices/README.md](devices/README.md) : un rapport de l'outil de test, quelques captures, et une pull request avec
le modèle **Add a device**.

## Compiler et lancer Clairbox vous-même

Vous préférez ne pas lancer un exe téléchargé, ou vous êtes sur Mac ou Linux ? Compilez Clairbox depuis son code
source. C'est gratuit et ça prend une dizaine de minutes la première fois. Un programme compilé sur votre propre
ordinateur n'affiche ni l'avertissement SmartScreen (Windows) ni le blocage Gatekeeper (macOS).

### 1. Installer le SDK .NET 8

- **Windows** : dans PowerShell, `winget install Microsoft.DotNet.SDK.8`.
- **macOS** : téléchargez l'installeur **.NET 8 SDK** (Arm64 pour un Mac M1/M2/M3/M4, x64 pour un Mac Intel) sur
  [dotnet.microsoft.com/download/dotnet/8.0](https://dotnet.microsoft.com/download/dotnet/8.0).
- **Linux** : Ubuntu et Debian récents : `sudo apt install dotnet-sdk-8.0`. Fedora : `sudo dnf install dotnet-sdk-8.0`.
  Autres distributions : [instructions de Microsoft](https://learn.microsoft.com/dotnet/core/install/linux).

Fermez puis rouvrez le terminal, et vérifiez : `dotnet --list-sdks` doit afficher une ligne qui commence par `8.0`.

### 2. Récupérer le code source

- sur la page GitHub du projet, bouton vert **Code** > **Download ZIP**, puis décompressez-le ;
- ou avec Git : `git clone https://github.com/clairbox-tv/clairbox.git`

Ouvrez un terminal dans le dossier du code (celui qui contient `Clairbox.sln`). Sous Windows : dans l'Explorateur,
tapez `powershell` dans la barre d'adresse du dossier. Sous macOS et Linux : `cd chemin/vers/clairbox-tv`.

### 3. Lancer l'appli (fenêtre)

```
dotnet run --project src/Clairbox.Desktop -c Release
```

La première fois, .NET télécharge ce dont il a besoin (une à deux minutes), puis la fenêtre de Clairbox s'ouvre.

- **Linux** : il faut une session graphique (X11, ou Wayland via XWayland). Pour le chinois et l'arabe, installez les
  polices Noto si elles manquent (`sudo apt install fonts-noto-core fonts-noto-cjk`). Linux sur ARM (Raspberry Pi)
  n'est pas pris en charge, ni par l'appli ni par la commande : Google ne fournit adb pour Linux qu'en x86_64 (Intel/AMD
  64 bits).
- **macOS** : la fenêtre s'ouvre comme une appli normale ; Cmd+Q ferme Clairbox et l'accès à la box.

### 4. Ou utiliser la ligne de commande

La commande `clairbox` fait la même chose que l'appli, sans fenêtre : pratique sur un Linux sans écran ou pour les
habitués du terminal. Mêmes protections : le plan est affiché et vous confirmez avant tout changement, tout est noté
dans le même journal que l'appli, et l'accès à la box est fermé à la fin, `profile` compris (même après Ctrl+C).
`undo` affiche aussi ce qu'il va remettre et demande avant de le faire. `--keep-open` (profile, apply, undo) ne laisse
l'accès ouvert que si tout a réussi, pour enchaîner les commandes.

```
dotnet run --project src/Clairbox.Cli -- find
dotnet run --project src/Clairbox.Cli -- profile --box 192.168.1.20
dotnet run --project src/Clairbox.Cli -- apply --box 192.168.1.20 --pack fewer-ads --dns-host dns.quad9.net
dotnet run --project src/Clairbox.Cli -- undo --box 192.168.1.20
dotnet run --project src/Clairbox.Cli -- close --box 192.168.1.20
```

`--help` après chaque commande liste ses options (`--home`, `--player`, `--dns`, `--yes`…). Pour avoir une commande
`clairbox` installée une fois pour toutes, publiez-la (remplacez `linux-x64` par `osx-arm64`, `osx-x64` ou
`win-x64`) :

```
dotnet publish src/Clairbox.Cli -c Release -r linux-x64 --self-contained true -o ~/clairbox
~/clairbox/clairbox --help
```

Sous Windows, dans PowerShell :

```
dotnet publish src/Clairbox.Cli -c Release -r win-x64 --self-contained true -o "$HOME\clairbox"
& "$HOME\clairbox\clairbox.exe" --help
```

### 5. Facultatif : fabriquer votre propre exe Windows

```
dotnet publish src/Clairbox.Desktop -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o publish
```

L'exe se trouve dans le dossier `publish`. C'est la même commande que celle des releases officielles ; son empreinte
SHA-256 peut quand même différer de celle publiée (la compilation n'est pas identique au bit près).

Pour les contributeurs : `dotnet test` lance tous les tests (Windows, macOS et Linux). Voir
[CONTRIBUTING.md](CONTRIBUTING.md), [docs/DEVICE_TESTS.md](docs/DEVICE_TESTS.md) et [docs/RELEASE.md](docs/RELEASE.md).

## Confiance et vie privée

- Clairbox n'a ni télémétrie, ni compte, ni statistiques. Il télécharge seulement `adb` de Google sur `dl.google.com` et
  les applis que vous choisissez, et parle à la box que vous avez choisie sur votre réseau. Le journal d'annulation
  reste sur votre ordinateur.
- Les fichiers de release ne sont pas signés. Pour vérifier ce que vous lancez : comparez l'empreinte SHA-256 avec
  `SHA256SUMS.txt`, vérifiez la provenance (`gh attestation verify <fichier> --repo clairbox-tv/clairbox`), ou
  [compilez Clairbox vous-même](#compiler-et-lancer-clairbox-vous-même).

## Licence

MIT, voir [LICENSE](LICENSE). Listes de modèles issues de CleanYourTV (MIT) : [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Clairbox n'est affilié ni à Google, ni à Amazon, ni à aucun fabricant de box.
