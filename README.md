# IPTV Connect

An IPTV app for Google TV and Android TV. Log in with an Xtream account and watch live channels,
films and TV shows, with search, favourites and a programme guide.

The app has no channels of its own. You need an account with an IPTV provider that offers Xtream
login: a server address, a username and a password.

## Get it onto your TV

The app is not in Google Play. You download it to a computer and send it to the TV over your home
network with `adb`. The TV needs Android 8 or newer.

### 1. Download the app

Take the `.apk` file from the [latest release](https://github.com/bumstaerk/iptv-connect/releases/latest).

You also need `adb` on the computer. It is in Google's
[platform-tools](https://developer.android.com/tools/releases/platform-tools), and most Linux
distributions and Homebrew have it as a package (`android-tools` or `android-platform-tools`).

### 2. Let the TV accept it

On the TV:

1. Open Settings > System > About and press OK on "Android TV OS build" seven times, until it says
   you are a developer.
2. Open Settings > System > Developer options and turn on "Wireless debugging" (Android 11 and
   newer) or "USB debugging" (older).

### 3. Send it to the TV

The computer and the TV must be on the same network.

With wireless debugging, choose "Pair device with pairing code" on the TV. It shows an address and
a code. The pairing address and the address on the main wireless debugging page have different
ports:

    adb pair <ip:pairing-port>
    adb connect <ip:port>
    adb install -r iptv-connect-0.5.1.apk

With USB debugging on an older TV, find its IP address under Settings > Network, then accept the
question that appears on the TV after the first command:

    adb connect <ip>:5555
    adb install -r iptv-connect-0.5.1.apk

IPTV Connect is now among the apps on the TV. Open it and type in the server address, username and
password from your provider.

### Updating

Download the newer `.apk` and run the same `adb install -r`. Your login, favourites and watch
progress are kept.

## Build it yourself

Needs git, JDK 17 or newer and the Android SDK (platform 37.1, build tools 36.0.0). Android Studio
installs all of it.

    git clone https://github.com/bumstaerk/iptv-connect.git
    cd iptv-connect
    echo "sdk.dir=/path/to/Android/Sdk" > local.properties
    ./gradlew :app:testDebugUnitTest     # tests, no TV needed
    ./gradlew :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk

Your build is signed with your computer's debug key (`~/.android/debug.keystore`), not the key of
the published releases. Android won't install one over the other: uninstall the app first, which
also removes its login and lists.

## Versions and releases

Each version has a tag, `v0.1.0` and up, and from 0.5.1 a release with the app built by GitHub
(`.github/workflows/release.yml`). To publish a version, raise `versionCode` and `versionName` in
`app/build.gradle.kts`, commit, and push a tag with the same number:

    git tag -a v0.5.2 -m "0.5.2: what is new"
    git push origin main v0.5.2

The workflow runs the tests, builds, signs with the key kept in the repository's secrets and
attaches the `.apk` to a new release. The key itself is not in the repository. Whoever holds it
must keep a backup: without it no update can be installed over an earlier release.

## Layout

- `source/` – `ChannelSource`, the only thing the screens and player know about where channels come
  from. An M3U playlist would be a second implementation; a source says which sections it has.
- `xtream/` – the Xtream implementation: addresses, lenient parsing, requests.
- `data/` – the saved login, lists, watch progress and the viewer's own lists (Favourites, Recent,
  Continue), in private storage and excluded from backup. Logging out deletes all of it.
- `ui/`, `player/` – the screens and Media3 playback. `ui/Design.kt` has the colours, fonts and
  building blocks. Sizes are written as in the design, in pixels on 1920 x 1080: `84.px` is 42 dp.

Tests that draw the screens leave pictures in `app/build/screens/`.

Lists are shown from the saved copy at once and fetched again when it is over an hour old, or with
Account > Refresh the lists. "New" is picked from the list of everything, by the date the provider
added it. Holding OK on a channel adds it to the favourites; films and shows have a button.

Search goes through the full lists of channels, films and shows. They are kept in memory only while
the search is open, and fetched one by one when they aren't saved yet or are a day old.

What is on comes from the provider's `xmltv.php`, fetched twice a day into a database on the TV
(`GuideStore`), 24 hours ahead. For a channel that is missing there, `get_short_epg` is asked when the
remote rests on it. Neither happens while something plays. Times are handled in milliseconds since
1970 and shown in the TV's own time zone.

In the player, the arrows move the way they do in the list, and channel-up goes to the next one.
`StreamConnections` keeps to one provider connection at a time, because many accounts allow no more.

While a film or episode plays: OK pauses, left and right skip (faster when held), up or down opens
the menu with next episode, audio, subtitles and start over. Formats are left to the TV's own
decoders; when it has none, the player names the format.

The fonts are Sofia Sans and Sofia Sans Condensed, under the SIL Open Font License
(`app/src/main/assets/licenses/`).

Stream addresses contain the login. Don't log them, and don't put a real login in the repository.
