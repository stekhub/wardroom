package io.github.stekhub.wardroom.windows.internal;

import java.io.IOException;
import java.net.URI;

/** Opens an address in the default browser of the owner. It exists only in the desktop mode. */
interface LinkOpener {

    /**
     * @param link an address that passed {@link OpenableLink}
     * @throws IOException when no browser could be asked
     */
    void open(URI link) throws IOException;
}
