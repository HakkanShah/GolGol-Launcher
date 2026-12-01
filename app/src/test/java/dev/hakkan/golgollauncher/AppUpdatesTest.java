package dev.hakkan.golgollauncher;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppUpdatesTest {
    @Test
    public void comparesStableVersionComponentsNumerically() {
        assertTrue(AppUpdates.isNewer("v3.10.0", "3.9.9"));
        assertTrue(AppUpdates.isNewer("v4.0.0", "3.10.0"));
        assertFalse(AppUpdates.isNewer("v3.5.0", "3.5.0"));
        assertFalse(AppUpdates.isNewer("v3.4.9", "3.5.0"));
    }

    @Test
    public void ignoresPrereleasesAndMalformedTags() {
        assertFalse(AppUpdates.isNewer("v4.0.0-beta", "3.5.0"));
        assertFalse(AppUpdates.isNewer("v9999999999.0.0", "3.5.0"));
        assertFalse(AppUpdates.isNewer("latest", "3.5.0"));
    }
}
