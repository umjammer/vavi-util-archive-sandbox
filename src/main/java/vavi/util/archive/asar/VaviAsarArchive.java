/*
 * Copyright (c) 2027 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.archive.asar;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.json.JSONException;
import org.json.JSONObject;

import vavi.util.archive.Archive;
import vavi.util.archive.Entry;

import static java.lang.System.Logger.Level.WARNING;
import static java.lang.System.getLogger;


/**
 * Represents an ASAR archive file.
 * <pre>
 *  offset
 *   0     uint32 LE  4 (size of the next field)
 *   4     uint32 LE  header size (from offset 8 to the contents)
 *   8     uint32 LE  header payload size
 *  12     uint32 LE  json length
 *  16     json, padded to 4 bytes
 *  8 + header size   contents
 * </pre>
 * Files marked as "unpacked" have no contents in the archive,
 * those are in the directory "foo.asar.unpacked" next to the archive "foo.asar".
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2027/01/01 umjammer initial version <br>
 * @see "https://github.com/electron/asar"
 */
public class VaviAsarArchive implements Archive {

    private static final Logger logger = getLogger(VaviAsarArchive.class.getName());

    /** position of the json */
    private static final int JSON_OFFSET = 16;

    /** limit for following symbolic links */
    private static final int MAX_LINKS = 16;

    private final String name;

    private final FileChannel channel;

    /** "foo.asar.unpacked" */
    private final Path unpackedDir;

    /** key is the entry name */
    private final Map<String, VaviAsarEntry> entries = new TreeMap<>();

    /** */
    public VaviAsarArchive(File file) throws IOException {
        this.name = file.getName();
        this.unpackedDir = Path.of(file.getAbsolutePath() + ".unpacked").normalize();
        this.channel = FileChannel.open(file.toPath(), StandardOpenOption.READ);
        try {
            readHeader();
        } catch (JSONException | NumberFormatException e) {
            channel.close();
            throw new IOException("invalid asar header: " + file, e);
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    /** */
    private void readHeader() throws IOException {
        ByteBuffer sizes = read(0, JSON_OFFSET).order(ByteOrder.LITTLE_ENDIAN);
        long headerSize = Integer.toUnsignedLong(sizes.getInt(4));
        long jsonLength = Integer.toUnsignedLong(sizes.getInt(12));
        long base = 8 + headerSize;
        if (JSON_OFFSET + jsonLength > base || base > channel.size() || jsonLength > Integer.MAX_VALUE - 8) {
            throw new IOException("invalid asar header: header size: " + headerSize + ", json length: " + jsonLength);
        }

        String json = new String(read(JSON_OFFSET, (int) jsonLength).array(), StandardCharsets.UTF_8);
        addEntries("", new JSONObject(json).getJSONObject("files"), base);
    }

    /** reads exactly {@code length} bytes */
    private ByteBuffer read(long position, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, position + buffer.position()) < 0) {
                throw new EOFException("unexpected end of file: " + name);
            }
        }
        return buffer.flip();
    }

    /** */
    private void addEntries(String parent, JSONObject files, long base) {
        for (String key : files.keySet()) {
            String path = parent + "/" + key;
            JSONObject node = files.getJSONObject(key);
            if (node.has("files")) {
                addEntries(path, node.getJSONObject("files"), base);
                continue;
            }

            VaviAsarEntry entry;
            if (node.has("link")) {
                entry = new VaviAsarEntry(path, 0);
                entry.link = node.getString("link");
            } else {
                entry = new VaviAsarEntry(path, node.getLong("size"));
                entry.unpacked = node.optBoolean("unpacked");
                if (!entry.unpacked) {
                    // offset is a string because it may exceed the range of integer in javascript
                    entry.offset = base + Long.parseLong(node.getString("offset"));
                }
            }
            entries.put(path, entry);
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    @Override
    public Entry[] entries() {
        return entries.values().toArray(new Entry[0]);
    }

    @Override
    public Entry getEntry(String name) {
        return entries.get(name);
    }

    /**
     * {@inheritDoc}
     * @return null when the entry is not found, or the entry is unpacked and
     *         the file doesn't exist in the directory "foo.asar.unpacked"
     */
    @Override
    public InputStream getInputStream(Entry entry) throws IOException {
        VaviAsarEntry e = entries.get(entry.getName());
        for (int i = 0; e != null && e.link != null; i++) {
            if (i == MAX_LINKS) {
                throw new IOException("too many links: " + entry.getName());
            }
            e = entries.get("/" + e.link.replace('\\', '/'));
        }
        if (e == null) {
            return null;
        }
        return e.unpacked ? openUnpacked(e) : new ContentInputStream(e.offset, e.getSize());
    }

    /** */
    private InputStream openUnpacked(VaviAsarEntry entry) throws IOException {
        Path path = unpackedDir.resolve(entry.getName().substring(1)).normalize();
        if (!path.startsWith(unpackedDir)) {
            throw new IOException("entry is outside of the unpacked directory: " + entry.getName());
        }
        if (!Files.exists(path)) {
logger.log(WARNING, "unpacked file is not found: " + path);
            return null;
        }
        return Files.newInputStream(path);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int size() {
        return entries.size();
    }

    /** A part of the archive file. Doesn't share the position with other streams. */
    private class ContentInputStream extends InputStream {

        private long position;
        private long remaining;

        ContentInputStream(long position, long size) {
            this.position = position;
            this.remaining = size;
        }

        @Override
        public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return 0;
            }
            if (remaining <= 0) {
                return -1;
            }
            int l = channel.read(ByteBuffer.wrap(b, off, (int) Math.min(len, remaining)), position);
            if (l < 0) {
                throw new EOFException("unexpected end of file: " + name);
            }
            position += l;
            remaining -= l;
            return l;
        }

        @Override
        public int available() {
            return (int) Math.min(remaining, Integer.MAX_VALUE);
        }
    }
}
