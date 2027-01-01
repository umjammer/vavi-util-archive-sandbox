/*
 * Copyright (c) 2027 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.archive.asar;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import vavi.util.archive.Archive;
import vavi.util.archive.Archives;
import vavi.util.archive.Entry;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;


/**
 * VaviAsarArchiveTest. doesn't depend on local.properties.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2027/01/01 umjammer initial version <br>
 */
class VaviAsarArchiveTest {

    @TempDir
    Path dir;

    /** creates an asar file */
    private File asar(String json, String contents) throws IOException {
        byte[] j = json.getBytes(StandardCharsets.UTF_8);
        int padded = (j.length + 3) & ~3;
        byte[] c = contents.getBytes(StandardCharsets.UTF_8);
        ByteBuffer bb = ByteBuffer.allocate(16 + padded + c.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(4).putInt(padded + 8).putInt(padded + 4).putInt(j.length).put(j);
        bb.position(16 + padded).put(c);
        return Files.write(dir.resolve("a.asar"), bb.array()).toFile();
    }

    private static String text(Archive archive, String name) throws IOException {
        try (InputStream is = archive.getInputStream(archive.getEntry(name))) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** all files are unpacked, so the file ends just after the header */
    @Test
    void unpackedOnly() throws Exception {
        Archive archive = Archives.getArchive(new File("src/test/resources/test.asar"));
        try {
            assertInstanceOf(VaviAsarArchive.class, archive);
            assertArrayEquals(
                    new String[] {"/.hiddenfile.txt", "/dir1/file1.txt", "/dir2/file2.png", "/dir2/file3.txt", "/emptyfile.txt", "/file0.txt"},
                    Arrays.stream(archive.entries()).map(Entry::getName).toArray());
            assertEquals(6, archive.size());
            assertEquals(182, archive.getEntry("/dir2/file2.png").getSize());
            // there is no test.asar.unpacked
            assertNull(archive.getInputStream(archive.getEntry("/file0.txt")));
        } finally {
            archive.close();
        }
    }

    @Test
    void contents() throws Exception {
        File file = asar("""
                {"files":{"d":{"files":{"b.txt":{"size":5,"offset":"3"}}},"あ.txt":{"size":3,"offset":"0"},
                "l":{"link":"d/b.txt"},"u.txt":{"size":4,"unpacked":true}}}""", "abcHELLO");
        Files.createDirectories(dir.resolve("a.asar.unpacked"));
        Files.writeString(dir.resolve("a.asar.unpacked/u.txt"), "unpk");

        Archive archive = Archives.getArchive(file);
        try {
            assertEquals("abc", text(archive, "/あ.txt"));
            assertEquals("HELLO", text(archive, "/d/b.txt"));
            assertEquals("HELLO", text(archive, "/l"));
            assertEquals("unpk", text(archive, "/u.txt"));
            assertNull(archive.getEntry("/none"));
        } finally {
            archive.close();
        }
    }

    @Test
    void illegal() throws Exception {
        Archive archive = new VaviAsarArchive(asar("""
                {"files":{"..":{"files":{"x":{"size":1,"unpacked":true}}},"l":{"link":"l"}}}""", ""));
        try {
            assertThrows(IOException.class, () -> archive.getInputStream(archive.getEntry("/../x")));
            assertThrows(IOException.class, () -> archive.getInputStream(archive.getEntry("/l")));
        } finally {
            archive.close();
        }
        assertThrows(IOException.class, () -> new VaviAsarArchive(asar("{broken", "")));
    }
}
