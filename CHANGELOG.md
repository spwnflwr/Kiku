# Changelog

What changed in each version of Kiku. The installers are on the [releases page](../../releases).

## 1.8.16 (4 December 2026)

**Windows**

- Clicking anywhere on the taskbar player now opens the controls. The album art on the right and the space around the buttons used to do nothing, so part of the player felt dead. The buttons still do their own thing, and you can still drag the player along the taskbar.

## 1.8.15 (4 December 2026)

**Windows**

- The taskbar player's buttons work on every click. Sometimes Windows handed the end of a click to the taskbar instead, so Kiku thought the button was still held down and ignored the next click. Kiku now notices and finishes the click itself.
- The dark box that could stay over the song's name in the taskbar player after a click is gone.
- The tray panel closes when you let go of a click outside it, rather than as you press, which was what let the taskbar take that click.
- Settings is tidier. Its pages run General, Music library, Appearance, Taskbar player, Sharing and About, and each page is split into titled groups. Effects is now Appearance: the colours first, then the effects, then what this PC has. Your colour moved there from General.
- How much of the processor Kiku is using sits at the bottom of Settings' sidebar, so it's there on every page.

**Android and iPhone**

- Settings is grouped the same way as on Windows: General, Music, Appearance, Online and About.
- Appearance has Colours from the music. Turn it off and a rainbow slider picks a colour of your own, which Kiku keeps whatever plays.
- Settings shows how much of the processor Kiku is using.
- On the iPhone, Kiku's colour follows the playing song's cover, as on Windows and Android, instead of green. With nothing playing, or a grey cover, it's white.

## 1.8.14 (4 December 2026)

**Windows**

- Drag a song to rearrange a playlist: hold it, move it where you want it and let go. The list scrolls when you hold the song past its top or bottom, and the new order is saved as you drop it. A click still plays the song. This works on a playlist in its own order, while it isn't sorted or searched.
- The Shuffle button on a playlist, an artist or a genre lights up while that list plays shuffled, and clicking it again turns shuffle off without stopping the song. Shuffle and repeat in the player and the tray panel show a dot under them while they're on.
- Kiku plays music videos on the graphics card where it can. A 4K video that took a quarter to half of the processor, and stuttered at a few frames a second, now takes a few percent of it and plays smoothly. On a card that can't, Kiku plays it on the processor as before.
- The full player and the taskbar player share one copy of a video instead of each playing their own, and the video keeps in step with the music more evenly.

## 1.8.13 (4 December 2026)

**Windows**

- The taskbar player reads what a song is about. When a song starts, a light sweeps across the player while Kiku reads the title and the lyrics. Then it shoots the song's mood out of the cover on the beat: hearts for a love song, tears for a sad one, confetti for a party, and embers, coins, bubbles, rain, snow, petals or stars for others. When no mood stands out, it shoots music notes.
- A song's music video plays in the taskbar player where the cover goes, fading into the colours the same way, in place of that animation. On a song with no cover, Kiku's logo sits on the video: black when the video is light, white otherwise.
- The taskbar player shows the line being sung where the artist's name goes. Long lines scroll.
- On songs with no cover, Kiku's logo and the stars behind it now share the same middle in the taskbar player.
- Each of these has its own switch in Settings, Taskbar player: the album cover, the music video, the lyrics, and what the song's about.
- The full player has a Lyrics chip next to Album, Visual and Video. Turn it off to leave just the song's name beside the cover, or over the video.
- The percent inside a download's ring in Online is in the middle of the ring.

## 1.8.12 (3 December 2026)

**Windows** (with everything from the 1.8.8 to 1.8.11 test builds, which were never released)

- The installer's progress page is redrawn. The steps are on the left: Unpacking, with how many MB are out, how fast and how long is left; Checking, against the SHA-256 the installer was built with; then Installing, or Updating. On the right is a light card where Kiku's logo builds itself as it goes, half built at 50% and whole at 100%, over waves that rise with it, with the percent in large and the versions it goes from and to. "Hide, keep updating", or the × on the card, tucks it away while it carries on, and it comes back when it's done. It still can't be stopped half way.
- The Downloads panel in Online has the same look: your songs as steps, each with how much is in, its speed and the time left, and the light card with the logo building as they come in. The grey line beside the list is gone.
- Home opens with a big card for the song you played last, its cover blurred behind it, one click from playing, or from pausing if it's the song on. Genres are tiles in their covers' colours, with a cover tilted in the corner. Liked songs has a picture of its own: a white heart on blue. No song shows up twice across the shelves, and the tiles fill whole rows.
- The Playlists page uses the same plain covers as Home, the same size as the artists' circles below them, instead of boxed cards.
- Music videos: give a song a video of 10 seconds or more, from the player or the song's menu, and it plays behind the full player, as on Spotify, shaded so the lyrics and buttons stay readable. The player's chips switch between the album and the Visual view, and the video can stay on behind either.
- A song with no cover shows Kiku's logo on a blue night sky, with stars flying to the beat behind the one playing, and plays in blue.
- The taskbar player ends in the song's cover, or the logo when there's none. It and the tray panel are drawn without the graphics card, so on-screen overlays such as RivaTuner's FPS counter no longer land on them, and the taskbar player is raised back above the taskbar the moment you switch apps.
- Settings opens as a panel under the music bar instead of a window of its own, so play and pause still work while it's open. The taskbar player's preview in it can be dragged, and invites you to try it.
- Opening Kiku from the tray or the taskbar, and About, animate in. Renaming yourself has a back button that keeps the old name.
- Every file picker is Windows' own modern one, and remembers the last folder you used for videos and for pictures.
- The blur behind the player is smooth, where a busy cover could make it blocky.
- With nothing playing, buttons are white fading into a light grey, where a darker grey looked dirty.

**Android**

- Home opens with a big card for the song you played last, its cover blurred behind it, with Play, or Pause if it's the song on. Jump back in no longer repeats it. Genres are tiles in their covers' colours with a cover tilted in the corner, and Liked songs is a white heart on blue.
- The Playlists tab's playlists are plain covers, like Home's, instead of boxed glass.
- The Downloads sheet is redrawn like the Windows installer: a light card where Kiku's logo builds as your songs come in, with the percent and the speed, and each song as a step with how much is in, its speed and the time left.
- Fixed long song names looking broken in the mini player and the player. They scrolled with letters cut in half at the edges; now only a name too long to fit slides, fading softly in and out at its ends.
- With nothing playing, buttons are white fading into a light grey, as on Windows.

**iPhone**

- The first iPhone build since 1.7.6, with the iPhone changes from 1.8.0 and 1.8.1 below.
- Home's card for the song you played last, genre tiles in their covers' colours, Liked songs as a white heart on blue, plain playlist covers, and the Downloads sheet with the logo that builds as your songs come in, as on Android.

## 1.8.7 (20 November 2026)

**Windows**

- Fixed the bars beside the song playing standing still when Kiku's own volume is turned down. The bars, the Visual view and the beat glow measured the music after Kiku's volume, so played quietly it hardly moved them; they now follow the music at any volume, muted too.
- A new loader: Kiku's mark rising into place part by part, then drifting away. It shows while the library is read, a song gets ready to play, a download waits its turn, Online searches and the lyrics are looked up.
- The installer goes through its steps in view: Fetching, Verifying SHA-256 and Extracting, each ticked off in turn with how far it's got, over a striped bar that runs while it works. The SHA-256 check is real: the copy of Kiku about to be installed is checked against the fingerprint the installer was built with, and a copy that doesn't match is never installed.

**Android**

- The same loader, where Kiku waits: the library, a song getting ready, a download in line, Online searches and the lyrics. With animations turned off on the phone, it stands still.

## 1.8.6 (19 November 2026)

**Windows**

- One click on a song plays it, as a tap does on the phone, and no longer leaves a box on its row. Clicking the song that's already playing doesn't start it over.
- A heart beside every song's three dots: click it to like the song, and again to unlike it.
- Every artist has a page: their own songs, then below them the songs they made with other artists. A song by "Bruno Mars & B.o.B" is on both their pages, instead of making a third artist of the pair; names like "Tyler, The Creator" stay whole. Click an artist's name under a song to open their page, or search for them in the Library.
- A tidier Playlists page: your playlists, then Suggested for you (songs from your library that fit what you play and like), then your artists, the ones you play most first. Genres are on Home, as before.
- A playlist keeps its own order, rather than being sorted or split up under genres; another order can be picked on its page. Under it, Suggested songs from your library fit it, by the artists, genres and albums already in it and by what you play most, each one click from joining it.
- The Visual view glides from one look to the next, and its controls are quieter: only the looks' names, with a short line under the one showing, faint until the pointer is over it. Cover and Visual share one small switch.
- Fixed the Stars look sometimes emptying: until the song's bass came in, the stars flew backwards into the middle and never came back.

**Android**

- Every artist has a page, as on Windows: their own songs, then the ones made with others, and a song by "Bruno Mars & B.o.B" on both their pages. Search for an artist in the Library to open their page.
- A tidier Playlists tab: By genre is gone from it (Arrange by genre is on Home now, beside the genres), Artists is a row of round pictures, the ones you play most first, and Suggested for you joins it.
- A playlist keeps its own order, and Suggested songs under it fit it, each one tap on its + from joining it.
- A heart beside every song's three dots: tap it to like the song.
- Fixed the Stars look sometimes emptying, as on Windows.

## 1.8.4 (19 November 2026)

**Windows**

- Choose where downloads are saved: Settings, Music folders, Downloads. Songs saved there join your library, wherever the folder is.
- Drag the taskbar player along the taskbar to move it out of the way of your apps, such as Chrome or Word; it stays where you put it. Settings, Taskbar player, puts it back beside the clock.
- The Visual view keeps the look you chose, when you switch to the cover or the lyrics and back, and after a restart. The looks are named along its bottom: click one to go straight to it, rather than clicking through the others.
- A colour of your own for Kiku: in Settings, General, turn off Colours from the music and slide along the rainbow.

## 1.8.3 (19 November 2026)

**Android**

- Kiku takes its colours from the song playing, as on Windows, instead of green: the cover's own colours for buttons, the open page and the glow behind the pages. A song with no cover plays in a rainbow, with Kiku's logo in rainbow colours where its cover would be, and with nothing playing Kiku is black, white and grey.
- The mini player is redrawn like the Windows taskbar player: the song's colours as a gradient running into its cover at the right end, with back, play and next.
- Swipe the player down to put it away. It now grows up out of the mini player and sinks back into it, faster than before.
- A long press on a song, in a list or on Home, opens its menu, with Like at the top. Liked songs show a heart in the lists.
- Swiping along a row on Home, like Jump back in, or the chips on Online, scrolls the row instead of turning the page.
- By artist on the Playlists page, with a page for each artist. Sorting the library by artist puts the songs under each artist's name, as sorting by genre does, and a song "feat." someone is filed under the main artist.
- Lighter on the processor and battery: the glow behind the pages no longer makes the glass along the bottom blur the whole screen again on every beat, the player no longer blurs live behind its buttons, and the song's position stops updating while Kiku is out of sight.

**Windows**

- Fixed a card on a Home shelf being cut off along its edge as the pointer rested on it, and when it was clicked.
- Everything that holds what the screens show is now made as Kiku opens, as the play history already was, so a song starting can't catch any of it half made. Made later, by the sound or another window, it could leave part of the screen on the last song's colours after a click.
- When something goes wrong out of sight, Kiku now writes it down in errors.txt beside its settings (in %APPDATA%\Kiku), so it can be tracked down.
- Kiku takes its colours from the song playing instead of green: the cover's own colours for buttons, the open page, the glow behind the pages, the music bar and the taskbar player. A song with no cover plays in a rainbow, and shows Kiku's logo in rainbow colours where its cover would be. With nothing playing, or a cover with no colour of its own, Kiku is black, white and grey.
- A new Home page: the songs you played lately as a grid of tiles under the greeting, then shelves of cards sized so whole ones fill the width, with arrows to page through the rest (Shift with the mouse wheel, or a touchpad, scrolls them too). An album shows once rather than the same cover again and again.
- The taskbar player's gradient runs through all of the song's colours, the cover's main colour last so it flows into the cover, with light along its top so it reads as one rounded piece.
- Songs deleted or added in File Explorer, or by any other program, leave or join Kiku's library by themselves within a couple of seconds.
- Fixed "Couldn't delete this song" for the song playing, paused or not: Kiku now moves on to the next song and lets go of the file first.

## 1.8.1 (19 November 2026)

**Android and iPhone**

- A Home page, where Kiku now opens, as on Windows: a greeting, Music of the Day, Shuffle everything, then shelves of what you played lately (Jump back in), what was added lately, your playlists and your genres. A playlist or genre opens straight onto its page. Library is now just your songs.
- Swipe sideways to move between Home, Library, Playlists and Online. On Android the bar along the bottom follows your finger.
- Once a list is scrolled a way down, a round button takes it back to the top. Tapping the page you're on in the bar does the same; on iPhone it first backs out of an open playlist, as Apple's own apps do.
- A swipe on a song no longer offers to delete it, or in a playlist to take it out, which a sideways swipe that slipped could set off. Both are in the song's menu, and deleting a file still asks first.
- Undo: taking a song out of a playlist or deleting a playlist shows an Undo for five seconds, which puts it back where it was, picture and all.
- The many spellings of one genre meet under one name, as on Windows: "Hip-Hop/Rap", "rap" and "Hip Hop" are all Hip-Hop, and a tag naming several genres files the song under its first.
- The faint grey bars that moved behind the song's name in the mini player are gone. They looked like a smear.

**Windows**

- The faint grey bars that moved behind the song's name in the music bar along the bottom are gone. They looked like a glitch.
- Undo, as on the phones: taking a song out of a playlist or deleting a playlist offers an Undo for six seconds.
- Fixed Kiku crashing as a window changed size, which stopped the music. It happened inside the drawing library, with Direct3D, on laptops whose separate graphics card sleeps and wakes. Kiku now draws with OpenGL, which also costs less of the processor (the library playing a song: about half), and if it ever crashes while drawing, the next start switches to the other way by itself.
- Fixed a way 1.8.0 could stumble as a song started: the play history for the Home page was first made by the audio thread, which can trip the screen up. It's made as Kiku opens now, and can never stop a song from starting.

## 1.8.0 (18 November 2026)

**All devices**

- The visualizer is redrawn: six looks on a dark stage lit by the colours of the song's cover, drawn as lines of light.
  - **Vinyl:** the cover as the label of a record that turns while the music plays, with the arm lifting off when you pause. It replaces Canvas.
  - **Orb:** a glowing core ringed by light the music pushes out, rippling on the kick drum.
  - **Halo:** the cover ringed by fine bars of the music. It replaces Ring.
  - **Stars:** a star field drifting with the music that streaks into warp when a kick drum stands out.
  - **Bars:** a skyline with reflections, and caps that hang on at the peaks before dropping.
  - **Waves:** ribbons of light flowing with the music.
- The looks keep moving with lighter effects on (Lightest, on Windows); they draw fewer lines and no glow instead. On Windows the stars had stood still.
- Playlists and genres have a play button on their cover, to play them without opening them.
- Smoother on slower phones and PCs, as playing music no longer keeps the screen redrawing:
  - The visualizer draws at most 60 frames a second, and the glow and bars elsewhere 30, only while they're on screen. They used to redraw everything as often as the screen could show, up to 144 times a second.
  - The visualizer's glow is no longer a second, blurred copy of it.
  - With lighter effects on a phone, or Lightest on Windows, the lines of lyrics around the current one aren't blurred, the "Searching for lyrics" message doesn't pulse, and nothing is recorded for glass that doesn't blur.
  - On Windows, playing a song with the library open now takes a quarter to a third of the processor time it did, measured on a test PC.

**Windows**

- A Home page, where Kiku now opens: a greeting, then shelves of what you played lately (Jump back in), what was added lately, your playlists and your genres, each a click from playing, and Shuffle everything.
- The music bar along the bottom wears the song's colours, washing in from the left and flaring a little on each kick, with a glow behind the cover and a line saying what it's playing from.
- Genres: songs whose files name none can be looked up online by artist and title (Kiku asks first, on the Playlists page, and Settings, Music folders, can switch it), and the many spellings of one genre meet under one name: "Hip-Hop/Rap", "rap" and "Hip Hop" are all Hip-Hop, and a tag naming several genres files the song under its first.
- The taskbar player no longer blinks: a passing moment when Windows can't say where the taskbar is no longer hides it, and it's back above the taskbar within an eighth of a second after a click on the taskbar. The cover at its end fades into the colours properly, where it could show a hard edge.
- The taskbar player has the album's cover at its right end, with the gradient of the album's colours running into it. It moves with the music: on every kick drum the colours flare and a light in the album's colour swells, drifting along the player, and the cover leans in. Settings can turn the cover or the beat off.
- Settings is redrawn as a window of its own: General, Music folders, Taskbar player, Effects, Sharing and About down the side, and each one's settings beside them, with sliders given a full line.
- Effects in Settings replaces Lighter effects, and says what the PC has: its processor, memory, graphics card and screen, how much of the processor Kiku is using right now (it changes within seconds as effects are switched), and which preset suits it. The presets are Best look, Balanced (everything but the live blur) and Lightest, and each effect can be set on its own: the glass blur, the beat glow and how strong it is, moving backgrounds, a smooth (60 frames a second) or 30-frame visualizer, the visualizer's glow, and the lyrics' depth. Lighter effects on becomes Balanced, which brings back the beat glow and moving backgrounds but keeps the blur off.
- The glow behind the pages, the cover's pulse and the visualizer's lights now flare on every kick drum, so the beat shows even in songs whose bass never lets up.
- Playlist and genre pages have a back button, and Alt+Left goes back too.
- The taskbar player keeps moving with the music while Kiku's window is hidden.
- Fixed the taskbar player never showing. It was there all along, but underneath the taskbar: Kiku asked Windows to keep it on top with a wrong value, and Windows refused every time. It now sits on the taskbar beside the clock, and comes back on top within a quarter of a second when the taskbar is clicked.
- Kiku no longer stops answering for a second or two just after it opens, while the taskbar player loads what it needs from Windows.

## 1.7.7 (18 November 2026)

**Windows**

- The taskbar player is redrawn: the song and its artist, then back, play and next, on a gradient of the album's colours that changes with each song. The words turn black or white, whichever reads best on them.
- Settings, While music plays, has Taskbar player colours: a slider for how strong the colours are, from none (it matches the taskbar) to full. Choose my own colours swaps the album's for two of your own, picked on rainbow sliders.

## 1.7.6 (18 November 2026)

**All devices**

- Lighter effects, in Settings: no blur behind the glass, nothing moving on its own, and the visualizer drawn half as often, so Kiku runs smoothly on slower phones and PCs. It turns itself on for phones with little memory or few cores, and PCs with 4 cores or under 8 GB.
- Visual has six looks, changed with a tap or click: Canvas (the song's cover cut into a looping film of close-ups and pans), Orb, Ring, Stars, Bars and Waves, on a wash of the cover's colours that swells with the bass.
- Visuals stay in time over Bluetooth. On iPhone it's automatic, since iOS says how far Bluetooth headphones and AirPods play behind. On Android and Windows, Bluetooth is noticed by itself and Settings has a Bluetooth delay (200 ms to start with) to match your headphones.
- The equalizer keeps only its presets for the sound itself; the genre ones are gone. iPhone gets the same 11 as Windows.

**Windows**

- The full player's turning background, and the song's position while paused, no longer keep the whole window redrawing every frame.

**Android**

- The turning background in the full player no longer rebuilds the screen every frame, and the Music of the Day sky stands still with lighter effects.

## 1.7.5 (17 November 2026)

**Windows**

- Fixed Kiku freezing when a song starts, while the music kept playing. The taskbar player and the tray panel were see-through windows, and a see-through window's picture could get stuck on its way to the screen (it happened with RivaTuner's overlay running), holding up every window. They're ordinary windows now, with Windows rounding their corners.
- Fixed the "Reading a state that was created after the snapshot was taken" error that could follow the freeze.

## 1.7.4 (17 November 2026)

**Windows**

- Starting the first song no longer freezes Kiku for half a second. The taskbar player's window is now made when Kiku opens, instead of right after that click.
- The taskbar player checks where the taskbar is without holding up the rest of Kiku. It used to make every click wait a few milliseconds, four times a second.
- If Kiku ever stops answering for two seconds, it writes what it was doing to freeze.txt in its data folder (%APPDATA%\Kiku), so the hang can be found and fixed. The file stays on your PC.

## 1.7.3 (17 November 2026)

**Windows**

- Visual has six looks now, changed with a click: Canvas, Orb, Ring, Stars, Bars and Waves. Orb is a glowing shape that breathes with the music, and Stars flies you through a starfield that speeds up on the beat. Every look sits on a wash of the cover's colours that swells with the bass, and the bars and waves glow.
- Canvas moved into Visual, as its first look, and plays like a short film: the whole cover pushing in, close-ups panning across it and a pull back out, dissolving one into the next. Before, it drifted so slowly it looked like a still picture. The full player is down to Cover and Visual.
- In time over Bluetooth. Bluetooth headphones play a little behind what Kiku sends them. When Windows is playing through Bluetooth, the visuals now wait for the sound. Settings, While music plays, has a Bluetooth delay slider (200 ms to start with) to match your headphones.
- The equalizer keeps only its 11 sound presets; the genre presets are gone.
- A button no longer keeps a white ring after you click it. The ring is for finding your place with the Tab key, and now only shows then.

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
