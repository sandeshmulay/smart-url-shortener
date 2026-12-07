package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

/**
 * Guards the build target: the application must be compiled for Java 21, so an
 * accidental change of {@code java.version} in pom.xml fails the build.
 */
class JavaTargetTest {

    /** Class-file major version written by javac for {@code --release 21}. */
    private static final int JAVA_21_CLASS_FILE_VERSION = 65;

    @Test
    void applicationClassesAreCompiledForJava21() throws IOException {
        try (InputStream classFile = LinksnapApplication.class.getResourceAsStream("LinksnapApplication.class")) {
            assertThat(classFile).isNotNull();
            DataInputStream data = new DataInputStream(classFile);

            assertThat(data.readInt()).as("class-file magic").isEqualTo(0xCAFEBABE);
            data.readUnsignedShort(); // minor version
            assertThat(data.readUnsignedShort()).as("class-file major version").isEqualTo(JAVA_21_CLASS_FILE_VERSION);
        }
    }
}
