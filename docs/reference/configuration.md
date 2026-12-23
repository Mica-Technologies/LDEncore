# Configuration

Settings live in `config/theatrical.cfg`, and can also be changed in game from the mod list's
**Config** button.

## `fixtures`

| Option | Default | What it does |
|---|---|---|
| `emitLight` | `true` | Whether a beam actually lights up where it lands. Turn off to keep the visible beams but leave the world's lighting alone. |
| `consumePower` | `true` | Whether moving heads need Forge Energy. Turn off for building and testing, or for a creative world with no power mods. It does **not** affect fresnels, which are always powered through a dimmer rack. |
| `lightUpdateBudgetMillis` | `2.0` | The most milliseconds per world tick spent moving the real light where beams land (0.1 to 50). Every move makes Minecraft recalculate the light around it, which is the main server cost of a moving rig; the beams themselves always move at once, only the light they cast catches up within this budget. See [Performance](performance.md). |

## `roomLight`

How [LED fixtures](../guide/led-fixtures.md) behave as room lights.

| Option | Default | What it does |
|---|---|---|
| `floorLight` | `true` | Whether a fixture in room light also keeps an invisible light block just above the floor beneath it, so the room is bright where people stand. Coexists with City Super Mod's bright lights. |
| `floorLightDepth` | `16` | How far below a fixture (2 to 32 blocks) the floor is looked for. |
| `noSignalSeconds` | `3` | In Auto mode, how long a fixture can go without any DMX before it comes on as a room light (0 to 600). `0` turns that off: a fixture in Auto with no console stays dark. |

## `rendering`

These are client-side: each player can set their own.

| Option | Default | Range | What it does |
|---|---|---|---|
| `lightBeamOpacity` | `0.4` | 0–1 | How solid the visible beams look. `0` hides the beams entirely (the light they cast stays). |

## `radio`

The [radio station](../guide/radio-station.md). The options marked *client* are each player's
own; the rest are the server's.

| Option | Default | What it does |
|---|---|---|
| `playAudio` | `true` | *Client.* Play station audio at all. Off, every radio is silent for you, but stations keep running and other players still hear them. Audio is also skipped, and nothing downloaded, while your master or Music volume is at zero. |
| `libraryUrl` | *(empty)* | *Client.* Where the music library's MP3 files are fetched from. Empty uses the address in the mod's catalog. |
| `cacheMegabytes` | `256` | *Client.* The most megabytes of downloaded tracks kept on disk (16 to 4096), in `theatrical/radio-cache` in the game folder; the least recently played go first. |
| `maxStations` | `2` | *Client.* The most stations heard at once (1 to 8). Each is a download and an MP3 decoder. |
| `hearingRange` | `20` | How far a radio or studio speaker can be heard, in blocks (4 to 64). It fades out towards the edge. |
| `defaultRange` | `1024` | The range a newly placed FM antenna starts with, in blocks (16 to 60000). After that, each antenna's range is set in its own screen; height does not matter. |
| `transmitterRangeLimit` | `16384` | The farthest any antenna can be set to reach, in its screen (16 to 60000). |
| `liveStreams` | KSRW 92.5 FM Bishop, and NOAA Weather Radio KWO37 Oxnard, WXK58 Reno and KHB35 Boston | The live streams every station's Special Events tab offers, one per line as `Name\|address`, for example `NOAA Weather\|https://example.org/stream.mp3`. Only `http` and `https` addresses are used. A few servers accept only TLS ciphers current Java refuses; give those their `http://` address. |
| `opsMayAddStreams` | `true` | Let operators (level 2) type in web addresses on a workstation: live streams alongside the list above, MP3 or OGG recordings in the Catalog, and the station's logo. |
| `allowMicrophone` | `true` | Let a player at a workstation go on air with their own voice. |
| `microphoneOpsOnly` | `true` | Let only operators (level 2) use the studio's main microphone. They can turn on a station's guest mode, which gives anyone at the desk a second one. |
| `studioLinkRange` | `48` | How far from its playout workstation an antenna picks up the studio feed, in blocks. |

## `artnet`

| Option | Default | What it does |
|---|---|---|
| `defaultListenAddress` | `0.0.0.0` | The network address a newly placed ArtNet Interface listens on, on the player's own computer. `0.0.0.0` means every interface, which is what hears a real console's broadcast. Set one address to listen on only that. Existing interfaces keep their own setting. |

!!! note

    Changes made in the in-game config screen apply at once. Edits to `theatrical.cfg` itself
    are read when the game starts, so restart after editing the file by hand.
