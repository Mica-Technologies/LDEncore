/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;

/**
 * Opens a live stream's address for the radio, with the care an address someone else chose
 * deserves: http and https only, a generic client name, every redirect checked, and nothing on
 * this machine or its local network. A station's operator picks the address and every listener's
 * game connects to it, so without the last rule a station could make listeners' games knock on
 * their own routers and printers.
 */
@SideOnly(Side.CLIENT)
final class LiveNet {

    /** A generic client name; the request carries nothing about the player. */
    static final String USER_AGENT = "LDEncore-Radio/1.1";
    private static final int MAX_REDIRECTS = 5;

    private LiveNet() {
    }

    /**
     * Connects, following redirects by hand so each hop is checked. The caller reads the body and
     * disconnects. {@code icy} asks a Shoutcast/Icecast server for in-stream titles.
     */
    static HttpURLConnection open(String address, boolean icy) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            check(url);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "*/*");
            if (icy) {
                connection.setRequestProperty("Icy-MetaData", "1");
            }
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) {
                    throw new IOException("redirect without a location from " + url.getHost());
                }
                url = new URL(url, location);
                continue;
            }
            if (status != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                throw new IOException("HTTP " + status + " from " + url.getHost());
            }
            return connection;
        }
        throw new IOException("too many redirects");
    }

    /** Refuses anything but http(s) to a public address. */
    static void check(URL url) throws IOException {
        String protocol = url.getProtocol().toLowerCase(Locale.ROOT);
        if (!protocol.equals("http") && !protocol.equals("https")) {
            throw new IOException("not an http address");
        }
        for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
            if (isLocal(address)) {
                throw new IOException(url.getHost() + " is a local address; the radio only plays public streams");
            }
        }
    }

    static boolean isLocal(InetAddress address) {
        if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet6Address) {
            // fc00::/7, unique local.
            return (b[0] & 0xFE) == 0xFC;
        }
        // 100.64.0.0/10 (carrier-grade NAT) and 0.0.0.0/8.
        return ((b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64) || b[0] == 0;
    }
}
