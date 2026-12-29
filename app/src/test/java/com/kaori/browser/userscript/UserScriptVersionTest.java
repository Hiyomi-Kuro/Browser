package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UserScriptVersionTest {

    @Test
    public void comparesNumericSegments() {
        assertTrue(UserScriptVersion.isNewer("1.0.1", "1.0.0"));
        assertTrue(UserScriptVersion.isNewer("1.10", "1.9"));
        assertTrue(UserScriptVersion.isNewer("2.0", "1.9.9"));
        assertTrue(UserScriptVersion.isNewer("1.0.0.1", "1.0.0"));
        assertFalse(UserScriptVersion.isNewer("1.0.0", "1.0.0"));
        assertFalse(UserScriptVersion.isNewer("1.0", "1.0.0"));
        assertFalse(UserScriptVersion.isNewer("1.9", "1.10"));
    }

    @Test
    public void handlesPreReleaseAndVPrefix() {
        assertTrue(UserScriptVersion.isNewer("2.0.0", "2.0.0-beta.1"));
        assertFalse(UserScriptVersion.isNewer("2.0.0-beta.1", "2.0.0"));
        assertTrue(UserScriptVersion.isNewer("2.0.0-beta.2", "2.0.0-beta.1"));
        assertTrue(UserScriptVersion.isNewer("2.0.0-rc.1", "2.0.0-beta.9"));
        assertTrue(UserScriptVersion.isNewer("v1.2.0", "1.1.9"));
        assertEquals(0, UserScriptVersion.compare("1.0.0", "v1.0.0"));
        assertEquals(0, UserScriptVersion.compare("1.0.0+build5", "1.0.0"));
    }

    @Test
    public void handlesEmptyVersionsSafely() {
        assertEquals(0, UserScriptVersion.compare("", ""));
        assertEquals(1, UserScriptVersion.compare("1.0", ""));
        assertEquals(-1, UserScriptVersion.compare("", "1.0"));
        assertFalse(UserScriptVersion.isNewer("", "1.0"));
        assertTrue(UserScriptVersion.isNewer("1.0", ""));
    }
}
