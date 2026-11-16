# Changelog

What changed in each version of Kiku. The installers are on the [releases page](../../releases).

## 1.7.2 (17 November 2026)

**Windows**

- The player lives in the taskbar now, shaped like Windows 11's search box, just left of the clock: the song with back, play and next. Clicking the song opens the tray panel above it with the rest of the controls. It follows Windows' light or dark taskbar, and steps aside for full-screen games and films. It replaces the floating mini player, and Settings can turn it off.
- Sound is now called Equalizer, with 26 presets in two groups. Genres: Acoustic, Classical, Dance, Deep, Electronic, Folk, Heavy Metal, Hip Hop, Jazz, Latin, Lounge, Piano, Pop, R&B and Rock. Tone: Flat, Normal, Bass and Treble boosters and reducers, Vocal Booster, Spoken Word, Loudness, Late Night and Small Speakers. All of them are in view at once.
- Loudness boost works. It used to turn each moment back down to fit its loudest peak, which undid the boost on most songs. Now only the peaks are rounded off, so 200% sounds about twice as loud without clipping.
- A Canvas view in the full player, beside Cover and Visual: the song's own cover as a looping film that drifts, turns and leans in on the beat.
- Adding to playlists is redrawn. Each playlist shows its cover and song count, with a tick that pops in when the song is added. New and Edit playlist have labelled fields with counters, the name ready to type into, and Enter to save. Add songs shows each song's album and length, and how many you've added.
- The Downloads panel is redrawn: overall progress in its header, songs on the way with their speed and time left, and finished songs with their own covers and a play button. Its footer shows where downloads are saved, with Open folder.
- The full player says which playlist, genre or library it's playing from. The Play button on a playlist starts at the top row as sorted, not the playlist's first-added song.
- The Lossless badge has even padding, and a small waveform icon.
- Adding a music folder in Settings opens the picker where you last were. The installed app had been quietly skipping that.

## 1.7.1 (17 November 2026)

**Windows**

- Free songs and radio come to Windows, as in Android's 1.7: Stream and Radio shelves on the Online page, playing straight away with no account. Searching shared music is quicker the same way.
- A mini player: Kiku's player bar on its own, floating above other windows, which you can drag anywhere. Open it with the new button in the player bar or from the tray panel. While music plays, closing the window brings it out too, which Settings can turn off.
- The tray panel is redrawn. The song sits under its cover's colour, with even spacing, a smooth seek bar and Mini player, Open Kiku and Quit along the bottom. It slides up as it opens.
- Right-clicking the tray icon opens the panel too. A click anywhere outside it now closes it, even when Windows keeps the focus on the taskbar.
- Settings is grouped the Apple way: cards for your name, music folders, what closing does, shared music and the rest, with a close button.
- Resting the pointer on an icon button says what it does.

## 1.7 (16 November 2026)

**Android**

- Free music on the Online page, with no account. Stream has songs from Audius and Creative Commons music from Jamendo, ccMixter, Wikimedia Commons and Freesound. Radio has live stations from around the world. Both play straight away, with trending songs and your country's favourite stations showing before you search.
- Listen before you download: every shared song has a play button that starts it while it's still coming in, without saving it.
- Searching shared music is quicker. Kiku signs in as the Online page opens, instead of when you search. It stops saying "still looking" once answers dry up, instead of after 45 seconds, and tries fewer words after 8 seconds if nothing matched.
- More songs play. FFmpeg's decoders now read Apple Lossless, Dolby AC3 and E-AC3 and DTS, which most phones can't, and 192 kHz FLAC on phones whose own decoder can't.
- Files nothing in Kiku can open, like WMA and AIFF, no longer sit in the library only to fail when tapped. The library says how many it left out.
- When a song won't play, the message says why: it's missing, it can't be read, the phone can't decode it, or the internet can't be reached.

## 1.6 (13 November 2026)

**Windows**

- Listen before you download: every Online result has a play button that starts the song while it's still coming in. It isn't saved to your library; Download is still there for that.
- A new installer with Kiku's own screens. Pages slide and fade into each other, the progress bar moves smoothly, buttons spring back when pressed, and a check draws itself at the end. Then it asks whether to open Kiku now.
- Choosing where Kiku goes is a page of the installer, with Windows' own folder picker, so the error 2856 that Change folder could cause is gone for good.
- The installer updates an older Kiku where it already is, and closes a Kiku waiting in the tray first. Removing Kiku from Windows' Settings opens the same screens, asks first, and removes it from wherever it was installed.
- With Windows set to show fewer animations, the installer's pages fade without sliding.

## 1.5.1 (12 November 2026)

**Windows**: the installer is redrawn like a Mac's: Kiku's icon, name and one line in the middle of each screen, with the buttons centred beneath. Choose folder opens its own screen, which fixes error 2856 when changing where Kiku goes.

## 1.5 (12 November 2026)

**Windows**

- The tray icon opens a small black-and-white panel by the clock: the song, its controls and the volume, then Open Kiku and Quit. It replaces the plain white menu.
- A volume control in the player bar and the full player. Drag it, scroll over it, or click the speaker to mute.
- Adding a music folder opens Windows' own folder picker.
- A new installer, black and white like Kiku's logo: one screen to install, one while it installs, and Open Kiku at the end.
- Settings can make closing the window quit Kiku instead of leaving it in the tray, and has Erase Kiku's data and the open-source licences.
- Tab moves between buttons with a white ring showing where you are, and red text is easier to read.

**Android and iPhone**

- Playlists can have a picture and a description, and a share button sends the playlist as a list of songs.
- Online results start with the best match, with a dropdown for most shared, quality or speed, and a Downloads button lists every download.
- The visualizer takes its colours from the song's cover.
- A volume slider in the player, which the volume buttons move too.
- **iPhone:** the equalizer sheet no longer slides away while you drag a band.
- **Android:** the library reads every genre in one go on Android 11 and newer, instead of once per genre.

**Everywhere**

- Grey placeholders while the library loads and while Online waits for answers, searching a big library waits until you stop typing, and the same cover is never looked up twice at once.
- When the system is set to show fewer animations, Kiku stops the effects that move on their own.
- The open-source licences, with their full texts, are in Settings, and the privacy notice says how to reach the maker.

## 1.4 (12 November 2026)

**Windows**

- Closing the window keeps the music playing. Kiku waits in the tray by the clock: click its icon to bring it back, or right-click it to play, pause, skip or quit. Opening Kiku again from the Start menu brings back the one already running.
- Playlists can have a picture and a description, chosen when you make one or later with the pencil button or by clicking the cover. A share button copies the playlist as a list of songs to paste anywhere.
- Online results start with the best match for what you typed, so the song comes before its remixes and live versions. A dropdown sorts them by how many people share them, quality or speed instead.
- A Downloads button on the Online page counts the songs on their way and opens a list of every download, with its progress, who it's waiting for, and a way to retry or find the file.
- The visualizer takes its colours from the song's cover.
- The library and playlists sort from a dropdown beside the search, as on the phones.
- Every long list has a scrollbar you can see, and the Online page has the button back to the top.
- Fixed: typing a space, in a playlist's name or a search, paused the music.

**Android**

- The equalizer opens straight away inside the player, and dragging a band only ever moves that band. Before, the whole panel could slide away under your finger while it was still opening.
- The APK is signed with Kiku's own key instead of a developer test key, which Play Protect distrusts. It can't update 1.3: uninstall that first.

**iPhone**: no changes; 1.3 is still the current version.

## 1.3.1 (11 November 2026)

**Windows**: the installer is numbered 1.3.1, so it replaces an installed 1.3.0.

## 1.3 (11 November 2026)

- **Liked songs.** A heart in the player, and on Windows beside every song.
- Playlists and genres show as cover cards and open onto a big cover with their total length.
- Swiping a song inside a playlist only takes it out of the playlist. Deleting a song asks first, with its cover in view.
- Online moves on to the next person with the same song when someone refuses, goes quiet or sends something that isn't music, and finds more songs by leaving out words file names rarely have.
- **Sharing**, off until you turn it on: only the songs Kiku downloaded, one upload at a time.
- The phones sort from a dropdown, and titles saved in the wrong encoding read right.
- Kiku opens with its terms of use and privacy notice.
- **Kiku for Windows**: your library and music folders, playlists, lyrics, the visualizers, the equalizer and loudness boost, and Online.

## 1.2 (5 November 2026)

The first published version, for Android and iPhone: your own music with lyrics that find themselves, visualizers driven by the audio, an equalizer and loudness boost, playlists, genres, Music of the Day, and Online.
