# Dawn
Minimal Android launcher in plain Java, no libraries. Android 8 and later.

Text or icon home screen, app search with a calculator, swipe gestures, widgets, and a new wallpaper every day from a collection of about 2,500.

- Build: `gradle assembleRelease` or open in Android Studio (Gradle 8.11 or later, Android SDK 35).
- `dawn.keystore` and `keystore.properties` sign the app and are deliberately not in this repository. Keep them private and backed up: updates only install over the app if signed with them. Without them the release build is unsigned.
- `app/src/main/assets/index.txt` is the wallpaper list: one per line, key and title separated by a tab. The first letter is the source: `p` Picsum/Unsplash, `a` Art Institute of Chicago, `n` NASA. Minimal ones are drawn by `Minimal.java`.
