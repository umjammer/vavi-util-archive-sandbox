/*
 * Copyright (c) 2014 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.archive.d88;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vavi.util.Debug;
import vavi.util.archive.Archive;
import vavi.util.archive.Archives;
import vavi.util.archive.Entry;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


/**
 * N88DiskBasicFileTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2014/06/08 umjammer initial version <br>
 */
@PropsEntity(url = "file:local.properties")
class N88DiskBasicFileTest {

    static boolean localPropertiesExists() {
        return Files.exists(Paths.get("local.properties"));
    }

    @Property(name = "test.d88")
    String file = "src/test/resources/test.d88";

    @BeforeEach
    void setup() throws IOException {
        if (localPropertiesExists()) {
            PropsEntity.Util.bind(this);
        }
    }

    @Test
    @DisplayName("direct")
    void test() throws IOException {
        N88DiskBasicFile disk = new N88DiskBasicFile(N88DiskBasicFileTest.class.getResourceAsStream("/test.d88"));
Debug.println(disk);

        for (Entry e : disk.entries()) {
            N88DiskBasicEntry entry = (N88DiskBasicEntry) e;
            System.err.println(entry.getName());
        }

        assertEquals(19, disk.entries().length);
    }

    @Test
    @DisplayName("spi")
    void test2() throws IOException {
        Archive disk = Archives.getArchive(Paths.get(file).toFile());
Debug.println(disk);

        int c = 0;
        for (Entry e : disk.entries()) {
            N88DiskBasicEntry entry = (N88DiskBasicEntry) e;
            System.err.println(entry.getName());
            c++;
        }

        assertEquals(c, disk.entries().length);
    }

    /** the bundled disk is 2D 8inch, sizes are calculated from its FAT by hand */
    @Test
    @DisplayName("2D 8inch, extract from real disk")
    void test8inch() throws IOException {
        N88DiskBasicFile disk = new N88DiskBasicFile(N88DiskBasicFileTest.class.getResourceAsStream("/test.d88"));

        assertEquals(9 * 256, extract(disk, "setinf.n88").length); // 1 cluster
        assertEquals((26 + 20) * 256, extract(disk, "menu").length); // 2 clusters
        assertEquals((76 * 26 + 8) * 256, extract(disk, "BUNSET.SU").length); // 77 clusters
        for (Entry e : disk.entries()) {
            long size = e.getSize(); // available before extraction
            assertEquals(extract(disk, e.getName()).length, size);
        }
    }

    /**
     * @param type d88 disk type
     * @param stride step of the track table per track
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "1D,             0x30, 1, 1, 40, 16, 18, 0, 12, 2, 8",
            "1D sparse,      0x30, 1, 2, 40, 16, 18, 0, 12, 2, 8",
            "1D typed as 2D, 0x00, 1, 2, 40, 16, 18, 0, 12, 2, 8",
            "2D 5inch,       0x00, 2, 2, 40, 16, 18, 1, 12, 2, 8",
            "2D 8inch,       0x20, 2, 2, 77, 26, 35, 0, 22, 1, 26",
    })
    void testFormats(String label, String type, int surfaces, int stride, int tracks, int sectors,
                     int sysTrack, int sysSurface, int dirSectors, int clustersPerTrack, int clusterSectors) throws IOException {
        // every sector is filled with its own position
        byte[][][][] image = new byte[tracks][surfaces][sectors][256];
        for (int t = 0; t < tracks; t++)
            for (int h = 0; h < surfaces; h++)
                for (int r = 0; r < sectors; r++)
                    for (int i = 0; i < 256; i++)
                        image[t][h][r][i] = (byte) (i % 3 == 0 ? t : i % 3 == 1 ? h : r + 1);

        byte[][] sys = image[sysTrack][sysSurface];
        for (int r = 0; r < dirSectors; r++) Arrays.fill(sys[r], (byte) 0xff);
        // in the last slot of the directory
        byte[] slot = "TEST  BIN".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(slot, 0, sys[dirSectors - 1], 15 * 16, slot.length);
        sys[dirSectors - 1][15 * 16 + 9] = 1;
        sys[dirSectors - 1][15 * 16 + 10] = 5;
        // 5 -> 11 -> 2 (3 sectors)
        int[] chain = {5, 11, 2};
        for (int i = 0; i < 3; i++) {
            byte[] fat = sys[dirSectors + 1 + i];
            Arrays.fill(fat, (byte) 0xff);
            fat[5] = 11;
            fat[11] = 2;
            fat[2] = (byte) 0xc3;
        }

        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        for (int c : chain) {
            int linear = c * clusterSectors; // sectors from the top of the disk
            for (int i = 0; i < (c == 2 ? 3 : clusterSectors); i++, linear++) {
                expected.write(image[linear / sectors / surfaces][linear / sectors % surfaces][linear % sectors]);
            }
        }

        byte[] d88 = d88(Integer.decode(type), stride, image);
        N88DiskBasicFile disk = new N88DiskBasicFile(new ByteArrayInputStream(d88));
        assertEquals(1, disk.size());
        assertEquals("TEST.BIN", disk.entries()[0].getName());
        assertEquals(expected.size(), disk.entries()[0].getSize());
        assertArrayEquals(expected.toByteArray(), extract(disk, "TEST.BIN"));

        // circular chain: the disk is still readable, the size is unknown
        for (int i = 0; i < 3; i++) {
            sys[dirSectors + 1 + i][2] = 5;
        }
        N88DiskBasicFile broken = new N88DiskBasicFile(new ByteArrayInputStream(d88(Integer.decode(type), stride, image)));
        assertEquals(-1, broken.getEntry("TEST.BIN").getSize());
        assertThrows(IOException.class, () -> extract(broken, "TEST.BIN"));
    }

    @Test
    @DisplayName("not a basic disk")
    void testNotBasic() {
        byte[] d88 = d88(0x20, 2, new byte[77][2][8][1024]);
        assertThrows(IOException.class, () -> new N88DiskBasicFile(new ByteArrayInputStream(d88)));
    }

    static byte[] extract(Archive disk, String name) throws IOException {
        try (InputStream is = disk.getInputStream(disk.getEntry(name))) {
            return is.readAllBytes();
        }
    }

    /** creates a d88 image which has 160 track table, image: [track][surface][sector][data] */
    static byte[] d88(int type, int stride, byte[][][][] image) {
        int sectors = image[0][0].length;
        int size = image[0][0][0].length;
        int trackSize = sectors * (16 + size);
        ByteBuffer bb = ByteBuffer.allocate(672 + image.length * image[0].length * trackSize).order(ByteOrder.LITTLE_ENDIAN);
        bb.put(0x1b, (byte) type).putInt(0x1c, bb.capacity());
        bb.position(672);
        for (int t = 0; t < image.length; t++) {
            for (int h = 0; h < image[t].length; h++) {
                bb.putInt(0x20 + (t * stride + h) * 4, bb.position());
                for (int r = 0; r < sectors; r++) {
                    bb.put((byte) t).put((byte) h).put((byte) (r + 1)).put((byte) (size == 1024 ? 3 : 1));
                    bb.putShort((short) sectors).put(new byte[8]).putShort((short) size);
                    bb.put(image[t][h][r]);
                }
            }
        }
        return bb.array();
    }

    /**
     * java N88DiskBasicFile file
     */
    public static void main(String[] args) throws Exception {
        N88DiskBasicFileTest app = new N88DiskBasicFileTest();
        PropsEntity.Util.bind(app);
        app.t2(args);
    }

    void t1(String[] args) throws Exception {
        N88DiskBasicFile disk = new N88DiskBasicFile(args[0]);
//logger.log(Level.TRACE, disk);

        Path dir = Paths.get(args[1]);
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
        }

        for (Entry e : disk.entries()) {
            String name = e.getName();
            if (name.endsWith(".IMG")) {
                Path file = Paths.get(args[1], name);
System.err.println(name + " -> " + file);
                Files.copy(disk.getInputStream(e), file);
            }
        }
    }

    /**
     * java N88DiskBasicFile file
     */
    void t2(String[] args) throws Exception {
        String tmp = "tmp";

        N88DiskBasicFile disk = new N88DiskBasicFile(file);
System.err.println(disk);
//if (true) { return; }

        Path dir = Paths.get(tmp);
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
        }

        for (Entry e : disk.entries()) {
            String name = e.getName();
            if (name.equals("godzi.IMG")) {
                Path file = Paths.get(tmp, name);
System.err.println(name + " -> " + file);
                Files.copy(disk.getInputStream(e), file);
            }
        }
    }

    @Test
    @DisplayName("extract")
    @EnabledIfSystemProperty(named = "vavi.test", matches = "ide")
    void testX() throws IOException {
        Path p = Paths.get(file);
        Path outDir = Paths.get("tmp", p.getFileName().toString().replaceFirst("\\.d88$", ""));
        Files.createDirectories(outDir);

System.err.println("---- " + p);
        Archive disk = new N88DiskBasicFile(p.toAbsolutePath().toString());
        for (Entry e : disk.entries()) {
            Path file = outDir.resolve(e.getName());
System.err.println(e.getName() + " -> " + file);
            Files.copy(disk.getInputStream(e), file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
