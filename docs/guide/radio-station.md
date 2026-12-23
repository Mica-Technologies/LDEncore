# Radio station

LDEncore can put a working FM radio station in your world. A **playout workstation** plays music
through the day and an **FM antenna** carries it over the air. Anyone near a **tabletop radio**
tuned to its frequency, or near the studio's monitor speakers, hears it. The rest of the studio
is set dressing that comes alive: an on-air console whose meters move with the music, mics,
headsets, a desktop tower, an equipment rack with blinking gear, and a desk to put it all on.

The music is the **Alto Radio** library, by Mica Technologies: 41 tracks, streamed to each
player's game when they first hear them and kept on disk afterwards. A station can also put an
internet radio stream on air, or your own voice, from the **Special Events** tab.

## Build a station

1. Place a **Playout Workstation** on a **Studio Table**. Its monitor faces you.
2. Build an antenna: stack **Antenna Mast Sections** as high as looks right (height does not change the range) and put an
   **FM Broadcast Antenna** on top. The antenna must be within 48 blocks of the workstation, where
   it picks up the studio feed.
3. Right-click the workstation and press **Go**. The station is on air.
4. Place a **Tabletop Radio** anywhere in the antenna's range, right-click it and tune it to the
   station's frequency (101.1 FM unless you changed it).

A station keeps running, and its antennas keep broadcasting, when nobody is near the studio or the
antenna: both are kept in the world's save data, not only in their blocks.

!!! tip

    Studio Monitor Speakers within 16 blocks of a workstation play its station directly, with no
    antenna. Right-click one to step its volume down; past silent it comes back to full.

## The transmitter screen

Right-click an antenna to set it up. Changes take effect at once.

- **Status**: what it is carrying, on which frequency, and how far it reaches.
- **Station**: *Nearest station* (the default) carries the nearest workstation within 48 blocks.
  Pick a station from the list to carry that one instead, even if another is nearer.
- **Frequency**: *Station's* broadcasts on the workstation's frequency. Step it with **-** and
  **+** to broadcast the same programme on a frequency of the antenna's own. Two antennas on
  different frequencies put one station on two frequencies, for example 92.5 near the studio and
  96.5 in the next town.
- **Range**: how far the antenna reaches, in blocks. Step it by 100 or 1000, or type a number. A
  new antenna starts at 1024 blocks (the server can change that); after that the range is whatever
  you set, from 16 up to the server's limit (16384 by default). Height makes no difference, so a
  mast is for looks. Range costs the server nothing per tick, however large.

The signal is strongest at the antenna and fades towards the edge of its range. Where two
antennas carry the same frequency, a radio hears the stronger.

## The playout screen

The workstation's screen, the **Encore AirDeck**, is laid out like the playout software real stations
use. At the top:

- **On air**: the title, a big countdown to its end, and a bar of its progress. **Auto** plays
  the log through, one item after another, and wraps at the end. **Fade/Stop** fades out what is
  playing. **Stop After** lets the current item finish and then stops.
- **Next** and **Go**: the cued item, and the button that puts it on air now. Space is Go too.

Under that are three tabs, for running the show: **Live**, **Hot Buttons** and **Special Events**. The blue
bar along the bottom has the station's logo, name and frequency, the temperature outside and the
station's clock, with a green button at each end:

- **Menu** opens the settings: **AutoSweep** (the Legal IDs) and **Station** (call sign, frequency, logo,
  temperature).
- **Catalog** opens what the log is made from: the **Library**, **Spots** and **Breaks**.

Press the button again, or a tab, to go back to the show. The clock is the server's real one, which is
also what the hour is measured by. The monitor on the desk shows the same things live, readable from
a few blocks away.

### Live: the log

The **Live** tab is the running order. Each row shows the time of day it will start and how long it
plays. Click a row to select it (it gets a dark outline), then:

- **Cue** it, move it **Up** or **Down**, or **Remove** it. After a removal the row that moved into its place is
  selected, so pressing Remove again removes that one. **Unselect** lets go of the row.
- Set its **Length**, as minutes and seconds: `2:35`. The row fades out to end then. **All of it** goes back
  to the item's own length. A length you set is marked with `=`.

New rows go after the selected one, or at the end when none is selected. **Fill** puts the whole library
in the log, **Shuffle** does the same in random order, and **Clear** empties it.

### An hour that comes out even

**+ Music** adds a row that plays songs from the library until a time you set, then fades. Its **Until** field is
minutes and seconds past the hour, such as `52:30`; **The Legal ID** makes it play until the ID is due.
Songs are picked at random and none repeats until the whole library has played. A typical hour:

1. Music until `20:00`, then a break.
2. Music until `50:00`, then a break.
3. Music until the Legal ID, then an AutoSweep row.

The log loops, so that is every hour. The line under the log says how the hour comes out: *Legal ID
row ends on the hour*, or how much before or after :00. If the hour is too long, the Legal ID still airs on time when
**AutoSweep** is on, and cuts or fades what is playing. With no Legal ID set up, nothing is cut.

### Hot buttons

Eight one-press tracks, such as jingles, played out of the log's order. Set what each one plays from the
Library or Spots pages of the Catalog.

### Logo and temperature

On **Menu**, **Station**:

- **Logo** (operators only): type where a picture is and press **Set**: a web address, a file in a resource pack you have on
  (`mypack:textures/logo.png`), or the name of a file you put in the folder that **Folder** opens
  (`theatrical/logos` in your game folder). PNG, JPG, GIF and BMP work;
  it is made small and saved with the station, so everyone sees it.
- **Outside** switches the temperature between Fahrenheit, Celsius and not shown. With City Super Mod
  installed it is that mod's outdoor temperature; without it, it is worked out from the biome, the
  height, the time of day and the weather.

## Special events

### Talk on the air

Press **Go live** on the **Special Events** tab and talk. Everyone listening to the station, on a radio, a
studio speaker or another mod's portable radio, hears you, and the music goes down under your voice.
Press **Stop talking** when you are done. *MIC LIVE* stays at the top of your screen for as long as your
microphone is open, also with the AirDeck closed.

- The main microphone is for operators (level 2), one at a time.
- **Guests off/on** turns on guest mode: a second microphone beside the main one, which anyone at the desk
  may use. The host and the guest hear each other. Turning guest mode off cuts the guest.
- An operator who finds the microphone in use can press **Cut mic**.
- The microphone closes by itself if you go more than 16 blocks from the workstation.
- You do not hear yourself, only the music going down.
- It uses your computer's default microphone, or the one picked in LDIC's sound settings when that mod is
  installed. With City Super Mod's Technology module, its microphone settings (on or off, gain,
  automatic gain) apply here too.
- The server can turn microphones off, or open the main one to everybody: see
  [Configuration](../reference/configuration.md#radio).

### Live streams

The same tab lists the streams the station can take on air: the ones the server sets
in its configuration, then any the station's operators added. Select one, then:

- **Take live** puts it on air now. It stays on until you press **Fade/Stop** or **Go** on
  something else; the countdown counts up while it runs.
- **Add to log** schedules it for the **Length** you type, in minutes and seconds (`7:30`), at the selected
  point of the log, so Auto plays it between songs and moves on when its time is up.

The stream's now-playing text, when it sends one, shows on the AirDeck and on portable radios that
display it.

What plays: Shoutcast and Icecast streams (MP3 or AAC), `.m3u` and `.pls` playlists that point
at one, and HLS streams (`.m3u8`, unencrypted). Each player's game connects to the stream itself,
so it must be reachable from the internet; addresses on a local network or the player's own
computer are refused.

Server operators (level 2) see **Name** and **URL** fields and **Remove** on this tab and can add
the station's own streams, unless the server turned that off (`opsMayAddStreams`). The server's
list is set with `liveStreams`, and starts with KSRW 92.5 FM Bishop and NOAA Weather Radio from
Oxnard, Reno and Boston; see [Configuration](../reference/configuration.md#radio).

## Spots and ad breaks

A **spot** is a recording that is not music: an ad, a news report, the weather. The **Spots** page of the
**Catalog** lists the ones this station can use. Operators (level 2) add one by typing a **Name** and where
the recording is, then **Add**. It can be an MP3 or an OGG (Vorbis) file, either at a web address or in a
resource pack (`mypack:radio/ad.ogg`). A listener without that resource pack hears silence in its
place, so use one that the server gives to everyone. The game reads the file to measure its length,
so it takes a moment to appear. From there, **Add to log** plays a spot on its own, and **Set as hot**
puts it on a hot button.

A **break** is a set of spots that airs as one item. To make one:

1. On the Catalog's **Breaks** page, press **New** and give the break a name.
2. On the **Spots** page, or in the **Library**, select an item and press **Add to** *(its name)*. Repeat
   for each one, in the order they should air. A break can be as long as you like.
3. Back on **Breaks**, change the order with **Up** and **Down**, or remove an item with
   **Take out**.

Then choose when it airs, either way or both:

- **Add to log** puts the break in the running order.
- **Airs at** plays it at set times past every hour, up to four of them, to the second: `20:00,52:30`. A
  number alone is minutes, so `20,50` works too. It waits for the current song to end, then the log
  carries on where it was. It needs **Auto** on.

Once a break starts, every spot in it plays, then the station moves on.

## AutoSweep and the Legal ID

Real stations identify themselves at the top of every hour. **AutoSweep** does that for yours: it
starts the **Legal ID** just early enough to end on the hour, by the server's real-world clock and not
the game's day, and then moves the log on. Turn it on with the **AutoSweep off/on** button, under **Menu**. It
works while the station is on air with **Auto** on.

- **Style: Cut** starts the ID on top of the song and cuts the song off partway through.
  **Style: Fade** fades the song out, then plays the ID.
- Afterwards the log jumps to its next **AutoSweep** row and goes on after it, so you can line up what follows each
  hour. With no such row it plays the next item.
- After a Legal ID the station always carries on, even with **Auto** off or **Stop After** on.
- To choose which ID airs at a point in the log, select the ID and press **Add this ID to log**. With none
  selected, the row takes whichever is next in turn. You can change a row's ID later: select it on the Live tab and
  press the ID's name.
- If the log reaches an AutoSweep row by itself, the ID airs right away.
- An ID that aired in the ten minutes before the hour, from its row or from **Sweep now**, counts as
  that hour's, and AutoSweep does not repeat it. The page says so.
- During an ad break, the current spot finishes, the ID airs, and the break carries on.
- A live stream comes back after the ID.
- **Sweep now** runs one at once.

A station can keep up to eight IDs, and takes them in turn; one that is stopped before its end keeps its
turn. There are two kinds:

- **A recording**: select it on the **Spots** page and press **Use as Legal ID**.
- **Spoken text**: type it on the **AutoSweep** page, choose a voice and press **Add**. `{call}` and
  `{freq}` become the station's call sign and frequency. For example: *You are listening to
  {call} {freq} FM. Independence, California. Serving the Eastern Sierra.* If the voice reads a
  call sign as a word, type its letters with spaces: *K S R W*.

!!! note

    Spoken IDs use the voices of
    [City Super Mod](https://github.com/Mica-Technologies/minecraft-city-super-mod)'s Text to
    Speech module, so the server and the players need it installed, in a version newer than
    2026.12.22. Without it the station skips spoken IDs and still plays recorded ones.

## The studio

| Block | What it does |
|---|---|
| **On-Air Console** | A two-block broadcast console. Right-click it to open the mixer: twelve labelled faders, dragged or scrolled. The faders on the console move with it for everyone. Its four VU meters follow the nearest station's music. |
| **Playout Workstation** | The station itself. |
| **Studio Monitor Speaker** | Plays the nearest workstation's station (within 16 blocks). |
| **Tabletop Radio** | Plays whatever station it is tuned to, if an antenna carrying it reaches this far. |
| **FM Broadcast Antenna** | Carries a station over the air; right-click it for the transmitter screen. |
| **Antenna Mast Section** | Steel lattice mast to raise the antenna. |
| **Broadcast Equipment Rack** | A two-block rack full of station gear with blinking lights. Decorative. |
| **Boom-Arm Studio Mic**, **Studio Mic on Stand**, **Studio Headset** | Decorative. The stand mic is two blocks tall. |
| **Office Desktop Tower** | Decorative. |
| **Studio Table** | Desk pieces that join into one long desk, an L or a U. Legs appear only at the outer corners. |
| **Rusty the Mule** | The studio mascot: a cowboy mule doll who turns his head to watch whoever is nearest. |

## Portable radios from other mods

A mod with hand-held radios or walkie-talkies can tune them to LDEncore stations through
`dev.theatricalmod.theatrical.api.radio.PortableRadio`, called by reflection, so neither mod needs
the other. A portable radio plays the station at its holder's ear, a little quieter at the edge of
coverage, and can show the signal strength, the now-playing text and which frequencies can be
received where it is.

The same API lets a mod's speaker system, such as a paging panel with ceiling speakers, play a
station. The signal is received at the panel, so the speakers may be in a basement or anywhere else
the station does not reach. The mod sets how far its speakers carry, and can silence the program for
a page and bring it back without the station having to reconnect.

## Listening

- Each player's game streams the audio itself, so everyone hears the same song at the same point.
  A player arriving mid-song joins it where it is.
- Volume follows the **Jukebox/Note Blocks** slider (and the master volume), and fades with
  distance from the radio or speaker; each radio has its own volume too.
- Audio is skipped, and nothing is downloaded, while your Jukebox/Note Blocks or master volume is
  at zero.
- The radio sets its sound channels aside as soon as the game's sound starts, so it keeps playing
  among busy traffic and other mods' sounds. If something else has taken every channel first, the
  log says `Radio: OpenAL has no free sound source` and the radio stays quiet until one frees up.
- If the meters move but you hear nothing, look in the log for lines starting `Radio:`; they say
  what stopped the audio (a download, a stream, the decoder or the sound channels).
- The first play of a track downloads it (a few megabytes); later plays come from the cache. A
  live stream is never cached; if it drops, the radio tries it again every ten seconds.
- The radio options, including turning station audio off, are in
  [Configuration](../reference/configuration.md#radio).
