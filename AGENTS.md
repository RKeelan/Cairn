# AGENTS.md

Cairn is a shopping list for Android phones and Wear OS watches. `README.md` describes the modules and lists the commands.

## Commands

Before handing work off, run `./gradlew ktlintCheck` and the tests that cover the change. `./gradlew check` runs ktlint, all the unit tests, the coverage check and Android Lint, as CI does. `./gradlew ktlintFormat` fixes formatting.

CI also runs `./gradlew :core:integrationTest` against a local Supabase stack. Run it after changing anything in `supabase/` or in `SupabaseServer`.

Unit tests must cover at least 75% of the code Kover measures in each module. Left out of the measurement are the screens, which live in each app's `ui` package; the classes that only connect an app to Android or to the Data Layer, such as activities, services and `Link`; and the Supabase client, which the integration tests cover. The root `build.gradle.kts` lists them. Keep logic out of all of them, in `:core` where it can be, so that tests reach it.

The list the phone sends the watch, and the ticks the watch sends back, are in `link/src/main/kotlin/.../WatchList.kt`. A watch app and a phone app of different versions may meet, so add fields with defaults, and never rename or remove one.

`docs/appearance.md` specifies the icons and colours. Change it with each app's `ui/Theme.kt` and launcher icon.

## Speed

Every tap shows its result within 100 ms of the finger lifting, the long-standing limit for a response to feel instantaneous ([Nielsen](https://www.nngroup.com/articles/response-times-3-important-limits/)), at the 90th percentile. Scrolling keeps up with the display's frame rate, drawing each frame in time for its refresh. Both hold on a Pixel 10 Pro XL and a Pixel Watch 4, in a release build. `docs/performance.md` says how to measure them. Measure a change that could slow either.

A tap's time runs from the finger lifting to the commit of the frame that first draws its result, when Android hands the frame to the display, which shows it at its next refresh. The handlers of the taps `docs/performance.md` lists, under "Taps", call `interactions.start` with the tap's name, so that the app times them. A new tap in the activity's own window that changes what is shown does the same, and joins that list. The time ends at the next frame, so a tap changes the state the screen reads at once, on the main thread, as the view models do, and leaves slower work, such as writing to Room or sending to the phone, to follow.

## Supabase

`supabase/migrations` defines the tables and the functions the apps call, and `docs/data-model.md` describes them. Change the description with the tables. A change to a function's arguments or to what it returns changes `SupabaseServer` with it, and the fake server in `core/src/testFixtures`, which follows the same rules.

Run the CLI as `bunx supabase`, which uses the version `package.json` pins. `bunx supabase db reset` loses what the local stack holds, the accounts included. CI starts a local stack from the migrations and the seed data, and lints the database with `bunx supabase db lint`.

Never link to, push to, or otherwise change a hosted Supabase project without the maintainer's agreement.

## Emulators and devices

Always start an emulator with `-no-audio`, headless or not: without it the emulator opens an audio stream to the host, which makes the PC's speakers pop. Set `ANDROID_SERIAL` before any adb command, and never install on a physical device without the maintainer's agreement. Never publish to Google Play, or run anything else that talks to it, without the maintainer's agreement.

The dev flavour of the phone app reaches the local Supabase stack through `adb reverse tcp:54321 tcp:54321`. It logs failed syncs, and failures to reach the watch, under the tag `Cairn`: `adb logcat -s Cairn`. Both apps log the times of taps there too. The phone app also keeps each time it lost its session without the user signing out, and why, in a file that adb can read from any build: `adb shell cat /sdcard/Android/data/com.rkeelan.cairn/files/session-drops.txt` (`com.rkeelan.cairn.dev` for the dev flavour).

The watch app shows only what the phone app sends it, so testing it needs a phone and a watch that are paired. With emulators, that takes a phone emulator with the Play Store, signed in to a Google account and with Google's Wear OS app installed, and Android Studio's Device Manager to pair it with a watch emulator (Pair Wearable on the watch). An emulator made with `avdmanager` from a Play Store image says it has no Play Store until `PlayStore.enabled=yes` is set in its `config.ini`, and Android Studio will not pair it until then. Turn audio off in an emulator's `config.ini` (`hw.audioInput = no` and `hw.audioOutput = no`), since Android Studio starts emulators without `-no-audio`. A watch emulator left on dims into ambient mode, where a tap only wakes it: `adb shell svc power stayon true` keeps it awake.

## Public repository

Treat everything in this repository as public: files, commit messages, branch and tag names, and the text of issues, pull requests, reviews and releases. Write all of it for any developer, never to or about a particular person, and keep the developer's private information out of it:

- No paths from the developer's PCs. Write paths relative to the repository, or with placeholders such as `<root>`, `~` and `%LOCALAPPDATA%`.
- No machine names, tailnet names, or addresses on the developer's network.
- No email addresses.
- No names of the developer's family, friends or colleagues, and nothing about where the developer lives or works.
- No personal files, images or screenshots. Test data is made up or generated by the tests.
- No keys, tokens, passwords or signing material.
- No working material: no inline review notes, agent plans, state files or handoffs. Open questions and planned work go in issues.

## Dependency Policy

All dependencies and Gradle plugins are pinned to exact versions in `gradle/libs.versions.toml`, and the build fails on a dynamic or changing version. The Supabase CLI is pinned in `package.json`, and GitHub Actions are pinned to commit SHAs. Do not use version ranges. Dependabot handles upgrades.
