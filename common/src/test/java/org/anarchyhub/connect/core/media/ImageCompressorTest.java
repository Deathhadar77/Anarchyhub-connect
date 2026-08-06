package org.anarchyhub.connect.core.media;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageCompressorTest {

    @Test
    void leavesAnImageThatAlreadyFitsCompletelyAlone() throws IOException {
        byte[] small = png(64, 64);
        ImageCompressor.Upload upload = ImageCompressor.prepare(small, "image/png");

        // Byte identical, not merely equivalent: re-encoding something that fits would lose
        // quality for nothing, and would make the declared type a lie.
        assertArrayEquals(small, upload.bytes());
        assertEquals("image/png", upload.contentType());
    }

    @Test
    void bringsAnOversizedScreenshotUnderTheCeiling() throws IOException {
        byte[] huge = png(2600, 2600);
        assertTrue(huge.length > ImageCompressor.MAX_UPLOAD_BYTES,
                "the fixture must actually be too big, or this test proves nothing");

        ImageCompressor.Upload upload = ImageCompressor.prepare(huge, "image/png");

        assertTrue(upload.bytes().length <= ImageCompressor.MAX_UPLOAD_BYTES,
                "compressed to " + upload.bytes().length + " bytes");
        // The type has to follow the bytes: the server checks one against the other.
        assertEquals("image/jpeg", upload.contentType());
        assertTrue(ImageIO.read(new java.io.ByteArrayInputStream(upload.bytes())) != null,
                "the result must still decode as an image");
    }

    @Test
    void reportsUnshrinkableBytesInWordsRatherThanSendingThem() {
        byte[] notAnImage = new byte[ImageCompressor.MAX_UPLOAD_BYTES + 1];
        new Random(7).nextBytes(notAnImage);

        IOException thrown = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> ImageCompressor.prepare(notAnImage, "image/webp"));
        assertTrue(thrown.getMessage().contains("MB"), thrown.getMessage());
    }

    /** Noise, so the PNG cannot be compressed away and the size is genuinely the size. */
    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(1);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt(0xFFFFFF));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }
}
