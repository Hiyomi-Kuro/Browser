package com.kaori.browser.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class DownloadNamesTest {

    @Test
    public void sanitizesUnsafeCharacters() {
        String name = DownloadNames.sanitize("../../evil\nname.zip");
        assertFalse(name.contains("/"));
        assertFalse(name.contains("\\"));
        assertFalse(name.contains("\n"));
        assertEquals("zip", DownloadNames.extensionOf(name));
    }

    @Test
    public void fallsBackForEmptyNames() {
        assertEquals("download.bin", DownloadNames.sanitize(""));
        assertEquals("download.bin", DownloadNames.sanitize(null));
    }

    @Test
    public void guessesCommonMimeTypes() {
        assertEquals("application/pdf", DownloadNames.guessMimeType("paper.pdf"));
        assertEquals("image/jpeg", DownloadNames.guessMimeType("photo.JPG"));
        assertEquals("application/octet-stream", DownloadNames.guessMimeType("unknown.bin2"));
    }
}
