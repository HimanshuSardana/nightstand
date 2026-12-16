# nightstand for Android

Native Kotlin app (Jetpack Compose, Material 3 with dynamic color). Needs JDK 17+
and the Android SDK (`ANDROID_HOME` or `android/local.properties`).

```bash
cd android
./gradlew :app:installDebug    # plain debug build
```

## Wireless dev build with hot reload

On the phone: enable Developer options → **Wireless debugging** (Android 9+ for
hot reload; the app itself supports Android 8+). Pair once, then connect:

```bash
adb pair <phone-ip>:<pair-port>     # enter the pairing code from the phone
adb connect <phone-ip>:<debug-port> # port shown on the Wireless debugging screen
adb devices                         # confirm the phone is listed
```

Run with hot reload:

```bash
./gradlew :app:hotRun --console=plain
```

Then after each edit, in a second terminal:

```bash
./gradlew :app:reload
```

With multiple devices pick one via `ANDROID_SERIAL=<serial> ./gradlew :app:hotRun`.

Android hot reload is explicit-only (`--auto` is desktop-only) and limited to
method bodies: adding classes/lambdas, changing signatures, or editing resources
needs a restart (Ctrl-C, then `hotRun` again). `remember` state resets on every
reload, so keep state that must survive outside the composition (e.g. a ViewModel).

Alternative: Android Studio Otter 2025.2.1+ with the device connected over
wireless debugging gives automatic Live Edit on save.
