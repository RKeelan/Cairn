# Cairn

Cairn is a shopping list for Android phones and Wear OS watches, to which AI agents can add items.

A household can share several shopping lists, which a [Supabase](https://supabase.com) project holds. On the phone, people add items, give them amounts, tick them off, and share each list. The watch shows the lists and ticks items off, and gets everything through the phone, so it needs no connection of its own.

On the phone, open the menu and choose “Shopping lists” to switch lists or create one. To share a list, select it and choose “Sharing” in the menu, then enter the other person's sign-in email address. Each list has its own members.

On the watch, tap the list name above the items to switch lists. The phone and watch remember their selections separately. Until you choose a list on the watch, it follows the phone's selection. You can switch between lists already on the device while offline.

## How it works

The phone app keeps copies of its lists in a Room database, changes them at once, and exchanges changes with the Supabase project when it can reach it: after each change, when Realtime reports a change made elsewhere, once a minute while the list is on screen, and each time the watch app opens. It keeps working without a connection and catches up when one returns.

The phone sends the watch its copies over the Wearable Data Layer when they change. A tick on the watch shows at once, and goes back to the phone as a data item of its own, which waits while the watch is out of range. While there is something to buy, the watch app stays on screen until 30 minutes after it last opened or an item was ticked, if it has permission to post notifications.

* An item is identified by its name, without regard to case or spacing, and where two changes to an item meet, the later one wins.
* Bought items stay on show after the needed ones, the most recently ticked first, so that a mistaken tick is easy to undo, and they are suggested when a name is typed.
* An item may have a quantity, a unit, both or neither. Common units, such as grams and cups, are written in one standard form.
* An item may have a store, picked from a list the phone app's settings keep, as it is added or when it is edited. The list can be arranged by store, or show one store's items alone, on the phone and the watch.
* People sign in with Google. A list is shared by adding a member's email address, and an account can start a list of its own only if the project's owner has invited it.

The apps never write to a table. They call functions that `supabase/migrations` defines along with the tables. [docs/data-model.md](docs/data-model.md) describes both.

An AI agent adds items through the same functions, signed in with an email-and-password account of its own. That account must be a member of the list, which a member arranges by sharing the list with its address.

## Layout

* `:core` is pure Kotlin on the JVM and never depends on Android. It holds the list and its operations, the exchange of changes with the server, and the Supabase client.
* `:link` is an Android library that both apps use: the list as the watch shows it, the ticks the watch sends back, the Data Layer that carries both, and the timer that times taps.
* `:phone` is the phone app, written with Compose and Material 3. Its `ui` package holds the screens, and the rest holds storage, sync, sign-in and the view model.
* `:wear` is the Wear OS app, written with Compose for Wear OS: one screen with the list, and a tile that shows the items still to buy. Its `ui` package holds the screen and the tile's layout, and the rest the state behind them.
* `:baselineprofile:phone` and `:baselineprofile:wear` generate each app's Baseline Profile on a device (see [docs/performance.md](docs/performance.md#baseline-profiles)). Neither ships in an app.
* `supabase/` is the Supabase project: its configuration, its migrations, and the seed data of the local stack.

Each app has two flavours. `prod` is the app in daily use, against a hosted Supabase project. `dev`, `com.rkeelan.cairn.dev`, installs alongside it and uses a Supabase stack running on the PC. The phone app and the watch app share an application ID, which the Data Layer requires.

## Build and run

The build needs JDK 17 or later and the Android SDK, found through `ANDROID_HOME` or a `local.properties` file with `sdk.dir`. The local Supabase stack needs [bun](https://bun.sh) and Docker.

Start the local Supabase stack:

```sh
bun install            # Installs the Supabase CLI, at the version package.json pins
bunx supabase start    # Starts the stack in Docker and applies the migrations and the seed data
bunx supabase db reset # Rebuilds the database from the migrations and the seed data, losing what was in it
bunx supabase stop
```

The stack listens on port 54321. A phone or an emulator reaches it at its own loopback address, once adb forwards the port:

```sh
adb reverse tcp:54321 tcp:54321
```

Install the dev flavour on the device `ANDROID_SERIAL` names, with `./gradlew :phone:installDevDebug` and `./gradlew :wear:installDevDebug`, or their release builds with `:phone:installDevRelease` and `:wear:installDevRelease`. The watch app needs a watch paired with the phone.

The dev flavour's sign-in screen offers two accounts, which the stack makes on first use. `supabase/seed.sql` invites the first, `ada@example.com`, to start a list. The second, `ben@example.com`, gets a list only when the first shares one with it.

Without a keystore, builds are signed with the SDK's debug key, which is enough to build and run both apps. The phone app and the watch app must be signed with the same key to reach each other. [docs/publishing.md](docs/publishing.md#signing) covers Cairn's own key.

Other commands:

- `./gradlew check` lints with ktlint and Android Lint, runs the unit tests, and fails if they cover less than 75% of the measured code in any module
- `./gradlew ktlintFormat` fixes formatting
- `./gradlew :core:integrationTest` runs the Supabase client against the local stack, which must be running
- `./gradlew :core:koverHtmlReport` and, for an Android module, `./gradlew :phone:koverHtmlReportDevDebug` write coverage reports under each module's `build/reports/kover`

## A hosted Supabase project

The prod flavour needs a Supabase project of your own.

* Create a project, then apply the migrations to it with `bunx supabase link` and `bunx supabase db push`.
* In Google Cloud, create an OAuth client of the web application type, and an Android client for the phone app's package name and signing certificate. In the Supabase dashboard, enable the Google provider under Authentication and give it the web client's ID.
* For AI agents, also enable the Email provider, and create each agent's account with a password.
* Invite the accounts that may start a list, in the dashboard's SQL editor: `insert into public.invited (email) values ('someone@example.com');`
* Give the build the project's URL, its publishable key and the web client's ID, as Gradle properties kept outside the repository, such as in `~/.gradle/gradle.properties`:

```properties
cairn.supabaseUrl=https://<project>.supabase.co
cairn.supabaseKey=<the publishable key>
cairn.googleClientId=<the web client's ID>
```

Without those properties the prod flavour still builds, against a placeholder address, and offers no way to sign in.

Supabase pauses a project on its free plan after a week without activity. A request a day from anywhere keeps one awake.

## Documents

- [docs/data-model.md](docs/data-model.md): the tables and functions.
- [docs/appearance.md](docs/appearance.md): the icons and colours.
- [docs/performance.md](docs/performance.md): measuring speed, and generating the Baseline Profiles.
- [docs/publishing.md](docs/publishing.md): signing, publishing to Google Play, updates, and setting up Play.
