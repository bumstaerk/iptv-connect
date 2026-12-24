# IPTV Connect

A personal IPTV app for Google TV. Log in with an Xtream account and watch live channels, films and
TV shows. It is sideloaded with adb, not published.

## Build

Needs JDK 17 or newer and the Android SDK (platform 37.1, build tools 36.0.0). Put the SDK path in
`local.properties` as `sdk.dir=...` and point `JAVA_HOME` at the JDK.

    ./gradlew :app:testDebugUnitTest     # tests, no TV needed
    ./gradlew :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk

The release build is signed with this computer's debug key (`~/.android/debug.keystore`). An update
signed by another computer won't install over it.

## Install on the TV

On the TV: Developer options > Wireless debugging > Pair device with pairing code.

    adb pair <ip:pairing-port>
    adb connect <ip:port>
    adb install -r app/build/outputs/apk/release/app-release.apk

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
