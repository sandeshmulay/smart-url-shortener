package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.QrImages;
import com.linksnap.linksnap.exception.InvalidFieldException;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class QrCodesTest {

    private static final String SHORT_URL = "https://lnk.example.com/aB3xY9";

    @Test
    void sizeDefaultsTo256() {
        assertThat(QrCodes.parseSize(null)).isEqualTo(256);
    }

    @ParameterizedTest
    @CsvSource({"64, 64", "300, 300", "' 512 ', 512", "1024, 1024", "0128, 128"})
    void acceptsWholeNumbersFrom64To1024(String size, int expected) {
        assertThat(QrCodes.parseSize(size)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"63", "0", "1025", "4096", "99999", "-256", "+256", "256px", "25.6", "big", "", " "})
    void rejectsEverythingElseOnTheSizeField(String size) {
        assertThatThrownBy(() -> QrCodes.parseSize(size))
                .isInstanceOfSatisfying(InvalidFieldException.class, exception -> {
                    assertThat(exception.getField()).isEqualTo("size");
                    assertThat(exception.getMessage()).isEqualTo("size must be a whole number of pixels from 64 to 1024");
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {64, 100, 256, 333, 1024})
    void pngIsExactlyTheRequestedSizeAndScansToTheContent(int size) throws Exception {
        byte[] png = QrCodes.png(SHORT_URL, size);

        assertThat(QrImages.isPng(png)).isTrue();
        BufferedImage image = QrImages.read(png);
        assertThat(image.getWidth()).isEqualTo(size);
        assertThat(image.getHeight()).isEqualTo(size);
        assertThat(QrImages.decode(png)).isEqualTo(SHORT_URL);
    }

    @Test
    void longestPossibleShortUrlStillFitsTheSmallestSize() throws Exception {
        String longest = "https://links.some-long-company-domain.example.com/" + "a".repeat(30);

        assertThat(QrImages.decode(QrCodes.png(longest, QrCodes.MIN_SIZE))).isEqualTo(longest);
    }

    @Test
    void hasAWhiteQuietZoneAndBlackModules() throws Exception {
        BufferedImage image = QrImages.read(QrCodes.png(SHORT_URL, 256));

        assertThat(image.getRGB(0, 0) & 0xFFFFFF).as("corner is quiet zone").isEqualTo(0xFFFFFF);
        assertThat(image.getRGB(255, 255) & 0xFFFFFF).isEqualTo(0xFFFFFF);
        boolean anyBlack = false;
        for (int x = 0; x < 256 && !anyBlack; x++) {
            anyBlack = (image.getRGB(x, 128) & 0xFFFFFF) == 0;
        }
        assertThat(anyBlack).isTrue();
    }

    @Test
    void isSmallBecauseItIsOneBitPerPixel() {
        assertThat(QrCodes.png(SHORT_URL, 1024)).hasSizeLessThan(20_000);
    }

    @ParameterizedTest
    @ValueSource(ints = {63, 1025})
    void refusesSizesOutOfRange(int size) {
        assertThatThrownBy(() -> QrCodes.png(SHORT_URL, size)).isInstanceOf(IllegalArgumentException.class);
    }
}
