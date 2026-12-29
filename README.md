<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo-white-animated.svg">
    <img src="docs/logo-animated.svg" width="140" alt="Kiku logo">
  </picture>
</p>

<h1 align="center">Kiku</h1>

<p align="center">
  A beautiful music player for Android, iPhone and Windows, for the music you own.<br>
  Kiku (聞く) means "to listen" in Japanese.
</p>

<p align="center">Made by spwnflwr · <a href="https://spwnflwr.github.io/Kiku/">Website</a> · MIT License · <a href="docs/legal/TERMS.md">Terms</a> · <a href="docs/legal/PRIVACY.md">Privacy</a></p>

## Features

- **Your music, your device.** Plays local audio files, with background playback and lock-screen controls. A song's menu (its three dots, or a long press on it) likes it, adds it to a playlist or deletes it from the device: Kiku asks first, with the song's cover in view.
- **A Home page, and pages you swipe between.** Kiku opens on a greeting, Music of the Day and shelves of what you played lately, what's new, your playlists and your genres. Swipe sideways between Home, Library, Playlists and Online. Once a long list is scrolled down, a button takes it back to the top, and so does tapping its page in the bar again.
- **Undo.** Taking a song out of a playlist, or deleting a playlist, offers an Undo for a few seconds that puts it back where it was.
- **Sort and organise.** Sort by title, artist, album, genre or download date, and new songs slot into place by themselves. Kiku offers to arrange your music into genres, reading each file's tags and looking up the rest online. Fix a song's title, artist, album or genre (Kiku keeps your edits; the music file isn't changed).
- **Playlists and Liked songs.** Playlists show as covers, made from their songs' art, and open onto a big cover with their total length. Under each, Suggested songs from your library fit it, by its artists and genres and by what you play most. Give a playlist a picture of your own and a description, and share it as a list of songs. Tap the heart beside a song, or in the player, to add it to Liked songs.
- **A page for every artist.** Their own songs, then the ones made with other artists: a song by "Bruno Mars & B.o.B" is on both their pages. Search for an artist to find them.
- **Lyrics that find themselves.** The first time a song plays, Kiku looks up its lyrics on [LRCLIB](https://lrclib.net) and saves them as a `.txt` file in `Documents/Kiku/Lyrics`. Timed lyrics scroll along with the song, even offline. Edit a file and Kiku uses your version; delete it and Kiku looks again.
- **A visualizer driven by the actual audio.** No microphone permission needed. The player's Visual view has six looks in the colours of the song's cover (Vinyl, Orb, Halo, Stars, Bars and Waves), cover art pulses with the bass, and songs without cover art get an animated visualizer in its place.
- **Lossless.** Plays FLAC, WAV and Apple Lossless, marks FLAC and WAV with a badge, and can filter downloads to lossless copies.
- **Plays nearly anything.** MP3, AAC, FLAC, Apple Lossless, Ogg, Opus, WAV, AMR and Dolby (AC3 and E-AC3), using FFmpeg's decoders where a phone has none of its own. Files nothing in Kiku can open, like WMA and AIFF, stay out of the library, which says how many it left out. A song that still won't play says why.
- **Colours from the music.** Kiku wears the colours of the song playing, taken from its cover: a rainbow for a song without one, and black, white and grey when nothing plays. The mini player along the bottom runs the song's colours into its cover; swipe the full player down to put it away.
- **Liquid glass.** Glass surfaces with a bright rim and sheen throughout, with real background blur on Android 12 and newer.
- **Equalizer.** Band sliders and presets, over a live view of the music's spectrum.
- **Volume in the player.** A volume slider under the controls, which the volume buttons move too.
- **Loudness boost.** Up to 300% of the phone's maximum volume. It resets to 100% each session, so a forgotten boost can't surprise you.
- **Music of the Day.** Optional: a song from your country's chart that suits today's weather.
- **Online, in three shelves.** One search box covers all three, and the first two need no account.
  - **Stream:** free songs that play straight away, from [Audius](https://audius.co) and from Creative Commons music on Jamendo, ccMixter, Wikimedia Commons and Freesound, found through [Openverse](https://openverse.org). What's trending shows before you search, and each song shows its licence.
  - **Radio:** live stations from around the world, listed by [radio-browser.info](https://www.radio-browser.info), your country's favourites first.
  - **Shared:** other people's shared music, by song, artist or album. The same song from many people is one row; open it to see who is sharing each copy and how good and fast it is. Results start with the best match, and a dropdown sorts them by how many people share them, quality or speed instead. The play button plays a song as it arrives, without saving it. Downloads go straight into your library (`Music/Kiku`), and the Downloads button lists every one with how far along it is. If someone refuses, goes quiet or sends something that isn't music, Kiku moves on to the next person with the same song by itself.
- **Sharing, if you want it.** Off unless you turn it on. Then other people can download the songs Kiku downloaded for you, which makes some of them more willing to send you music in return.
- **Easy on old phones.** If your phone is set to show fewer animations (Remove animations on Android, Reduce Motion on iPhone), Kiku stops the effects that move on their own, like the glow that pulses with the bass. Long lists only draw what's on screen, and searching a big library waits until you stop typing.

## Installing on Android

Download the Kiku `.apk` from the [latest release](../../releases/latest) and open it. Android first asks you to let your browser or file manager install apps. Kiku isn't on Google Play, so Play Protect may offer to scan it, or warn that it doesn't know the app: scanning is fine, and its More details link offers to install anyway.

From 1.4 on, Kiku is signed with its own key. Earlier APKs were signed with a developer test key, which Play Protect treats as suspicious, and which also means 1.4 can't update them: uninstall Kiku 1.3 first. That deletes its playlists, Liked songs and the Online account it created; songs in `Music/Kiku` and lyrics in `Documents/Kiku` stay.

## On iPhone

The iPhone version lives in [`ios/`](ios) and is built natively in SwiftUI, with the same features and Apple's real Liquid Glass on iOS 26. It needs iOS 17 or newer. A few things work differently, because iPhones work differently:

- **Your music goes in Kiku's folder.** Apple doesn't let apps browse a phone's music files, so songs come from importing them (Settings > Import songs from Files), dropping them into Kiku's folder in the Files app, or downloading them on the Online page, which saves them in Kiku's Downloads folder. Songs in Apple Music can't be played.
- **It isn't on the App Store.** Apple doesn't allow peer-to-peer music downloaders there, so it has to be installed by hand. Download the `.ipa` from the [latest release](../../releases/latest), then sideload it with a tool such as [Sideloadly](https://sideloadly.io) or [AltStore](https://altstore.io), using your own Apple ID. With a free Apple ID the install stops opening after 7 days and has to be refreshed; a paid developer account lasts a year.
- **Downloads and sharing pause in the background.** iOS suspends apps that leave the screen unless music is playing. Tap a paused download to resume it from where it stopped.
- **Ogg and Opus files can't be played,** so Online doesn't offer them.

## On Windows

The Windows version lives in [`windows/`](windows), built with Compose for Desktop in the same design as the Android app. It has your library, playlists and Liked songs, lyrics, the visualizers, the equalizer and loudness boost, and the Online page.

- **A Home page.** Kiku opens on what you played lately, what's new, your playlists and your genres.
- **Colours from the music.** Kiku wears the colours of the song playing, taken from its cover: a rainbow for a song without one, and black, white and grey when nothing plays. Settings can set one colour of your own instead, and where downloads are saved. Songs deleted or added in File Explorer leave or join the library by themselves.
- **It keeps playing when you close it.** Closing the window leaves Kiku playing in the tray by the clock (Windows may tuck the icon under the arrow of hidden icons).
- **A player in the taskbar.** While music plays, a small player shaped like Windows 11's search box sits just left of the clock, with the song, back, play and next, on a gradient of the album's colours that runs into its cover at the right end, flaring with every kick drum. A song's music video plays where the cover goes, the line being sung takes the artist's place, and Kiku reads what the song is about, then shoots it out of the cover on the beat: hearts, rain, confetti and more. Settings sets how strong the colours are, swaps them for two of your own, and turns the cover, the video, the lyrics, the shooting or the beat off. Clicking the song opens the tray panel, and dragging it moves it along the taskbar, out of the way of your apps. It follows Windows' light or dark taskbar, steps aside for full-screen games and films, and hides when the taskbar is down the side of the screen or hidden. The taskbar button in the player bar swaps the window for it.
- **The tray panel.** Clicking Kiku's tray icon, with either button, opens a panel with the song, its controls and the volume, tinted by the cover, with Open Kiku and Quit underneath. A click anywhere outside the panel, or Escape, closes it. Opening Kiku again from the Start menu brings back the one that's running, rather than starting a second. Settings turns off the taskbar player (Taskbar player), or makes closing quit Kiku (General).
- **Equalizer and loudness boost.** 11 presets for the sound itself (Bass Booster, Vocal Booster, Late Night and more), five bands to set by hand, and a boost up to 300% that rounds off peaks instead of clipping.
- **Effects to suit the PC.** Settings, Effects, shows the processor, memory, graphics card and screen, how much of the processor Kiku is using right now, and which of three presets suits the PC: Best look, Balanced (everything but the live blur) or Lightest. Each effect can also be set on its own: the glass blur, the beat glow and how strong it is, moving backgrounds, the visualizer's smoothness and glow, and the lyrics' depth.
- **Visuals.** The full player's Visual view has six looks, picked by name along its bottom or changed with a click, gliding from one to the next: Vinyl (the cover as a turning record's label), Orb, Halo, Stars, Bars and Waves, drawn as lines of light in the cover's colours and moving with the music.
- **Music videos.** Give a song a video of 10 seconds or more and it plays behind the full player, and in the taskbar player where the cover goes. It plays on the graphics card where it can, so even a 4K video takes little of the processor.
- **In time over Bluetooth.** Bluetooth headphones play a little behind what Kiku sends them, and Windows doesn't say by how much. When Windows is playing through Bluetooth, the visuals wait for the sound; Settings, General, has the Bluetooth delay (200 ms to start with) to match your headphones.
- **Free songs and radio.** The Online page has the same Stream and Radio shelves as the Android app, played straight from the internet through FFmpeg, with no account. Resting the pointer on a button says what it does.
- **Volume.** The player bar and the full player have Kiku's own volume: drag it, scroll over it, or click the speaker to mute. Kiku remembers it.
- **Playlists of your own.** Give a playlist a picture and a description when you make it, or later with the pencil button or by clicking its cover. The share button copies the playlist as a list of songs to paste into any chat. Drag a song up or down to put it anywhere in the playlist.
- **Downloads at a glance.** The Downloads button on the Online page shows how many songs are on their way, and opens a list of everything downloading or downloaded: progress, speed and time left, who it's waiting for, a way to retry, and for finished songs a play button and their file.
- **Results in a sensible order.** Online results start with the best match for what you typed, so the song itself comes before remixes and live versions. Sort them by how many people share them, quality or speed instead from the dropdown.
- **Your music folders.** Kiku plays what's in your Music folder and any other folders you add in Settings, chosen with Windows' own folder picker. It reads FLAC, MP3, AAC and M4A, Ogg, Opus, WAV and more, through FFmpeg.
- **Deleting can be undone.** Deleting a song moves it to the Recycle Bin.
- **Leaving no trace.** Uninstalling leaves Kiku's settings and playlists in your AppData folder, in case you come back. Erase Kiku's data, in Settings, deletes them; your music, downloads and lyrics stay.
- **Online on a PC.** Downloads go to Music\Kiku and show up in your library. Windows encrypts the password for your Windows account. Sharing runs while Kiku is open, on any connection.
- **Keys.** Space plays and pauses (except while you're typing), Ctrl+Left and Ctrl+Right skip, and Escape closes the player. Tab moves between buttons, with a white ring showing where you are. Click a song to play it, and right-click it for more.
- **Installing.** Run the Kiku `.exe` from the [latest release](../../releases/latest). Before installing, it checks its copy of Kiku against the SHA-256 it was built with, and won't install one that doesn't match. It installs for your account only, with no administrator rights, and replaces an older Kiku without touching your playlists or settings. Until the installer is signed, Windows SmartScreen may warn that it's from an unknown publisher: choose More info, then Run anyway.

## Online music and the Soulseek network

The Online screen's shared music comes from the [Soulseek](https://www.slsknet.org) peer-to-peer network, through a client built into Kiku. Kiku isn't affiliated with Soulseek. Before you use it:

- **You need an account, but it takes one step.** Choose a name and Kiku creates the account. It generates a strong password and keeps it encrypted on your device (the Android Keystore, the iPhone's Keychain, or Windows' own encryption), because the protocol sends passwords unencrypted and has no password reset. If you use an existing account instead, use a password you don't use anywhere else.
- **It isn't anonymous.** Other people on the network can see your IP address, and searches aren't encrypted.
- **Only download music you have the right to.** That's your responsibility, and it's also a condition of the network's [terms of use](https://www.slsknet.org/news/node/682).
- **Sharing is your choice.** Nothing is shared unless you turn it on in Settings, which explains it first. Then anyone on the network can see and download the songs Kiku downloaded, and nothing else. It runs one upload at a time while Kiku is running, and on a phone only on Wi-Fi. Only share music you have the right to.
- **Nothing is encrypted.** The network has no encryption, so your internet provider can see what you search for, download and share. A VPN is the way to hide that; Kiku doesn't include one.
- **Nothing can connect to your device.** Kiku opens no listening port, and won't dial addresses on your own network. Downloads only work from people whose own connection accepts incoming connections, and the same goes for sending to them.
- **Files are checked.** A download is only kept if its first bytes match an audio format and the device's own decoder (FFmpeg on Windows) can read sound from it. File names from other people can't escape the music folder. This isn't a virus scan.

The client is written from the community's [protocol documentation](https://nicotine-plus.org/doc/SLSKPROTOCOL.html), and identifies itself with the version number reserved for new clients. If you work on it, please follow that document's guidance: no automated accounts, and test against a local server such as [Soulfind](https://github.com/soulfind-dev/soulfind) rather than the real network. Debug builds can point at one:

```sh
adb shell am start -n com.kiku.player.debug/com.kiku.player.MainActivity --es kiku_server HOST:PORT
```

## What leaves your device

The [privacy notice](docs/legal/PRIVACY.md) has the details. In short:

- **Lyrics lookups:** a song's title, artist, album and length are sent to LRCLIB.
- **Free songs and radio, on Android and Windows:** your searches go to Audius, Openverse and radio-browser.info, and what you play streams from the site that holds it, which sees your IP address like any website. radio-browser.info also gets your phone's region, for local stations, and a count of the stations you play.
- **Shared music, only if you use it:** your username, password, searches and IP address, as described above. The names of the songs in your results are also looked up on Apple's iTunes search to show their covers.
- **Sharing, only if you turn it on:** the names and sizes of the songs Kiku downloaded, and the songs themselves to whoever asks for them.
- **Genre lookups, only if you accept:** the title and artist of songs whose files don't name a genre are sent to Apple's iTunes search.
- **Music of the Day, only if you turn it on:** your location rounded to about 10 km goes to [Open-Meteo](https://open-meteo.com) for the weather, and your country to Apple's public chart. The location is never saved. If location is refused or unavailable, Kiku uses the main city of your time zone instead, whose name goes to Open-Meteo.
- **Nothing else.** The name Kiku asks for when you first open it stays on the device.

## Build

You need JDK 17 and the Android SDK (platform 35). The app runs on Android 9 and newer.

```sh
./gradlew testDebugUnitTest   # run the tests
./gradlew assembleRelease     # app/build/outputs/apk/release/Kiku-release.apk
```

Official APKs are signed with Kiku's own key, which the build reads from a `keystore.properties` file kept off GitHub (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without that file the build signs with your local debug key, so anyone can still make an APK to install. Google Play Protect is wary of debug-signed apps, so sign with your own keystore if you hand your build to other people.

Each version's changes are in the [changelog](CHANGELOG.md), and its installers are on the [releases page](../../releases).

The iPhone version can only be compiled on a Mac, with Xcode 26 and [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```sh
cd ios
xcodegen generate
open Kiku.xcodeproj
```

Without a Mac, the [iOS workflow](.github/workflows/ios.yml) compiles it on GitHub's machines, runs the tests, tours the app on a simulated iPhone saving a screenshot of each screen, and produces an unsigned `.ipa`.

The Windows version builds with the same JDK 17, on Windows:

```sh
./gradlew :windows:run                 # try it
./gradlew :windows:test                # its tests, including real decoding and playback
KIKU_STANDIN=1 ./gradlew :windows:test # also Online end to end, against a stand-in network on this PC (needs Python)
./gradlew :windows:packageInstaller   # windows/build/installer/Kiku-1.7.2.exe, with Kiku's own installer screens
```

The installer is Kiku's MSI inside a WiX Burn bundle ([`windows/installer/bundle.wxs`](windows/installer/bundle.wxs)) whose screens are Kiku's own: [`Setup.xaml`](windows/installer/Setup.xaml) is the look and [`Setup.cs`](windows/installer/Setup.cs) moves between the pages. They're compiled by the C# compiler that comes with Windows, so building needs nothing extra. The [Windows workflow](.github/workflows/windows.yml) builds the installer on GitHub's machines, and signs it through [SignPath](https://signpath.org) once the project has been accepted there, which is what stops SmartScreen warning.

## A personal project

Kiku is a free, open-source project made by one person, for the love of music. Nothing is sold, there are no ads, and there's no company or server behind it. It comes with no warranty: the [terms of use](docs/legal/TERMS.md), which Kiku shows when it's first opened, explain what that means and what you're responsible for. They're plain language, not legal advice.

## License

[MIT](LICENSE). The Windows app includes [FFmpeg](https://ffmpeg.org), used as separate libraries under the LGPL 2.1. The Android app includes FFmpeg's audio decoders in Media3's FFmpeg extension as built by [Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media), which publishes that package under the GPL 3.0. So whoever passes the Android APK on to others should also offer this source code with it. The [licence list](docs/legal/LICENSES.md) has the details.
