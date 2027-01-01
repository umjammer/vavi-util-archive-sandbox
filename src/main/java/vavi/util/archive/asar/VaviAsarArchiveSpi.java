/*
 * Copyright (c) 2027 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.archive.asar;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

import vavi.util.archive.Archive;


/**
 * A service provider for ASAR archive file.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2027/01/01 umjammer initial version <br>
 */
public class VaviAsarArchiveSpi extends AsarArchiveSpi {

    @Override
    public boolean canExtractInput(Object target) throws IOException {

        // smaller than the fixed part of the header is not asar
        if (!isSupported(target) || !((File) target).isFile() || ((File) target).length() < 16) {
            return false;
        }

        return super.canExtractInput(new BufferedInputStream(Files.newInputStream(((File) target).toPath())), true);
    }

    @Override
    public Archive createArchiveInstance(Object obj, Map<String, ?> env) throws IOException {
        return new VaviAsarArchive((File) obj);
    }

    @Override
    public Class<?>[] getInputTypes() {
        return new Class[] {File.class};
    }
}
