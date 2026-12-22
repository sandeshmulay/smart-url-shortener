package com.linksnap.linksnap.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.linksnap.linksnap.exception.InvalidFieldException;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * QR codes as PNG images.
 *
 * <p>Error correction level M (about 15% of the code can be damaged or covered and it still
 * scans), the 4-module quiet zone the QR standard requires, black on white. ZXing fits the
 * code into the requested square, centred, so the image is always exactly
 * {@code size x size} pixels. It is written as a 1-bit PNG, a few hundred bytes to a few kB.
 */
public final class QrCodes {

    public static final String SIZE_FIELD = "size";
    public static final int DEFAULT_SIZE = 256;
    public static final int MIN_SIZE = 64;
    public static final int MAX_SIZE = 1024;
    public static final String SIZE_INVALID =
            "size must be a whole number of pixels from " + MIN_SIZE + " to " + MAX_SIZE;

    private static final Pattern DIGITS = Pattern.compile("\\d{1,4}");

    private static final Map<EncodeHintType, Object> HINTS = Map.of(
            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN, 4,
            EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());

    private QrCodes() {
    }

    /**
     * Parses the {@code size} request parameter.
     *
     * @return the size in pixels, {@value #DEFAULT_SIZE} if none was given
     * @throws InvalidFieldException on field {@value #SIZE_FIELD} unless it is a whole number
     *                               from {@value #MIN_SIZE} to {@value #MAX_SIZE}
     */
    public static int parseSize(@Nullable String size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        String value = size.strip();
        if (!DIGITS.matcher(value).matches()) {
            throw new InvalidFieldException(SIZE_FIELD, SIZE_INVALID);
        }
        int parsed = Integer.parseInt(value);
        if (parsed < MIN_SIZE || parsed > MAX_SIZE) {
            throw new InvalidFieldException(SIZE_FIELD, SIZE_INVALID);
        }
        return parsed;
    }

    /** A PNG of the QR code for {@code content}, {@code size} pixels square. */
    public static byte[] png(String content, int size) {
        if (size < MIN_SIZE || size > MAX_SIZE) {
            throw new IllegalArgumentException("size out of range: " + size);
        }
        BitMatrix matrix;
        try {
            matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, HINTS);
        } catch (WriterException exception) {
            throw new IllegalStateException("Could not encode a QR code", exception);
        }

        BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
        WritableRaster raster = image.getRaster();
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++) {
                raster.setSample(x, y, 0, matrix.get(x, y) ? 0 : 1); // 0 = black, 1 = white
            }
        }

        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", png)) {
                throw new IllegalStateException("No PNG writer available");
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return png.toByteArray();
    }
}
