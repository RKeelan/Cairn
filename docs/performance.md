# Performance

`AGENTS.md`, under "Speed", sets the targets for taps and scrolling, and the devices they hold on.

## Measuring speed

A debug build runs slower than a release build, so measure a release build. The commands below measure the dev flavour on the device `ANDROID_SERIAL` names; the phone app and the watch app share its package name, `com.rkeelan.cairn.dev`.

Measure only compiled code. `installDevRelease` installs each app's Baseline Profile beside the APK, so Android compiles the code it lists at install. An APK installed with `adb install` runs on the JIT until the device's background compilation gets to it, which makes it slower: the watch's scrolling once measured 8% janky uncompiled and under 1% compiled. To compile such an install at once:

```sh
adb shell cmd package compile -m speed-profile -f com.rkeelan.cairn.dev
adb shell dumpsys package dexopt | grep -A2 com.rkeelan.cairn.dev   # Shows status=speed-profile once compiled
```

### Taps

Each app times a tap from the finger lifting to the commit of the frame that shows its result, and logs it under the tag `Cairn`:

```
I Cairn   : interaction tick 12.3 ms
```

These taps are timed:

* In the phone app, ticking an item off or back on (`tick`), adding an item with the add button or a suggestion (`add`), choosing the list's order in the settings (`order`), choosing which store's items the list shows (`store`), picking the store that items are added at (`pick`), and going back to the list from the members or settings screen (`back`).
* In the watch app, ticking an item off or back on (`tick`), opening the list chooser (`lists`), selecting a list (`select_list`), and leaving the chooser with Back (`back`).

Taps in dialogs and menus, long presses and keys are not timed and log nothing; the comments on `InteractionTimer` in `:link` say why. A timed action started without a touch, as by a screen reader, logs `untimed` in place of a time.

Watch the log while tapping, by hand or with `adb shell input tap <x> <y>`, 20 times or more, and take the median and the 90th percentile of the times:

```sh
adb logcat -s Cairn
```

### Scrolling

Android counts the frames each app draws, and how long each took. Reset the counts, scroll, then read them:

```sh
adb shell dumpsys gfxinfo com.rkeelan.cairn.dev reset
# Scroll the list: by hand, with the crown on the watch, or with adb shell input swipe <x> <y1> <x> <y2> <milliseconds>
adb shell dumpsys gfxinfo com.rkeelan.cairn.dev
```

The report gives the frames rendered, the janky frames among them, which missed the display's refresh, and the 50th, 90th, 95th and 99th percentile times to draw a frame. Scrolling keeps up when no frames are janky and the percentiles stay under the refresh interval: 8.3 ms at 120 Hz, 16.7 ms at 60 Hz.

The counts cover everything drawn since the last reset, so reset before each measurement, wait a few seconds after starting the app before resetting, and leave the screen still apart from the scroll.

## Baseline Profiles

A Baseline Profile lists the classes and methods an app runs as it starts and in its common paths, so that Android compiles them ahead of time. Each app's profile is in its `src/main/generated/baselineProfiles`, and release builds of both flavours carry it. `:baselineprofile:phone` and `:baselineprofile:wear` generate them by running each app's dev flavour on a device; their generators' comments say what they do.

Generate them again after a change to what the apps run, such as a new screen or an upgrade of Compose. Each needs a device running Android 13 or later, and a list of more items than fill the screen:

* For the phone app, start the local Supabase stack and forward its port (see [Build and run](../README.md#build-and-run)), install the build the generator uses with `./gradlew :phone:installDevNonMinifiedRelease`, and sign in.
* For the watch app, pair the watch with that phone, so that it holds the list.

Then, with `ANDROID_SERIAL` naming the phone or the watch:

```sh
./gradlew :phone:generateBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
./gradlew :wear:generateBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

Without the property, the run uninstalls the app when it ends, which signs the phone app out and deletes its copy of the list.
