/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Part of the 1.12.2 port. Written by Mica Technologies after upstream's
 * TheatricalCommon.java (Theatrical Team, Apache License 2.0); the upstream file targets
 * Forge 1.16 and this is its 1.12.2 counterpart, not a copy.
 *
 * CHANGED FROM UPSTREAM: this is the @SidedProxy base. Upstream's class was a proxy in all
 * but name (its packet handlers took a network Context); those handlers return with the
 * network package. The client override lives in client.TheatricalClient. Fork addition: a
 * no-op hook for the portable-radio coverage replies, which only a client acts on.
 */
package dev.theatricalmod.theatrical;

import dev.theatricalmod.theatrical.tiles.interfaces.TileEntityArtNetInterface;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/**
 * Server-side (and shared) proxy. Anything the client must do differently is overridden in
 * {@code client.TheatricalClient}.
 */
public class TheatricalCommon {

    public void preInit(FMLPreInitializationEvent event) {
    }

    public void init(FMLInitializationEvent event) {
    }

    public void postInit(FMLPostInitializationEvent event) {
    }

    /** The client's current world; null on a dedicated server. */
    public World getClientWorld() {
        return null;
    }

    /**
     * Called every tick by an Art-Net interface tile on the logical client. The client proxy
     * reads the Art-Net client here and forwards data to the server; the server has nothing
     * to do.
     */
    public void pollArtNet(TileEntityArtNetInterface tile) {
    }

    /**
     * Called on the logical client when an Art-Net interface tile is removed or its chunk
     * unloads, so the client can close a socket nothing listens on any more.
     */
    public void artNetInterfaceGone(TileEntityArtNetInterface tile) {
    }

    /**
     * Called on the client when the server sends a DMX provider's universe. The server has
     * nothing to do: it owns the authoritative copy already.
     */
    public void handleProviderDMXUpdate(BlockPos pos, byte[] data) {
    }

    /**
     * Builds the screen for a GUI id. Null on the server, which never opens one; the client
     * proxy is where the GuiContainer subclasses are named, so a dedicated server never
     * loads a client-only class.
     */
    @Nullable
    public Object getClientGuiElement(int id, EntityPlayer player, World world, BlockPos pos) {
        return null;
    }

    /**
     * Called on the client when the server answers what reaches other mods' portable radios.
     * Fork addition; the server has nothing to do.
     */
    public void onPortableReception(java.util.List<dev.theatricalmod.theatrical.radio.StationProgram> programs,
                                    int[] signals, @Nullable int[] scan) {
    }

    /**
     * Called on the client with a frame of voice from a station's microphone; an empty one tells
     * whoever is talking that it is closed. Fork addition; the server has nothing to do.
     */
    public void onStationVoice(java.util.UUID station, int mic, byte[] frame) {
    }
}
