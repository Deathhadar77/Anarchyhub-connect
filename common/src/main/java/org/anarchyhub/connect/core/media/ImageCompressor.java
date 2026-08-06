package org.anarchyhub.connect.core.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Brings an image under the upload ceiling before it is sent, rather than refusing it.
 *
 * <p>A Minecraft screenshot at 4K is routinely 8 to 12 MB of PNG, because PNG is lossless and
 * a game frame is a photograph's worth of detail. The old behaviour was to read that, notice it
 * was too big and stop, which left the person holding a screenshot they could not post and no
 * way to fix it from inside the game. Every upload also spends one of thirty an hour, so a
 * refusal that arrives after the bytes are read is a refusal that cost nothing to avoid.
 *
 * <p>Nothing is re-encoded unless it has to be. Under the ceiling the original bytes go up
 * untouched, which keeps a normal 1080p screenshot lossless and the content type honest — the
 * server checks the declared type against the actual bytes and refuses a mismatch, so the type
 * travels with the bytes here rather than being guessed from the filename at the call site.
 *
 * <p>Over the ceiling it becomes JPEG. That is not a quality decision so much as an
 * acknowledgement of one already made: the server converts every upload to WebP and resizes it
 * to fit 2048px regardless, so detail beyond that edge is discarded either way, and the only
 * question is whether it is discarded here or after being uploaded.
 */
public final class ImageCompressor {

    private ImageCompressor() {
    }

    /**
     * The ceiling this class works to.
     *
     * <p>The documented limit is 5 MB. This sits under it deliberately: the limit is enforced
     * on what arrives, an upload that lands a few bytes over is spent rather than retried, and
     * a megabyte of headroom costs a quality step nobody can see at 2048px.
     */
    public static final int MAX_UPLOAD_BYTES = 4 * 1024 * 1024;

    /** What the server resizes to anyway, so there is nothing to gain by sending more. */
    private static final int MAX_EDGE = 2048;

    /** Below this the picture is being destroyed to hit a number, which helps nobody. */
    private static final int MIN_EDGE = 640;

    private static final float[] QUALITY_STEPS = {0.85f, 0.7f, 0.55f, 0.4f};

    /** Bytes ready to be sent, with the content type that honestly describes them. */
    public record Upload(byte[] bytes, String contentType) {
    }

    /**
     * Returns the image unchanged when it already fits, and a smaller JPEG when it does not.
     *
     * @param original    the file as read from disk
     * @param contentType what {@code original} actually is, one of the four types the media
     *                    endpoint accepts
     * @throws IOException when the bytes cannot be decoded, or cannot be got under the ceiling
     */
    public static Upload prepare(byte[] original, String contentType) throws IOException {
        if (original.length <= MAX_UPLOAD_BYTES) {
            return new Upload(original, contentType);
        }

        BufferedImage source = ImageIO.read(new ByteArrayInputStream(original));
        if (source == null) {
            // WebP and animated GIF have no reader in the JDK. Nothing can be done with the
            // pixels here, and saying so beats sending bytes already known to be refused.
            throw new IOException("That image is " + describe(original.length)
                    + " and is not in a format this mod can shrink. Save it as PNG or JPEG.");
        }

        int edge = Math.min(MAX_EDGE, Math.max(source.getWidth(), source.getHeight()));
        while (edge >= MIN_EDGE) {
            BufferedImage resized = resize(source, edge);
            for (float quality : QUALITY_STEPS) {
                byte[] encoded = encodeJpeg(resized, quality);
                if (encoded.length <= MAX_UPLOAD_BYTES) {
                    return new Upload(encoded, "image/jpeg");
                }
            }
            edge /= 2;
        }
        throw new IOException("That image is " + describe(original.length)
                + " and will not fit under " + describe(MAX_UPLOAD_BYTES) + ".");
    }

    /** Scales so the longest side is {@code edge}, leaving anything already smaller alone. */
    private static BufferedImage resize(BufferedImage source, int edge) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        double scale = Math.min(1.0, (double) edge / longest);
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));

        // TYPE_INT_RGB because JPEG has no alpha channel. Screenshots are opaque, and a
        // transparent source would otherwise encode its clear pixels as garbage.
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = out.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        graphics.drawImage(source, 0, 0, width, height, null);
        graphics.dispose();
        return out;
    }

    private static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IOException("This Java runtime has no JPEG encoder.");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            options.setCompressionQuality(quality);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), options);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Sizes as a person would say them, for messages a person has to read. */
    public static String describe(long bytes) {
        if (bytes >= 1024 * 1024) {
            return Math.round(bytes / 104857.6) / 10.0 + " MB";
        }
        return Math.max(1, Math.round(bytes / 1024.0)) + " kB";
    }
}
