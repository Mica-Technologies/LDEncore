# LDEncore fork changelog

Changes made by **Mica Technologies** in this unofficial fork of
[Theatrical](https://github.com/theatricalmod/theatrical-forge). Upstream never kept a changelog
file, so this is the only one in the repository; its scope is fork changes only.

Two things to know about the versions below:

- Headings are the **date-based release tags this repo publishes** (`YYYY.MM.DD`), not upstream's
  semver. The two schemes are unrelated.
- Each release records the **upstream release it is based on**. That is the same value as
  `upstream_version` in `gradle.properties`, which the release workflow prints in every GitHub
  release body.

**Licence note.** Theatrical is Apache-2.0. Every inherited file this fork modifies carries a
"CHANGED FROM UPSTREAM" notice at the top of the file. Files whose format cannot carry a comment
(JSON, images, jars) are recorded in the *Modified files without comment support* list under the
release that changed them, so the section 4(b) notice requirement is still met.

The file is named `CHANGELOG-FORK.md` rather than `CHANGELOG.md` to match the sibling Mica forks,
where the bare name is reserved for an upstream mirror.

Two lines of the mod are published from this repository and both are recorded here: the
**1.12.2 port** (the `1.12` branch, jars `LDEncore-1.12.2-<version>.jar`) and the frozen
**1.16.4 baseline** (the `1.16.3` branch, jars `LDEncore-<version>-forge-mc1.16.jar`). Each
branch carries the canonical copy of its own section.

---

# 1.12.2 line

## Unreleased

Nothing yet.

## 2026.12.23+1

### Added

- **Talk on the air.** *Go live* on the AirDeck's new Special Events tab puts your own microphone on the
  station, over the music, which goes down under it. Every radio, studio speaker and other mod's
  portable radio playing the station carries it. *MIC LIVE* stays on the talker's screen while it is open. New
  options `allowMicrophone` and `microphoneOpsOnly`. The main microphone is for operators; they can turn on
  *guest mode*, which gives anyone at the desk a second one beside it. City Super Mod's microphone
  settings apply when its Technology module is installed. The voice is sent only to clients that are
  playing the station, about 8 KB a second each.
- **Rows that play music until a time.** *+ Music* on the log picks songs from the library, without
  repeats, until a minute and second past the hour or until the Legal ID is due, and fades out on it. A line under
  the log says how far before or after :00 its Legal ID row ends.
- **A set length for any log row**, to the second. The item fades out to end on it.
- **Spots and recorded Legal IDs can be OGG as well as MP3, and can come from a resource pack**
  (`mypack:radio/ad.ogg`) as well as a web address.
- **A station logo**, from a web address, a resource pack or a picture file, on the AirDeck and the desk's monitor.
- **The temperature outside** on the AirDeck and the monitor, in Fahrenheit, Celsius or not at all.
  It is City Super Mod's temperature where that mod is installed.
- An AutoSweep row can name the Legal ID it airs, and it can be changed on the log.

### Changed

- **The AirDeck has three tabs**: Live (the log), Hot Buttons and Special Events (the microphone and live
  streams). AutoSweep, the Legal IDs and the station's settings are under a green *Menu* button at the bottom left; the library, spots and
  breaks are under a green *Catalog* button at the bottom right. The screen is slightly larger.
- **The Legal ID now ends on the hour** instead of starting on it.
- Live streams in the log and the times of ad breaks are set in minutes and seconds. Those
  already saved keep their times.
- The log shows the time of day each row starts, and the AirDeck's clock is the server's real clock, which the hour
  is measured by. It used to show the game's time of day.
- What plays next is downloaded while the current song plays, so its first play does not start with silence.

### Fixed

- **The station went off air after a Legal ID** when Auto was off or Stop After was still on. It now always goes on
  with the log, and Stop After switches itself off once it has stopped the station.
- **Removing a row could take several clicks.** The selection could not be seen on the row on air or the one cued, a
  second click on a row deselected it, and every removal lost the selection. The selected row now has an
  outline, stays selected when clicked again, and hands over to the row that takes its place.
- **The wrong Legal ID aired** when a station had several: a log row did not remember which one was meant, and an ID
  that was cut off still used up its turn.

## 2026.12.23

### Added

- **Ad breaks on the Encore AirDeck.** A break is a named set of spots (ads, news, weather) that
  airs as one item: every spot in order, then on with the log. It can sit in the log, air at up to
  four set minutes past every hour once the current item ends, or both. Spots come from the
  library or from an MP3 web address an operator types on the new Spots tab; the player's game
  downloads it, measures its length and caches it.
- **AutoSweep and Legal IDs.** With AutoSweep on, a station in Auto airs its Legal ID at the top of
  every real-world hour. *Cut* starts the ID over the song and cuts the song off partway through;
  *Fade* fades the song out first. The log then jumps to its next AutoSweep row, or to the next
  item if it has none. During a break the current spot finishes, the ID airs, and the break carries
  on; a live stream comes back after the ID. An AutoSweep row the log reaches by itself airs the ID
  at once, and within ten minutes of the hour it counts as that hour's. AutoSweep is off until
  someone turns it on. A station keeps up to eight IDs and takes them in turn.
- **Spoken Legal IDs, with City Super Mod.** An ID can be text, with `{call}` and `{freq}` filled
  in, read by a voice chosen per ID. The voices are City Super Mod's Text to Speech module, looked
  up at run time: nothing is bundled, and without a version that offers it spoken IDs are skipped
  and recorded ones still air.
- New log rows go after the selected row instead of always at the end.
- **Speaker systems from other mods.** `PortableRadio.tuneSpeakers` lets another mod's paging or
  intercom system play a station over many fixed speakers. The signal is judged at the system's
  receiver rather than at each speaker, the speakers have a hearing range of their own, and the
  sound glides between them as the player walks. At volume 0 the station keeps running unheard, so
  a page can talk over it. `apiVersion()` stays 1; callers look the method up by name.

### Changed

- `radio.opsMayAddStreams` now also covers the MP3 addresses on the Spots tab.
- A radio another mod tunes through `PortableRadio` may be up to 1088 blocks from the player
  (128 before), since a system's receiver can be well away from its speakers. Scans stay at 128.

## 2026.12.21

### Added

- **Live Events on the Encore AirDeck.** A fourth tab on the playout workstation takes an internet
  stream on air: Take live puts it on now and keeps it there until Stop, Add to log schedules it
  for a set length (5 minutes to 4 hours) between songs. Shoutcast/Icecast MP3 and AAC streams,
  `.m3u`/`.pls` playlists and HLS (`.m3u8`, MPEG-TS or packed AAC segments, unencrypted) all play,
  and the stream's now-playing text shows on the AirDeck and on radios that display it. The
  server lists the streams in the new `radio.liveStreams` config option (`Name|address`), which
  starts with KSRW 92.5 FM Bishop and three NOAA Weather Radio stations; with
  `radio.opsMayAddStreams` on, operators (level 2) can add and remove their own per station. Only
  `http` and `https` addresses are accepted, and each player's game refuses to connect to a
  loopback or private-network address, redirects included.
- **Transmitter screen.** Right-click an FM antenna to set its range, the station it carries
  (the nearest, as before, or a chosen one) and its frequency. Range is set per antenna, up to the
  new `radio.transmitterRangeLimit` (16384 blocks by default). Height no longer matters: a new
  antenna starts at `radio.defaultRange` (1024 blocks), which replaces `baseRange`,
  `rangePerBlockOfHeight` and `maxRange`, and existing antennas start there too when first loaded.
  Coverage is a simple distance check, so a long range costs no ticks.
- **One station on several frequencies.** An antenna can broadcast its station on a frequency of
  its own, so the same programme can be on 92.5 near the studio and 96.5 in another town.
- **Mixer screen for the on-air console.** Right-click the console to open a full-size mixer with
  twelve labelled faders (drag or scroll). The faders on the console in the world follow it live,
  for everyone.
- **Portable radios from other mods.** `dev.theatricalmod.theatrical.api.radio.PortableRadio` is a
  small client-side API that a mod with a hand-held radio can call by reflection: tune a radio at
  a position to a frequency, and LDEncore plays the station there at a strength that falls off
  with distance from the antenna, and reports the signal, the now-playing text and the frequencies
  that can be received. Neither mod depends on the other. The server answers at most every few
  ticks per player, and only for positions near that player.
- **Switched LED fixtures when there is no controller.** An LED fixture in Auto that hears no DMX
  used to come on and stay on, and redstone could not turn it off. Now it works like a CSM light:
  right-click cycles Redstone (lit while it or its run has a signal), Manual Off and Manual On,
  across the whole run, with the choice shown above the hotbar. Manual On is the default, so
  fixtures already placed still light the room. Sneak + right-click opens the screen.
- **White versions of the dark LED fixtures**: Lighting Track, RGB LED Track Light, RGB LED Linear
  Pendant and RGB LED Lantern Sconce. Craft them with white dye in place of black, or recolour
  one fixture with a dye in either direction.
- **Aim many track lights with the wrench.** Right-click track lights to select them (up to 256),
  then right-click the spot to light and every selected head turns to point at it. Sneak +
  right-click a head to copy its aim, then right-click other heads to paste it; sneak +
  right-click anything else to clear. The selection is kept on the wrench.

### Changed

- **Stations and antennas are kept in the world's save data**, not only in their blocks. A radio
  now keeps its signal when the studio's or the antenna's chunk unloads, and finds it again when it
  comes back in range, which before could leave a portable or tabletop radio silent until it was
  retuned. Existing stations and antennas are taken over the first time their block loads; a
  copied workstation (`/clone`, a structure block, a paste) becomes a new station with the same
  log, instead of a second view of the original.
- The on-air console's faders are no longer moved by clicking them in the world; right-click opens
  the mixer screen instead.
- The AirDeck's version line reads 1.1.

### Dependencies

- **JAAD 0.8.7** (public domain), the AAC decoder the live streams need, is bundled in the jar
  under the relocated package `dev.theatricalmod.theatrical.shadow.net.sourceforge.jaad`. Its
  `javax.sound` service registration is left out, so it does not register itself with Java Sound.

### Files without comment support

All new and fork-authored:

- `assets/theatrical/blockstates/`, `models/block/led/`, `models/item/` and `recipes/` --
  `led_track_white`, `led_track_head_white`, `led_linear_pendant_white` and
  `led_sconce_lantern_white`; and the recolouring recipes `<fixture>_dye_white` and
  `<fixture>_dye_black` for those four fixtures.
- `assets/theatrical/lang/en_us.lang` -- names of the four white fixtures.

## 2026.12.14

### Fixed

- **Station audio plays in packs with a deserialization filter.** The MP3 decoder loads one of its
  tables through Java deserialization the first time it runs. Security mods that filter
  deserialization, such as PipeBlocker in the Alto pack, refuse it, so every track failed to decode
  and the station was silent while the meters on the studio equipment still moved. The radio now
  reads that table itself before the decoder starts. A decoder failure of this kind is also logged
  as a `Radio: could not play` warning instead of a bare stack trace.
- **Station audio plays in busy modpacks.** A radio asked OpenAL for a sound source only when a
  station came on. In a pack where other mods also play sound through OpenAL directly (vehicle
  engines, for instance), the few sources left over could all be in use. The radio then either
  stayed silent while starting a new decoder thread every tick, or, when another thread cleared
  the error first, went on with a source number that was not its own, which can garble both
  sounds. The radio now sets its sources aside as soon as the game's sound system starts and reuses
  them for every track, detects a refused request reliably, never touches a source after the sound
  system restarts, and waits instead of retrying every tick.
- **Radio volume no longer counts master volume twice.** The game already applies master volume
  to everything OpenAL plays; the radio multiplied it in again, so it was quieter than intended
  whenever master was below 100%.
- **Bad downloads are not cached as tracks.** A web page, a text error response or a download cut
  short used to be saved in the radio cache as if it were the MP3, and played back as noise from
  then on. Downloads are now checked for an audio type, the full length and an MP3 header, and a
  cached file that is not an MP3 is fetched again.

## 2026.12.06+1

### Added

- **A working FM radio station.** A Playout Workstation runs a station: a log of tracks from the
  Alto Radio library played one after another, with Auto, Fade/Stop, Stop After, Go, eight hot
  buttons, a call sign and a frequency, all on a screen laid out like broadcast playout software,
  and the same view live on its monitor in the world. An FM Broadcast Antenna within 48 blocks
  carries it over the air, further the higher it stands (64 blocks at sea level, up to 1024 on a
  tall mast of Antenna Mast Sections). A new Tabletop Radio tunes to the frequency and plays it;
  Studio Monitor Speakers play the nearest workstation directly. The server keeps the station's
  time, and each player's game streams the audio itself, so everyone hears the same point of the
  same song. Tracks are downloaded on first play and cached (`radio` config section).
- **Studio dressing:** an On-Air Console two blocks wide with clickable faders and four VU meters
  that follow the music, a Boom-Arm Studio Mic, a Studio Mic on Stand, a Studio Headset, an Office
  Desktop Tower, a two-block Broadcast Equipment Rack with blinking gear, and Studio Table pieces
  that join into long desks, Ls and Us. Plus Rusty the Mule, the studio's cowboy mascot, whose head
  follows whoever is nearest.
- **JLayer 1.0.1** (LGPL-2.1) is now bundled in the jar, shaded and relocated like artnet4j, to
  decode the library's MP3s; see `NOTICE`.

### Fixed

- **DMX cables now plug into flat fixtures.** A cable's arm ends at the edge of its block, so
  beside or under a flat LED fixture (a panel, troffer, downlight, batten, sconce or strip) it
  stopped in mid air, short of the light it was feeding. The fixture now draws a short lead from
  the cable to its own body: straight in when the body is in line, otherwise in and across to the
  nearest point of it.

## 2026.11.15

### Changed

- **Stop releases the cue.** The desk's Stop button and `/encore stop` used to leave the cue on
  stage, so its effects kept running and the grand master could not take them down: a rig whose
  heads were driven by cue effects could not be blacked out. Stop now releases the cue (its
  effects stop; the faders keep the last look), so Stop then grand master 0 is dark.

### Added

- **Blackout.** A latched **BO** button on the desk screen and `/encore blackout` make the desk
  send nothing at all, effects included, without losing its place in the stack. It is saved with
  the desk.
- **LED fixtures that double as room lights**: the **RGB LED Strip** (a thin strip for any floor,
  ceiling or wall), the **Batten** and **Linear Pendant** (slim strip lights in the style of
  Lithonia strips and the Cree Stylus, joining end to end like the strip), the **Troffer**,
  **Flat Panel**, **Downlight** and **High-Bay**, three wall **Sconces** (half-shell, vanity,
  lantern), **Track Lights** (small heads on ceiling track, aimed from their screen, whose room
  light lands where they point) with plain **Lighting Track** to run between them, and a
  **Suspension Cable** that stacks down from a ceiling or truss to hang any of them lower.
- **Room light on the moving head.** Its screen gains the same Show / Room / Auto mode. It has no
  House channel, since one would move every channel after it and break existing patches, so Auto
  goes to room light on redstone or when no DMX arrives. In Room the head points straight away
  from its mount at full open white. Show stays the default, so existing rigs are unchanged.
  - **Show, Room or Auto.** In Show it is an RGB fixture on five DMX channels (red, green, blue,
    dimmer, house). In Room it is a plain warm-white light. Auto switches to room light when the
    House channel is up, on a redstone signal, or when no DMX has arrived for a few seconds, so a
    venue whose show runs on a schedule gets its everyday lighting back when the show stops.
  - **Runs.** Strips, battens and pendants end to end join into a run with one address, one mode
    and one cable. Pixel mode gives each segment its own colour for chases. A stand-alone fixture
    placed beside another of its kind takes its settings, so a grid of panels shares an address.
  - **Room light reaches the floor.** A fixture in room light keeps an invisible full-brightness
    block just above the floor beneath it (one per two segments of a run), the same idea as City
    Super Mod's bright lights, built separately: LDEncore does not need CSM, and the two never
    replace each other's light blocks. In show mode there is none, so a chase costs nothing in
    light updates. New `roomLight` config options cover it.

### Files without comment support

All new and fork-authored (none has an upstream counterpart), listed here because JSON and PNG
cannot carry the notice the Java sources do:

- `assets/theatrical/blockstates/` -- `led_strip`, `led_batten`, `led_linear_pendant`,
  `led_troffer`, `led_panel`, `led_downlight`, `led_highbay`, `suspension_cable`,
  `led_sconce_shell`, `led_sconce_vanity`, `led_sconce_lantern`, `led_track`, `led_track_head`.
- `assets/theatrical/models/block/led/*.json` and `assets/theatrical/models/item/` -- the same
  blocks' block and item models.
- `assets/theatrical/recipes/` -- the same thirteen blocks' recipes.
- `assets/theatrical/textures/blocks/led/*.png` -- LED channel, housings, lenses and cable.

## 2026.11.05

### Added

- **Forge Energy over power cable and truss.** A moving head no longer needs a generator or
  battery touching it:
  - **Truss and IWB carry FE** to every moving head and dimmer rack touching them. A run of
    truss and bar blocks is one network, so one feed powers a whole bar.
  - **The Power Cable carries FE.** Upstream wired it as a second dimmed power cable, so it
    carried nothing a head could use. It now connects to truss, bars, heads and anything that
    takes or gives FE, and pulls from storage blocks that do not push their energy out.
  - Nothing is stored or lost on the way: energy goes straight to the heads that need it, then
    to dimmer racks, and never into other mods' blocks. A power cable placed in an older world
    switches over by itself.

## 2026.11.04+1

### Added

- **The LDEncore Wiki**, published at <https://mica-technologies.github.io/LDEncore/> from the
  `docs/` folder: setup guides for rigging, dimmed power, moving heads, the lighting desk,
  Art-Net and DMX to redstone, a block and DMX channel reference, every configuration option, and
  troubleshooting. It needs neither Patchouli nor The One Probe, so it covers packs that ship
  without the in-game guide.
- **Shows that run by themselves.** The lighting desk can now play a show with nobody at it:
  - **Hold times and loops.** A cue can hold for a set time after fading in and then move on by
    itself. With Loop on, the stack goes back to the cue the run started from after the last one,
    for ever.
  - **Auto-start and resume.** With Auto on, a desk starts playing by itself whenever it loads.
    A show that is playing when the world saves picks up where it was when the area loads again,
    after a restart included.
  - **Time-of-day triggers.** A cue can be set to play at a time of day, so house lights can come
    up at dawn and the show start at dusk.
  - **An effects engine.** Effects write a waveform (sine, triangle, saw, square, strobe or
    random) onto any of the desk's 512 channels, with a phase spread across them: pan and tilt
    sweeps, colour rainbows, chases, pulses and strobes. They run on the desk all the time, or
    with a particular cue, and they let one desk drive far more than its twelve faders.
  - **`/encore`**, an operator command for playing, stopping and stepping a desk, recording cues
    and setting their times, and adding and clearing effects, from chat, command blocks or tools.
  - The desk screen gains a Hold field and Stop, Loop and Auto buttons, and says "Playing" while
    the stack runs.

### Changed

- The mod list's website link (`mcmod.info`) points at the wiki instead of the repository.
- **A redstone pulse into a lighting desk is always Go.** In program mode it now switches to run
  mode and plays, where before a pulse recorded the faders over the current cue.
- **A busy lighting rig costs far less.** Measured on 64 moving heads (the full figures are on the
  wiki's Performance page):
  - Each fixture part is drawn from a display list instead of one draw call per quad every frame:
    31 to 6 µs a head on the client.
  - A desk sends its universe only when it changes, plus a keep-alive once a second, instead of
    every tick to every nearby player: 124 to 8 µs a tick for a steady look, and about a tenth of
    the network traffic.
  - The real light where beams land is moved within a time budget per tick
    (`fixtures.lightUpdateBudgetMillis`, new, default 2 ms), so 64 heads re-aimed together no
    longer stall the server: the worst tick went from 199 ms to 10 ms. The beams themselves
    still move at once; only the light on the floor can trail them under load.
  - A beam's light follows it only once the beam has settled for half a second, or once a second
    while it keeps moving, instead of on every trace: a sweeping rig makes about a tenth of the
    light updates.

### Fixed

- **A lighting desk lost all its cues on every redstone pulse**, and a dimmer rack lost its patch
  or a fixture its address when turned with the wrench. On 1.12, Forge replaces a modded block's
  tile entity whenever the block's state changes, unless the tile says otherwise. Every LDEncore
  tile now keeps itself across a state change.
- **Fades land exactly on their target.** The per-tick fade step was stored in a byte: a short
  fade across a large change overflowed, and a fade could stop a step or two short, which a
  looping show would compound.
- **A beam no longer overwrites a block a player built where its light was.** It moves its light
  elsewhere instead.

### Modified files without comment support

- `mcmod.info` -- `url` now points at the wiki.

## 2026.11.04

Translated from upstream **Theatrical 0.7.2** (the final state of the archived `1.16.3` branch).

**This is Theatrical on Forge 1.12.2.** Everything the 1.16.4 mod does, this does: fresnels and
moving heads that hang from truss and cast real beams, DMX and socapex cabling, dimmer racks and
distros, a twelve-fader lighting desk with cues, an Art-Net interface that takes a feed from real
lighting software on your own machine, a DMX-to-redstone interface, the in-game guide and the
in-world overlay. The mod id is still `theatrical`, so packs and saves that name it keep working.

None of upstream's 1.16 source is compiled here. Every Java file was written after its 1.16
counterpart, file by file, against the 1.12.2 API, and each one carries a header saying which
upstream file it follows and what it does differently. The entries below are the record of that
work as it landed, newest first, including the upstream bugs fixed on the way.

### Added

- **Two bugs found by the first play-test on a real dedicated server.**
  - **A dimmer rack now finds a distro that was wired up after it.** The rack looks down its
    socapex cable once and remembers what it found, and the only thing that ever asks it to look
    again is a rack being placed or broken. So a rack put down before the cable and the distro it
    feeds -- which is the order anybody builds in -- remembered "nothing attached" for the rest
    of the session, and because the rack refuses a patch for a socket it has never seen, its
    screen silently dropped every patch made in it. An empty result is now treated as "nothing
    found yet" and re-checked once a second, which is what the DMX side already did; a run that
    did find something is still remembered and costs nothing.
  - **A light knocked off its bar is drawn where it actually is.** The falling fixture was
    turned to face the way it hung before being moved from the middle of its old block to the
    corner the model is drawn from, so the turn swung it around a pivot half a block out. A
    light facing north landed exactly right and the other three facings were drawn up to a full
    block away from the thing falling. Vanilla's own falling block does the two in the other
    order, and now so does this.
- **Three bugs found by the first hands-on play-test.**
  - **Saving and quitting, or joining, no longer drops the connection while a desk is running.**
    A lighting desk, an Art-Net interface or a test DMX block sends its universe to the players
    near it every few ticks, and it did so through a channel-wide "who is this for" setting
    that Forge wipes from the network thread whenever anybody connects or disconnects. A send
    caught in between failed inside the channel and Forge ended the player's connection with
    "A fatal error has occurred". In singleplayer that shut the world down on the way in or
    out; on a server, any player joining or leaving could kick whoever was near a running
    desk. Each player's packet is now built separately and handed to that player's own
    connection, which involves no shared setting at all. A player still being let in -- part
    way through Forge's own handshake, when the connection cannot carry a mod packet yet -- is
    left out until the handshake finishes.
  - **Removing an Art-Net interface, or leaving the world, frees the Art-Net port.** The
    client only gave up its socket when an interface changed address, so taking away the last
    interface kept UDP port 6454 bound until the game was closed, locking every other Art-Net
    program on the machine out of it. The socket now closes when nothing in view listens on it
    and on disconnect.
  - **A light that falls onto a path, a slab or a carpet lands instead of vanishing.** Resting
    on anything shorter than a full block, the falling fixture reported that block as where it
    was, found it occupied and deleted itself, item and all. It now lands in the space above,
    and if there is genuinely nowhere to put it, it drops as a broken item the way vanilla's
    falling sand drops itself. Inherited from upstream, which does the same.
  - **The probe overlay shows a socapex distro's channels.** It asked the distro for its
    socapex input without naming a side, and a distro only answers on the face its cable comes
    in on, so the line never appeared. Every face is now asked.
- **A fixture that loses its DMX goes dark.** Cut a DMX cable, or break the desk, Art-Net
  interface or test block feeding a run, and every fixture, dimmer rack and redstone interface
  that is no longer reached is sent every channel at zero, within about a second. Upstream left
  them frozen on whatever they last received, so a broken run looked exactly like a working
  one. Reconnecting brings them straight back.
- **Performance pass and bug sweep.** Three things that ran every tick regardless of whether
  anything had changed no longer do, and the bugs that hid behind them are fixed.
  - **A lit generic light no longer re-traces its beam four times a second forever.** Upstream
    asked only "is it powered", so a fixture that had been sitting still for an hour was still
    ray-tracing the room and pushing a block update to every player in range on every trace. It
    now traces when its aim can actually have moved, which for a generic light means when the
    positioner has moved it.
  - **The "has the aim changed" test now tests that.** Upstream compared against the two fields
    the renderer uses to interpolate between ticks, which are overwritten at the top of every
    tick -- so for a moving light, whose aim is derived from DMX, it was true on every tick, and
    for a generic light, whose aim is a stored value, it could never be true at all. The aim
    each trace was taken at is now recorded and compared against.
  - **A block update is only sent when the beam actually moved**, rather than on every trace.
  - **A fixture that dims without moving now dims its light.** The brightness of the invisible
    light block was only revised inside the "should I re-trace" branch, so fading a moving light
    to nothing left the room exactly as bright as it had been at full. Brightness now follows
    intensity whether or not the beam has moved.
  - **An Art-Net socket is closed when no interface listens on its address any more.** Upstream
    only ever opened them, so changing an interface's address left the old socket holding the
    Art-Net port for the rest of the session -- and because a socket bound to one address takes
    delivery ahead of one bound to all addresses, that abandoned socket went on quietly
    swallowing the traffic the new address was waiting for. This was found while testing: two
    interfaces on different addresses, and the one that had been changed simply never received
    anything.
- **The in-game guide, The One Probe overlay and three translations, ported.** The Patchouli
  guide is back, with both categories, all seven entries and their crafting pages; the in-world
  overlay shows a block's power, DMX address and channels, and its socapex channels; and the mod
  now speaks German, French and Hebrew as well as English.
  - The guide is titled *LDEncore Guide*, in keeping with the rest of the fork's naming.
  - The overlay is built differently, in our own words. Upstream had each block implement an
    interface whose method signature named The One Probe's own types, so ordinary blocks carried
    a reference to a mod that need not be installed. The lines are now built from the block's
    capabilities inside the compat package, which is only loaded when The One Probe is present,
    and a block earns the overlay by having the capability rather than by remembering to
    implement an interface. It also shows the DMX start address, which is the number a player
    has to match on their desk and which upstream left out, and a socapex receiver's channels,
    which upstream showed nothing for.
  - Both Patchouli and The One Probe stay optional. Neither is bundled and neither is required;
    a pack without them simply has no guide and no overlay.
  - **Translations.** German by Nicolas Pfeifer (nicode3141), French by SwiTeK and Hebrew by
    CrazyFish159, all contributed to upstream Theatrical under the Apache License 2.0 and never
    released there. This fork adopts them, converted to 1.12's `.lang` format and key names. The
    creative tab and the guide keep the fork's name in every language, being a name rather than
    a word to translate, and any string a contribution does not cover falls back to English.
  - Verified in a dev client: the guide opens and both its crafting pages resolve their recipes,
    the overlay reads "DMX address: 17 (7 channels)" off a moving light, and the game in German
    names the blocks in German.
- **Art-Net, ported.** An Art-Net interface block now receives real Art-Net from lighting
  software on the player's own machine and pushes it down the DMX cables in-game. The player who
  owns the interface reads the feed on their client and forwards it; the server accepts it only
  from that player, and only if they are an operator, since it is the one input that comes from
  outside the game.
  - The Art-Net clients are only created on the side that needs them. Upstream built the manager
    on the common proxy, so a dedicated server opened an Art-Net receive socket that nothing ever
    read from.
  - An address that cannot be bound no longer poisons itself. Upstream stored a client before
    starting it, so once a bind failed every later read on that address got a dead client back
    for the rest of the session -- and an interface is often configured before the network it
    names exists. The failure is now logged once and the address can be retried. The client map
    is synchronised too, where upstream's plain map was touched by both the network thread and
    the tile tick.
  - Sockets are closed when the game stops rather than only when a server stops, so leaving a
    single-player world back to the main menu no longer leaks one per address.
  - An unchanged universe is sent once a second instead of ten times, while a changing one still
    goes at the full rate, so a live cue does not lag.
  - **A real lighting console now works.** Upstream bound the socket to the single address typed
    into the interface, and a socket bound to one address does not receive packets sent to the
    broadcast address on most systems -- which is exactly how a physical desk emits Art-Net. A
    blank address, `0.0.0.0` or `all` now listens on every local interface, and that is the
    default for a newly placed interface; the address can still be set to a single interface,
    and the default is configurable.
  - **The screen says whether anything is arriving.** It now shows whether a socket is actually
    listening on the configured address and how long ago a universe last came in, alongside who
    owns the interface. Upstream showed none of this, and "is it reaching the game at all" is
    the first question anyone wiring up a console has.
  - Upstream's `ArtNetThread` is not carried over: nothing referenced it, its running flag was a
    constant false, and the Art-Net client already runs its own receive thread.
  - A DMX source no longer caches "nothing attached" forever. Upstream recorded the devices on
    a source's cable run the first time it looked and rebuilt that list only when something
    disturbed the network, so a source that looked before its neighbours had finished loading
    could stay dead until a player broke and replaced a block nearby. An empty result is now
    treated as "nothing found yet" and re-checked once a second, while a list with anything in
    it is still cached exactly as before. This is hardening against a race we reasoned about
    rather than a fix for a failure we reproduced.
  - Verified in a dev client against real Art-Net packets: a universe sent to the machine
    reaches the interface, is forwarded to the server, and lights a moving light wired to it,
    with a second interface on a different universe correctly seeing nothing. Broadcast Art-Net
    to 255.255.255.255 is received too, and the screen reports "Receiving Art-Net" while it
    flows.
- **Rendering, ported.** Fixtures are visible again: the fixture renderer draws a light's static,
  pan and tilt parts with its live pan and tilt, hanging correctly from a truss or an internally
  wired bar and flipping when a moving light is hung upside down, and casts the light beam,
  coloured and faded by the fixture's own DMX intensity and the beam-opacity config. The lighting
  desk's physical faders and their slots are drawn on the desk surface along with its step and
  mode, and a light knocked off its bar renders as it falls.
  - One structural difference from upstream, in our own words. On 1.16 a fixture's part models
    are registered for baking with a single call and then fetched from the model manager; 1.12
    has no such call, and the model manager only knows models reachable from a blockstate or an
    item model, which a fixture's parts are not. The fork loads and bakes them itself and hands
    them to the renderers, and registers their textures at stitch time. The parts are then drawn
    in their own local coordinates so that the pan and tilt rotations compose with them, where
    upstream's draw call bakes the block position into the vertices.
  - Two upstream bugs are fixed, in our own words. The lighting desk's physical faders never
    moved: the travel was computed in integer arithmetic, so every fader below full evaluated to
    no movement at all. And a DMX universe arriving at a client was stored but never pushed into
    the fixtures on that cable run, so a fixture's brightness and colour only ever changed for
    players who had the block's screen open. Both now behave as the desk and the lights obviously
    should.
  - The client no longer re-walks a provider's whole DMX cable run on every universe packet.
    Upstream discarded the cached device list each time, which for a provider sending every tick
    meant twenty full network walks a second, on the render thread. The list is rebuilt on a
    timer instead, so rewiring still shows up promptly.
- **Networking and every screen, ported.** All ten client/server packets and the six screens
  behind them: the DMX address screen shared by the moving light and the DMX-redstone
  interface, the Art-Net interface screen, the generic fixture's pan/tilt sliders, the dimmer
  rack's patch panel, and the basic lighting desk with its twelve faders, grand master, cue
  list and fade times. Right-clicking a block now opens its interface again.
  - The packet layer is hardened, in our own words. Every server-bound packet now resolves its
    block through one shared helper that checks the chunk is loaded, the tile is of the type
    the packet expects, and the sender is within reach, then runs the change on the server
    thread. Upstream took the position on the wire at face value and touched the world from
    the network thread, so a crafted or stale packet could edit a block the sender was nowhere
    near, or trip a concurrent-modification crash. Payloads are bounds-checked and clamped as
    well: a fader index outside the desk's range is dropped rather than indexing the array, and
    a zero or negative fade time no longer reaches the per-tick division that threw.
  - DMX universe updates are sent only to the players tracking that chunk. Upstream broadcast
    every provider's universe to every player in the dimension.
  - Two upstream bugs are fixed, in our own words. Patching a dimmer rack silently did nothing
    until the rack was energised, because the rack only looked for the distros on its socapex
    run after its power check, so an unpowered rack believed nothing was connected and refused
    every patch; the scan now happens first, which is when players actually patch. And the
    dimmer rack screen walked the whole socapex cable run once per rendered frame; the result
    is now reused for a second.
  - Two screens differ structurally from upstream: the moving light's and the redstone
    interface's DMX address screens were identical, and are now one shared base; and the
    generic fixture's sliders send at most one packet per tick instead of one per pixel of
    drag.
  - Verified in a dev client: each of the six screens opens, accepts a change and shows it
    again after being closed and reopened. On the lighting desk, moving faders and pressing
    Go records a cue, and the step and mode buttons move the desk between cues and between
    program and run mode.
- **Every block, item and tile entity, ported.** Truss, IWB, generic light, moving light,
  the four cables, dimmer rack, socapex distro, Art-Net interface, DMX-redstone interface,
  basic lighting desk, the illuminator light block, the dev-only test DMX block, the
  positioner and wrench, and the four crafting ingredients, with their tiles, the falling
  light entity, the config options (one `config/theatrical.cfg` with upstream's two
  categories), and all assets converted to the 1.12 layout (blockstates in Forge's format,
  textures under `blocks/`/`items/`, recipes using ore-dictionary ingredients, `en_us.lang`).
  The dimmed-power, socapex and DMX networks all run on the server.
  - Bug fixes on the way, in our own words: the dimmer rack read its DMX channels at the
    wrong offset and so put out nothing at any DMX address other than 0; the remote
    positioner aimed generic lights the wrong way on two of the four facings; dimmed power
    cables and cable tiles now save their state (a reloaded cable came back empty and did
    not flag its network); the network walkers only follow cable arms that actually connect
    (upstream's check always answered yes).
  - The dev-only test DMX block now accepts cable connections, so a cable run visibly
    attaches to it. Upstream's did not, which left the debugging block looking unwired even
    while it was driving the universe.
  - Fork-authored asset: a placeholder wrench texture. Upstream's wrench referenced a texture
    that was never shipped.
  - Verified in a dev client: every block places and renders, and a test DMX block feeding a
    cable run into a DMX-redstone interface lights redstone lamps, so the DMX network walker,
    the receiver and the redstone output all work end to end.
- **The API layer, ported.** Everything under `api/`: the DMX universe, the DMX provider and
  receiver capabilities and the per-world DMX network, the socapex provider/receiver
  capabilities and the per-world socapex network, the mod's own power capability, cable
  types and sides, and the fixture registry with the two built-in fixtures (fresnel and
  moving head). The capabilities register and the world networks attach and tick on a
  dedicated server. No blocks use any of it yet.
  - Two upstream bugs are fixed on the way, in our own words: a DMX receiver addressed within
    the last few channels of a universe no longer throws when values arrive (the copy is
    clamped to the end of the universe), and a receiver's last channel can now actually be
    written by `updateChannel` (an off-by-one refused it).
  - Two ports differ structurally from upstream so the API package stands alone: the network
    walkers follow cables through a new `ICable` interface instead of the cable block class,
    and fixture types have their tile-entity factory registered by the tiles package instead
    of naming the tile classes themselves. Baked-model handles are no longer stored on the
    common `Fixture` class (a client-only type on a dedicated server).
  - The world network capability objects are now the objects that get ticked; upstream
    attached one instance and ticked a different, default-constructed one.
  - The DMX receiver saves its start address and channel count itself.
- **The 1.12.2 line itself.** The branch now builds with the GregTechCEu buildscripts
  (RetroFuturaGradle, Gradle on JDK 21, mod on Java 8 via Jabel) like the sibling Mica 1.12.2
  mods, with the same date-tag versioning and GitHub Actions workflows as the 1.16 line. The
  mod registers on Forge 1.12.2 and logs its version; nothing else is ported yet.
- `mcmod.info` identifies the mod as LDEncore, credits Theatrical/Rushmead, and links to this
  repository.

### Changed

- **artnet4j is shaded and relocated** (`dev.theatricalmod.theatrical.shadow.ch.bildspur.artnet`)
  rather than merged into the jar as-is, so it cannot clash with another mod bundling the same
  library.
- **Releases are stamped and published more carefully.** The release workflow now writes the
  tag it is publishing into the build before building, and refuses to publish if the jar's
  version is anything else, so a release can no longer ship stamped as an earlier pre-release
  of the same commit. The jar is uploaded to a draft, read back by name, and only then
  published, so a release is never visible with its jar missing. Every pull request also boots
  a dedicated server, which catches client-only code reached from common code before it ships.
- The GregTechCEu buildscript is updated to the version the sibling Mica mods use; it tags
  CurseForge uploads as client- and server-side, which this fork does not use, so the jar is
  unchanged. RetroFuturaGradle stays at 1.4.7.

### Modified files without comment support

- `libs/artnet4j-0.6.1.jar` -- unchanged upstream file, now consumed through `shadowImplementation`
  and relocated at build time.
- `assets/theatrical/blockstates/*.json` -- rewritten in Forge's 1.12 blockstate format (cables keep
  upstream's multipart form); model references lose the `block/` prefix 1.12 does not use.
- `assets/theatrical/models/block/**/*.json` -- texture references moved to 1.12's `blocks/`
  folder; Blockbench's `credit`/`groups` metadata dropped; `lighting_console.json` had its UVs
  rescaled because 1.12 does not read `texture_size`.
- `assets/theatrical/models/item/*.json` -- texture references moved to `items/`; the Patchouli
  guide and the unused bundled-cable models are not carried over.
- `assets/theatrical/textures/**` -- moved from `block/` and `item/` to `blocks/` and `items/`;
  the `.psd` source file upstream shipped inside the jar is not carried over; `items/wrench.png`
  is new (fork-authored placeholder).
- `assets/theatrical/recipes/*.json` -- converted from 1.16 data-pack recipes: tag ingredients
  became ore-dictionary entries, coloured wool became `minecraft:wool` with metadata, the empty
  pattern row in the lighting desk recipe became a blank row.
- `assets/theatrical/lang/en_us.lang` -- generated from upstream's `en_us.json`, plus a name
  for the illuminator block, which upstream never gave one and which therefore showed its raw
  translation key in any overlay that named it.

---

# 1.16.4 line

## Unreleased

Based on upstream **Theatrical 0.7.2** (the final state of the archived `1.16.3` branch,
Minecraft 1.16.4 / Forge 35.1.37). No gameplay code has been changed yet.

### Changed

- **Build system rewritten** so the mod can be built again. Upstream used ForgeGradle 3 on Gradle
  4.9 and depended on jcenter and a The One Probe maven that no longer exist. The fork moves to
  ForgeGradle 6 on Gradle 8 (Java 17 to run Gradle, Java 8 toolchain for the mod), pulls The One
  Probe from McJty's maven and Patchouli/PatchouliProvider from BlameJared's, and drops the
  Powah/Lollipop dev-only runtime mods whose CurseForge file pins no longer resolve. Dev runs
  get ModLauncher 8.1.3 on their classpath so they launch on current Java 8 builds (the jar itself
  is unaffected), and the dev server runs headless.
  (`build.gradle`, `gradle.properties`, `settings.gradle`, `gradle/wrapper/*`, `gradlew`,
  `gradlew.bat`)
- **Versioning** now comes from the git tag CI creates (`YYYY.MM.DD`), falling back to the
  upstream base version for local builds. Jars are named `LDEncore-<version>.jar`.
- **Mod metadata** (`src/main/resources/META-INF/mods.toml`) now identifies the mod as LDEncore in
  the in-game mod list, credits Theatrical/Rushmead, and points the issue tracker and display URL
  at this repository instead of upstream's, so players of these builds are not sent to the
  archived upstream tracker.

### Added

- Mica Technologies repository scaffolding: `README.md` rewritten for the fork, `CLAUDE.md`,
  `NOTICE`, this changelog, `.editorconfig`, `.gitattributes`, fork additions in `.gitignore`,
  shared IntelliJ run configurations under `.idea/runConfigurations/`, and the standard GitHub
  Actions workflows (PR build check, tagged release/pre-release publishing, pre-release pruning).

### Modified files without comment support

- `gradle/wrapper/gradle-wrapper.jar` -- replaced with the Gradle 8.7 wrapper jar (was 4.9).
- `gradlew` -- content unchanged; file mode changed from 644 to 755 so CI can execute it.
