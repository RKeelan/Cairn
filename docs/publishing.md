# Publishing

The phone and the watch get the prod flavour from Google Play's internal testing tracks, which offer each release to the track's testers as soon as it is rolled out, without review. Both apps are one Play app, `com.rkeelan.cairn`; Play keeps the watch app's releases on the tracks of its Wear OS form factor.

## Signing

The Data Layer links the phone app and the watch app only when one key signs both, and Android installs a build over another only when they share a key. So every build of both apps, debug and release in both flavours, is signed with Cairn's one key, and a device moves between debug and release builds without an uninstall. Through Play App Signing, Play signs what it delivers with the same key, which is also the upload key, so a copy installed with adb and one installed from Play update each other without losing data.

Gradle reads the keystore's location and passwords from the first of these that exists, and otherwise signs with the SDK's debug key, as in CI:

* `keystore.properties` at the repository's root, which Git ignores, for that one checkout.
* `~/.android/cairn-keystore.properties`, which every checkout and worktree on the PC shares.

To create the keystore once, in `~/.android`, with the JDK's `keytool`:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v -keystore $HOME\.android\cairn.jks -alias cairn -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=<name>"
```

Then write `~/.android/cairn-keystore.properties`. A PKCS12 keystore, keytool's default, uses its password for the key too. Write `storeFile` as an absolute path with forward slashes, since a backslash is an escape in a properties file; a relative one is relative to the repository's root:

```properties
storeFile=C:/Users/<user>/.android/cairn.jks
storePassword=<the keystore's password>
keyAlias=cairn
keyPassword=<the keystore's password>
```

On another PC, copy the keystore into `~/.android` and write the properties file again.

A device holding builds signed with another key, such as the debug key, needs them uninstalled once: `adb uninstall com.rkeelan.cairn.dev` (or `com.rkeelan.cairn`) on the phone and the watch. Uninstalling deletes the phone app's copy of the list and its sign-in; the list itself stays in Supabase.

## Publishing a release

Cairn's version is Major.Minor.Revision, set as `cairn.version` in `version.properties` at the repository's root. Each part is at most 999. Both apps take it, and the comment in the root `build.gradle.kts` explains how it becomes each app's version code. Play accepts each version code only once, so each release needs a greater version than the last.

To publish, run `./scripts/publish.ps1` from a clean working tree. It builds the prod flavour's release App Bundle of each app, uploads them through the [Gradle Play Publisher](https://github.com/Triple-T/gradle-play-publisher) plugin as completed releases on the `internal` and `wear:internal` tracks, and tags the version `play/<version>`. The script's header comment lists what it checks before building, and where it takes the service account's key from. Only the prod flavour is published, and only the dev flavour is measured.

The two apps are uploaded one after the other, so if the second fails, the first is on Play at that version, and the next attempt needs a greater version. Should a version reach Play without its tag, the script lets it be published again, and Play refuses the upload: the plugin fails with "Version code is too low or has already been used".

### Credentials

The script uploads as a Google Cloud service account, whose JSON key it takes from 1Password, or from a copy encrypted with Windows DPAPI that lets it publish with nobody at the PC to approve a 1Password prompt. Only the Windows account that saved the copy, on the same PC, can decrypt it. Run `./scripts/publish.ps1 -SaveCredentials` to create the copy, and again whenever the key changes in 1Password. It publishes nothing. Building and `./gradlew check` need neither the key nor the keystore.

## Updates

Play does not update an app from an internal testing track on its own. So the phone app asks Play, through Play's in-app update API, each time it comes into view, and when Play has a newer version, the list's top bar shows Update. When the watch app, which tells the phone its version each time it opens, is older than the phone app, the top bar also shows Update watch, which opens Cairn's page in the Play Store on the watch. `AppUpdates.kt` and `WatchUpdates.kt` in `:phone` describe both.

Only copies that Play installed are offered updates. To see both buttons in the dev flavour, start the phone app with the `fakeUpdate` extra:

```sh
adb shell am start -n com.rkeelan.cairn.dev/com.rkeelan.cairn.phone.MainActivity --ez fakeUpdate true
```

## Setting up Play

This is done once, in Play Console, in Google Cloud, and on the publishing PC. Make Cairn's key the app signing key, step 4, before uploading any bundle.

1. Create the app.
   * In [Play Console](https://play.google.com/console), choose Create app.
   * Name it Cairn, make it an app rather than a game and free, and accept the declarations.
   * Once a bundle has been uploaded, the package name, `com.rkeelan.cairn`, cannot change.
2. Under Test and release > Advanced settings, on the Form factors tab, add Wear OS. Play then shows Wear OS's tracks beside the phone's.
3. Under Test and release > Testing > Internal testing, for the phone and again for Wear OS, on the Testers tab, select the email list holding the testers' Google accounts, creating it if it does not exist, and save.
4. Make Cairn's key the app signing key. Play Console generates a key of its own when the app is created; a release signed with it would not install over a copy installed with adb, and a watch app installed one way would not link to a phone app installed the other.
   * Under Test and release > App integrity, on the App signing tab, choose Change key, then "Export and upload a key from Java keystore".
   * Download `pepk.jar` and the encryption public key it offers into `~\Downloads`.
   * Run PEPK with JDK 17, since a newer JDK fails with "NoSuchAlgorithmException: RSA/NONE/OAEPWithSHA1AndMGF1Padding". The keystore's password is `storePassword` in `~/.android/cairn-keystore.properties`, and the key's password is the same. Play Console shows the command itself; if its flags differ from these, use its.

     ```powershell
     $java = '<JDK 17>\bin\java.exe'
     $password = ((Get-Content $HOME\.android\cairn-keystore.properties) -match '^storePassword=')[0] -replace '^storePassword=', ''
     & $java -jar $HOME\Downloads\pepk.jar --keystore=$HOME\.android\cairn.jks --alias=cairn --keystore-pass=$password --output=$HOME\Downloads\cairn-signing-key.zip --include-cert --rsa-aes-encryption --encryption-key-path=$HOME\Downloads\encryption_public_key.pem
     ```

   * Upload `cairn-signing-key.zip`, then delete it, since it holds the private key, though encrypted.
   * Register no separate upload key, so that Cairn's key stays the upload key.
5. Under Policy and programs > App content, answer No to Advertising ID, since Cairn does not declare the `AD_ID` permission. Play warns about the release until this is answered.
6. Make the first release of each app by hand, since the Play Developer API cannot create an app, and creates only draft releases for an app that has never had a release rolled out.
   * Build the bundles with `./gradlew :phone:bundleProdRelease :wear:bundleProdRelease` from a clean working tree at the version in `version.properties`.
   * Under Test and release > Testing > Internal testing, create a new release, upload `phone/build/outputs/bundle/prodRelease/phone-prod-release.aab`, and roll it out.
   * Do the same on Wear OS's internal testing track with `wear/build/outputs/bundle/prodRelease/wear-prod-release.aab`.
7. Tag the commit that sets that version with `git tag play/<version>` and push the tag with `git push origin play/<version>`, so that the script asks for a greater version.
8. On the Testers tab of each internal testing track, copy the opt-in link, open it on the phone, and accept. Play then installs the watch app on a paired watch. It does not update either app on its own (see [Updates](#updates)).
9. Create the service account. It and its Google Cloud project serve every app of the developer account, so skip this step if another app's setup has made them.
   * In [Google Cloud](https://console.cloud.google.com/projectcreate), create a project, and enable the [Google Play Android Developer API](https://console.cloud.google.com/apis/api/androidpublisher.googleapis.com/) in it. Play does not need the project linked to the developer account.
   * Under IAM & Admin > Service accounts, create a service account, which needs no roles in the project.
   * On its Keys tab, choose Add key > Create new key > JSON.
   * Attach the downloaded file to a "Google Play Publisher" item in 1Password's Private vault, labelled `play-service-account.json`, which 1Password files as field `json` in section `play-service-account`, where `scripts/publish.ps1` looks for it. Then delete the download.
10. In Play Console, under Users and permissions, give the service account "Release apps to testing tracks" for Cairn.
    * If the account is already a user there, open it, and under App permissions choose Add app, select Cairn, and save.
    * Otherwise, choose Invite new users, enter its email address, add Cairn under App permissions with that permission, and choose Invite user.
11. On the publishing PC, run `./scripts/publish.ps1 -SaveCredentials` to save the DPAPI-encrypted copy of the key.
