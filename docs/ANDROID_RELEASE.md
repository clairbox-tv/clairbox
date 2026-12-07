# Android release (Google Play edition)

The phone app (`android/`) has two flavors: `play` (applicationId `tv.clairbox.android`, published on Google Play) and
`full` (sideloaded, `tv.clairbox.android.full`). This document covers the Play edition. The desktop release process is
in [RELEASE.md](RELEASE.md).

The Play edition is published as an Android App Bundle (AAB) signed with an **upload key** kept by the maintainer.
Google re-signs the app for users with the **app signing key** it holds (Play App Signing). The upload key never
enters the repository, CI or any GitHub secret.

## Version

The only place to change: `appVersionName` at the top of `android/app/build.gradle.kts`, `MAJOR.MINOR.PATCH`.
The build derives `versionCode = MAJOR × 10000 + MINOR × 100 + PATCH` (1.0.0 → 10000, 1.2.3 → 10203) and refuses a
version that does not have this shape, or whose MINOR or PATCH is above 99. Each upload to Google Play needs a higher
`versionCode` than the previous one, so bump `appVersionName` for every upload, even to a test track.

## One-time setup

### 1. Create the upload key

You need a JDK (17 or later) for `keytool`. Create the keystore **outside the repository**, for example in a
`clairbox-keys` folder of your home directory:

```
mkdir ~/clairbox-keys
keytool -genkeypair -v -storetype PKCS12 -keystore ~/clairbox-keys/clairbox-upload.jks -alias clairbox-upload -keyalg RSA -keysize 4096 -validity 10000
```

On Windows (PowerShell), use `$HOME\clairbox-keys\clairbox-upload.jks`.

`keytool` asks for a password and a name (any name: it is not shown to users). With a PKCS12 keystore the key password
is the same as the keystore password.

Keep **two backups** of `clairbox-upload.jks` and of its password, out of the computer (password manager, encrypted
USB drive). If the upload key is lost or leaked, the app is not lost thanks to Play App Signing: the account owner asks
for an upload key reset in Play Console (**Test and release > App integrity > Play app signing**), which takes a few
days.

### 2. Tell the build where the key is

Either create `android/keystore.properties` (ignored by git, see `android/.gitignore`):

```
storeFile=/home/you/clairbox-keys/clairbox-upload.jks
storePassword=the-password
keyAlias=clairbox-upload
keyPassword=the-password
```

On Windows, write the path with forward slashes: `storeFile=C:/Users/you/clairbox-keys/clairbox-upload.jks`
(a backslash is an escape character in a `.properties` file). A relative path is relative to `android/`.

Or set environment variables, which fill any value missing from the file:

```
CLAIRBOX_UPLOAD_STORE_FILE      path of the .jks file
CLAIRBOX_UPLOAD_STORE_PASSWORD
CLAIRBOX_UPLOAD_KEY_ALIAS       clairbox-upload
CLAIRBOX_UPLOAD_KEY_PASSWORD
```

With none of these values, release builds are **unsigned** (that is what CI builds). With only some of them, the build
fails and lists what is missing, so an unsigned bundle is never produced by mistake.

Never commit `keystore.properties`, a `.jks` file or a password; never add them to GitHub secrets either.

### 3. Android SDK on the PC

Install Android Studio, or the Android command line tools, with the SDK platform of `compileSdk` (36). Gradle finds
the SDK through `ANDROID_HOME`, or through `sdk.dir` in `android/local.properties` (also ignored by git; Android
Studio writes it when you open the `android` folder).

### 4. Create the app in Play Console and enrol in Play App Signing

1. In Play Console (organization account), **Create app**: name `Clairbox`, default language English (United States),
   App, Free. Accept the declarations.
2. Fill the store listing and the **App content** forms with [android/PLAY_LISTING.md](android/PLAY_LISTING.md):
   privacy policy URL, app access, ads, content rating, target audience, data safety, government apps, financial
   features, health.
3. Play App Signing is mandatory for new apps. When you create the first release, keep the default **Use a
   Google-generated key** (Google holds the app signing key). The key that signs the first uploaded bundle becomes
   the upload key registered for the app: upload a bundle signed with `clairbox-upload`.
4. After the first upload, **Test and release > App integrity > Play app signing** shows the SHA-256 fingerprints of
   both keys. Compare the upload key with yours:
   `keytool -list -v -keystore ~/clairbox-keys/clairbox-upload.jks -alias clairbox-upload`.

## Build the signed bundle

From the commit to release (see the checklist below), in `android/`:

```
./gradlew :app:bundlePlayRelease          # Windows: gradlew.bat :app:bundlePlayRelease
```

The signed bundle is `android/app/build/outputs/bundle/playRelease/app-play-release.aab`. Check its signature:

```
keytool -printcert -jarfile app/build/outputs/bundle/playRelease/app-play-release.aab
```

It must show the `clairbox-upload` certificate. The bundle carries the R8 mapping file, so Play Console de-obfuscates
crash reports by itself.

The release build is shrunk by R8 (rules in `android/app/proguard-rules.pro`). CI builds the same unsigned bundle on
every change (`android-app` job, artifact `clairbox-android-play-release-unsigned`), so R8 problems show there first.
R8 problems that only appear at run time do not show in CI: that is why the checklist asks for a test of the release
build on a real box.

## Release checklist

1. **Bump the version**: set `appVersionName` in `android/app/build.gradle.kts` through a pull request (for example
   `1.0.0`). Update the "What's new" text.
2. **Catalog**: if `catalog/` changed, it must be signed again (`docs/CATALOG_SIGNING.md`); the tests fail otherwise.
   The app always ships the catalog of the commit it is built from.
3. **CI green** on the merge commit, including the `android-app` job (debug builds, unit tests, release bundle with
   R8, `lintPlayRelease`).
4. **Build the signed bundle** on your PC from that merge commit (`git checkout <commit>`, clean working tree).
5. **Test the release build on a real box** before any production rollout: upload the bundle to the **Internal
   testing** track, install it from Google Play on a phone, and on a TV box with debugging on: find the box, connect,
   pair with a code (Android 11 or later), apply a change, undo everything, close access. These steps go through
   BouncyCastle (pairing and TLS) and kotlinx.serialization (catalog and journal), the parts most exposed to R8.
6. **Promote** the release to Production (staged rollout if you like), with the release notes.
7. **Tag** the merge commit:
   `git tag -a android-v1.0.0 -m "Clairbox Android 1.0.0" && git push origin android-v1.0.0`.
   Android tags start with `android-v`: they do not start the desktop **Release** workflow, which runs on `v*` tags.

## Later

- A GitHub release of the `full` flavor (signed APK for sideloading, with `SHA256SUMS.txt` and provenance like the
  desktop app) is not set up yet. It will need its own signing key, distinct from the Play upload key.
