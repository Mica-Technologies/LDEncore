# Radio station

LDEncore can put a working FM radio station in your world. A **playout workstation** plays music
through the day and an **FM antenna** carries it over the air. Anyone near a **tabletop radio**
tuned to its frequency, or near the studio's monitor speakers, hears it. The rest of the studio
is set dressing that comes alive: an on-air console whose meters move with the music, mics,
headsets, a desktop tower, an equipment rack with blinking gear, and a desk to put it all on.

The music is the **Alto Radio** library, by Mica Technologies: 41 tracks, streamed to each
player's game when they first hear them and kept on disk afterwards.

## Build a station

1. Place a **Playout Workstation** on a **Studio Table**. Its monitor faces you.
2. Build an antenna: stack **Antenna Mast Sections** as high as you like and put an
   **FM Broadcast Antenna** on top. The antenna must be within 48 blocks of the workstation, where
   it picks up the studio feed.
3. Right-click the workstation and press **Go**. The station is on air.
4. Place a **Tabletop Radio** anywhere in the antenna's range, right-click it and tune it to the
   station's frequency (101.1 FM unless you changed it).

Right-click the antenna to see what it is carrying and how far it reaches. Range grows with height:
64 blocks at sea level, 12 more for every block above it, up to 1024. A tall mast on a hill
covers a city.

!!! tip

    Studio Monitor Speakers within 16 blocks of a workstation play its station directly, with no
    antenna. Right-click one to step its volume down; past silent it comes back to full.

## The playout screen

The workstation's screen is laid out like the playout software real stations use:

- **On air**: the title, a big countdown to its end, and a bar of its progress. **Auto** plays
  the log through, one track after another, and wraps at the end. **Fade/Stop** fades out what is
  playing. **Stop After** lets the current track finish and then stops.
- **Next** and **Go**: the cued track, and the button that puts it on air now. Space is Go too.
- **Log**: the running order. Each row shows how long until it starts. Select a row, then
  **Cue** it, move it **Up** or **Down**, or **Remove** it. **Fill** puts the whole library in the
  log, **Shuffle** does the same in random order, and **Clear** empties it.
- **Hot Buttons**: eight one-press tracks, such as jingles, played out of the log's order.
- **Library**: every track. Select one, then **Add to log**, or assign it to a hot button.
- **Footer**: the station's call sign (type it, up to eight letters and numbers) and its
  frequency (FM, 87.9 to 107.9 in steps of 0.2).

The monitor on the desk shows the same thing live, readable from a few blocks away.

## The studio

| Block | What it does |
|---|---|
| **On-Air Console** | A two-block broadcast console. Click a fader on its top to set it. Its four VU meters follow the nearest station's music. |
| **Playout Workstation** | The station itself. |
| **Studio Monitor Speaker** | Plays the nearest workstation's station (within 16 blocks). |
| **Tabletop Radio** | Plays whatever station it is tuned to, if an antenna carrying it reaches this far. |
| **FM Broadcast Antenna** | Carries the nearest workstation's station (within 48 blocks) over the air. |
| **Antenna Mast Section** | Steel lattice mast to raise the antenna. |
| **Broadcast Equipment Rack** | A two-block rack full of station gear with blinking lights. Decorative. |
| **Boom-Arm Studio Mic**, **Studio Mic on Stand**, **Studio Headset** | Decorative. The stand mic is two blocks tall. |
| **Office Desktop Tower** | Decorative. |
| **Studio Table** | Desk pieces that join into one long desk, an L or a U. Legs appear only at the outer corners. |
| **Rusty the Mule** | The studio mascot: a cowboy mule doll who turns his head to watch whoever is nearest. |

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
  what stopped the audio (a download, the decoder or the sound channels).
- The first play of a track downloads it (a few megabytes); later plays come from the cache.
- The radio options, including turning station audio off, are in
  [Configuration](../reference/configuration.md#radio).
