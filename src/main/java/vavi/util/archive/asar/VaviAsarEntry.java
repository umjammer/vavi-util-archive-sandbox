/*
 * Copyright (c) 2027 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.archive.asar;

import vavi.util.archive.CommonEntry;


/**
 * Represents a file entry in an ASAR archive.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2027/01/01 umjammer initial version <br>
 */
public class VaviAsarEntry extends CommonEntry {

    /** absolute position of the contents in the archive file, meaningless when unpacked or link */
    long offset;

    /** true when the contents are in "foo.asar.unpacked/" instead of the archive */
    boolean unpacked;

    /** path from the archive root when this is a symbolic link, otherwise null */
    String link;

    /** for {@link #clone()} */
    public VaviAsarEntry() {
    }

    /** */
    VaviAsarEntry(String name, long size) {
        setName(name);
        setSize(size);
        setCompressedSize(size);
        setCrc(-1);
        setMethod(-1);
        setTime(-1);
    }

    /** Returns true when the contents are stored outside the archive, in "foo.asar.unpacked/". */
    public boolean isUnpacked() {
        return unpacked;
    }

    /** Returns the link target (a path from the archive root), or null if this is not a symbolic link. */
    public String getLink() {
        return link;
    }
}
