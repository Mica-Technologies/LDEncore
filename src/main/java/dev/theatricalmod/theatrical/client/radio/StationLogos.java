/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.StationLogo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Station logos on this client: turning a picture into the small PNG a station keeps, and drawing
 * the ones stations have. The picture comes from a web address, a resource pack, or the
 * {@code theatrical/logos} folder in the game's folder. Only the game that sets a logo ever opens the address; everyone else
 * gets the PNG from the server.
 */
@SideOnly(Side.CLIENT)
public final class StationLogos {

    private static final int MAX_SOURCE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_SOURCE_SIDE = 4096;
    private static final int MAX_TEXTURES = 32;

    private static final class Texture {
        @Nullable
        final ResourceLocation location;
        final int width;
        final int height;

        Texture(@Nullable ResourceLocation location, int width, int height) {
            this.location = location;
            this.width = width;
            this.height = height;
        }
    }

    /** Least recently drawn first. Client thread only. */
    private static final Map<String, Texture> TEXTURES = new LinkedHashMap<>(16, 0.75F, true);

    private StationLogos() {
    }

    /** Where pictures on this computer are looked for. */
    public static File folder() {
        return new File(Minecraft.getMinecraft().gameDir, "theatrical/logos");
    }

    /** Gets a picture by address or file name; the client thread is told the PNG, or what went wrong. */
    public static void load(String from, Consumer<byte[]> done, Consumer<String> failed) {
        String source = from.trim();
        File folder = folder();
        Thread thread = new Thread(() -> {
            try {
                String lower = source.toLowerCase(Locale.ROOT);
                byte[] data = lower.startsWith("http://") || lower.startsWith("https://") ? download(source)
                        : LiveStreams.isPackFile(lower) ? RadioCache.readPack(lower, MAX_SOURCE_BYTES) : readFile(folder, source);
                byte[] png = shrink(data);
                Minecraft.getMinecraft().addScheduledTask(() -> done.accept(png));
            } catch (Exception | LinkageError e) {
                String why = e instanceof IOException && e.getMessage() != null ? e.getMessage() : "the picture could not be read";
                TheatricalMod.LOGGER.warn("Radio: could not load a station logo: {}", e.toString());
                Minecraft.getMinecraft().addScheduledTask(() -> failed.accept(why));
            }
        }, "LDEncore station logo");
        thread.setDaemon(true);
        thread.start();
    }

    private static byte[] readFile(File folder, String name) throws IOException {
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("could not make the folder " + folder);
        }
        if (name.contains("/") || name.contains("\\") || name.contains(":")) {
            throw new IOException("give a web address, a resource pack file (pack:logo.png) or a file name");
        }
        File file = new File(folder, name);
        if (!file.isFile()) {
            throw new IOException("no file " + name + " in theatrical/logos");
        }
        if (file.length() > MAX_SOURCE_BYTES) {
            throw new IOException("the picture is over 8 MB");
        }
        return Files.readAllBytes(file.toPath());
    }

    private static byte[] download(String url) throws IOException {
        HttpURLConnection connection = LiveNet.open(url, false);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[16384];
            int n;
            while ((n = in.read(part)) > 0) {
                out.write(part, 0, n);
                if (out.size() > MAX_SOURCE_BYTES) {
                    throw new IOException("the picture is over 8 MB");
                }
            }
            return out.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    /** Reads any picture Java can and makes it a PNG that {@link StationLogo} accepts. */
    private static byte[] shrink(byte[] data) throws IOException {
        BufferedImage image;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("not a PNG, JPG, GIF or BMP picture");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                // Asked before decoding: a tiny file can claim a picture that fills the memory.
                if (reader.getWidth(0) > MAX_SOURCE_SIDE || reader.getHeight(0) > MAX_SOURCE_SIDE) {
                    throw new IOException("the picture is over " + MAX_SOURCE_SIDE + " pixels a side");
                }
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        }
        double scale = Math.min(1D, Math.min(StationLogo.MAX_WIDTH / (double) image.getWidth(), StationLogo.MAX_HEIGHT / (double) image.getHeight()));
        while (true) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(scaled(image, scale), "png", out);
            if (StationLogo.isAcceptable(out.toByteArray())) {
                return out.toByteArray();
            }
            scale *= 0.8D;
        }
    }

    /** Halved until it is close, then to size, so that a large picture's lines are not lost. */
    private static BufferedImage scaled(BufferedImage image, double scale) {
        int w = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(image.getHeight() * scale));
        BufferedImage from = image;
        while (true) {
            int stepW = Math.max(w, from.getWidth() / 2);
            int stepH = Math.max(h, from.getHeight() / 2);
            BufferedImage to = new BufferedImage(stepW, stepH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = to.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(from, 0, 0, stepW, stepH, null);
            g.dispose();
            from = to;
            if (stepW == w && stepH == h) {
                return to;
            }
        }
    }

    /**
     * Draws a logo as large as fits a box, against its left edge or right edge and centred in its
     * height. Returns the width it took, or 0 with no logo to draw.
     */
    public static int draw(byte[] png, int x, int y, int maxWidth, int maxHeight, boolean right) {
        Texture texture = png.length == 0 ? null : texture(png);
        if (texture == null || texture.location == null) {
            return 0;
        }
        double scale = Math.min(maxWidth / (double) texture.width, maxHeight / (double) texture.height);
        int w = Math.max(1, (int) (texture.width * scale));
        int h = Math.max(1, (int) (texture.height * scale));
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture.location);
        GlStateManager.color(1F, 1F, 1F, 1F);
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        Gui.drawScaledCustomSizeModalRect(right ? x + maxWidth - w : x, y + (maxHeight - h) / 2, 0F, 0F,
                texture.width, texture.height, w, h, texture.width, texture.height);
        GlStateManager.disableBlend();
        return w;
    }

    private static Texture texture(byte[] png) {
        String key = png.length + "/" + Arrays.hashCode(png);
        Texture texture = TEXTURES.get(key);
        if (texture == null) {
            texture = new Texture(null, 1, 1);
            try {
                BufferedImage image = StationLogo.isAcceptable(png) ? ImageIO.read(new ByteArrayInputStream(png)) : null;
                if (image != null) {
                    texture = new Texture(Minecraft.getMinecraft().getTextureManager()
                            .getDynamicTextureLocation("theatrical_logo", new DynamicTexture(image)), image.getWidth(), image.getHeight());
                }
            } catch (IOException | RuntimeException e) {
                TheatricalMod.LOGGER.warn("Radio: a station's logo could not be read: {}", e.toString());
            }
            TEXTURES.put(key, texture);
            if (TEXTURES.size() > MAX_TEXTURES) {
                Iterator<Texture> it = TEXTURES.values().iterator();
                Texture oldest = it.next();
                it.remove();
                if (oldest.location != null) {
                    Minecraft.getMinecraft().getTextureManager().deleteTexture(oldest.location);
                }
            }
        }
        return texture;
    }
}
