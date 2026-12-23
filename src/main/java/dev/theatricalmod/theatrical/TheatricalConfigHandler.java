/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Part of the 1.12.2 port. Written by Mica Technologies after upstream's
 * TheatricalConfigHandler.java (Theatrical Team, Apache License 2.0); the upstream file
 * targets Forge 1.16 and this is its 1.12.2 counterpart, not a copy.
 *
 * CHANGED FROM UPSTREAM: Forge 1.12's annotation config (@Config) replaces ForgeConfigSpec.
 * Upstream split the options into a common and a client file; 1.12 has one file,
 * config/theatrical.cfg, with the same two categories and the same defaults. Fork additions:
 * artnet.defaultListenAddress, fixtures.lightUpdateBudgetMillis and the roomLight and radio
 * categories (the radio's transmitter range limit and live-stream list among them).
 */
package dev.theatricalmod.theatrical;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = TheatricalMod.MOD_ID, name = TheatricalMod.MOD_ID)
@Config.LangKey("config.theatrical.title")
public final class TheatricalConfigHandler {

    @Config.Name("fixtures")
    @Config.Comment("Fixture behaviour")
    public static final Fixtures FIXTURES = new Fixtures();

    @Config.Name("rendering")
    @Config.Comment("Client-side rendering")
    public static final Rendering RENDERING = new Rendering();

    @Config.Name("artnet")
    @Config.Comment("Art-Net input")
    public static final ArtNet ARTNET = new ArtNet();

    @Config.Name("roomLight")
    @Config.Comment("LED house fixtures (strips, battens, panels, downlights, high-bays) in Room Light mode")
    public static final RoomLight ROOM_LIGHT = new RoomLight();

    public static final class RoomLight {
        @Config.Comment({
                "Whether a fixture in Room Light mode also keeps an invisible full-brightness block just",
                "above the floor beneath it, so the room is bright where people stand and not only at the",
                "ceiling. Coexists with City Super Mod's bright lights: neither replaces the other's block."
        })
        public boolean floorLight = true;

        @Config.Comment("How far below a fixture the floor light block is looked for, in blocks")
        @Config.RangeInt(min = 2, max = 32)
        public int floorLightDepth = 16;

        @Config.Comment({
                "In Auto mode, a fixture that has had no DMX at all for this many seconds goes to Room",
                "Light, as house dimmers do when their console goes away. 0 turns this off: a fixture",
                "in Auto with no console then stays dark."
        })
        @Config.RangeInt(min = 0, max = 600)
        public int noSignalSeconds = 3;
    }

    @Config.Name("radio")
    @Config.Comment("Radio station: playout workstations, antennas, receivers and studio speakers")
    public static final Radio RADIO = new Radio();

    public static final class Radio {
        @Config.Comment({
                "Client: play station audio at all. Off, every radio is silent on this client, but stations",
                "still run and other players still hear them."
        })
        public boolean playAudio = true;

        @Config.Comment({
                "Client: where the radio library's MP3 files are fetched from. Empty uses the address in",
                "the mod's catalog (the Mica Technologies website)."
        })
        public String libraryUrl = "";

        @Config.Comment("Client: most megabytes of downloaded tracks kept on disk; the least recently played go first")
        @Config.RangeInt(min = 16, max = 4096)
        public int cacheMegabytes = 256;

        @Config.Comment("Client: most stations heard at once. Each one is a download and an MP3 decoder")
        @Config.RangeInt(min = 1, max = 8)
        public int maxStations = 2;

        @Config.Comment("How far a radio or studio speaker can be heard at full volume, in blocks")
        @Config.RangeInt(min = 4, max = 64)
        public int hearingRange = 20;

        @Config.Comment({
                "The range, in blocks, a newly placed antenna starts with, before anyone sets it on its",
                "screen. Height does not matter."
        })
        @Config.RangeInt(min = 16, max = 60000)
        public int defaultRange = 1024;

        @Config.Comment({
                "The most range anyone can set on an antenna's screen, in blocks. Range costs next to",
                "nothing: a receiver compares its distance to each antenna a couple of times a second."
        })
        @Config.RangeInt(min = 16, max = 60000)
        public int transmitterRangeLimit = 16384;

        @Config.Comment({
                "Live streams every playout workstation can put on air, one per line as Name|address.",
                "Listeners' games connect to the address, so list only streams you trust. MP3 and AAC",
                "streams (Icecast/Shoutcast), .m3u/.pls playlists and HLS (.m3u8) all work. Some servers",
                "accept only TLS ciphers current Java refuses; use their http:// address for those."
        })
        public String[] liveStreams = {
                "KSRW 92.5 FM Bishop|https://streaming.live365.com/a20270/playlist.m3u8",
                "NWS KWO37 Oxnard|https://wxr.gwes-cdn.net/KWO37",
                "NWS WXK58 Reno|http://radio.weatherusa.net/NWR/WXK58.mp3",
                "NWS KHB35 Boston|http://radio.weatherusa.net/NWR/KHB35_3.mp3"
        };

        @Config.Comment({
                "Whether operators (permission level 2) may type in web addresses of their own on a",
                "workstation: streams besides the list above, recordings for the Catalog, and a logo.",
                "Other players can only use what is already there."
        })
        public boolean opsMayAddStreams = true;

        @Config.Comment({
                "Whether a player at a playout workstation may go on air with their own voice, from the",
                "Special Events tab. Every player listening to the station hears it."
        })
        public boolean allowMicrophone = true;

        @Config.Comment({
                "Whether the studio's main microphone is for operators (permission level 2) only. They can",
                "turn on a station's guest mode, which lets anyone at the desk use a second one beside it."
        })
        public boolean microphoneOpsOnly = true;

        @Config.Comment("How far from its playout workstation an antenna picks up the studio feed, in blocks")
        @Config.RangeInt(min = 4, max = 256)
        public int studioLinkRange = 48;
    }

    private TheatricalConfigHandler() {
    }

    public static final class Fixtures {
        @Config.Comment("Set this to false to prevent lights emitting actual light")
        public boolean emitLight = true;

        @Config.Comment("Set this to false to prevent moving lights consuming power")
        public boolean consumePower = true;

        @Config.Comment({
                "Most milliseconds per world tick spent moving the light where beams land. Each move",
                "makes Minecraft recalculate the light around it, which is the main server cost of a lit",
                "rig. Beams always move at once; only the light they cast catches up within this budget."
        })
        @Config.RangeDouble(min = 0.1, max = 50)
        public double lightUpdateBudgetMillis = 2.0;
    }

    public static final class ArtNet {
        @Config.Comment({
                "The address a newly placed ArtNet Interface listens on, on the player's own machine.",
                "0.0.0.0 means every network interface, which is what receives the broadcast Art-Net",
                "a real lighting console sends. Set a single address to listen on only that one."
        })
        public String defaultListenAddress = "0.0.0.0";
    }

    public static final class Rendering {
        @Config.Comment("Opacity of rendered light beams. Set this to 0 to disable light beams")
        @Config.RangeDouble(min = 0, max = 1)
        public double lightBeamOpacity = 0.4;
    }

    @Mod.EventBusSubscriber(modid = TheatricalMod.MOD_ID)
    private static final class Sync {
        @SubscribeEvent
        public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
            if (TheatricalMod.MOD_ID.equals(event.getModID())) {
                ConfigManager.sync(TheatricalMod.MOD_ID, Config.Type.INSTANCE);
            }
        }
    }
}
