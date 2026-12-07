# Google Play graphics of the phone app

| File | Play Console field | Format |
| --- | --- | --- |
| `icon-512.png` | App icon | 512 x 512, 32-bit PNG, opaque |
| `feature-graphic-1024x500.png` | Feature graphic (English) | 1024 x 500, PNG without alpha |
| `feature-graphic-1024x500.fr.png` | Feature graphic (French) | 1024 x 500, PNG without alpha |

They are drawn by `make_store_graphics.py` from the brand tokens and the mark (Pillow and the Inter font, see the
script). After a brand change, run it again and commit the new images:

```
python3 docs/android/store/make_store_graphics.py
```

## Phone screenshots

The screenshots are not in git: they are drawn from the real screens by Paparazzi
(`android/app/src/storeScreenshots`), 1080 x 1920 px, dark theme, English and French. Run the **Android** workflow by
hand (Actions, Run workflow) and download the `clairbox-android-screenshots` artifact of its `android-screenshots` job;
the job also runs on pull requests that change `android/app`. Locally, with the Android SDK:

```
cd android
./gradlew :app:recordPaparazziPlayDebug --tests 'tv.clairbox.android.screenshots.*'
```

The images are written to `android/app/src/test/snapshots/images/` (ignored by git).
