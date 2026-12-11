package com.reactivewallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FoldFramingTest {
    @Test
    public void screenShapes() {
        // A Fold's cover screen is tall; its inner screen is nearly square, either way up.
        assertFalse(WallpaperSettings.unfoldedShape(1080, 2520));
        assertTrue(WallpaperSettings.unfoldedShape(1968, 2184));
        assertTrue(WallpaperSettings.unfoldedShape(2184, 1968));
    }

    @Test
    public void eachScreenUsesItsOwnFraming() {
        WallpaperSettings s = new WallpaperSettings();
        s.imageZoom = 1.5f;
        s.imagePanX = 0.2f;
        s.unfoldedZoom = 1f;
        s.unfoldedPanX = -0.1f;
        // Off: both screens share the one framing.
        float[] inner = WallpaperRenderer.fit(1000, 1000, 1968, 2184, s, true);
        assertEquals(0.2f * 1968, inner[2], 0.01f);
        s.unfoldedFraming = true;
        float[] cover = WallpaperRenderer.fit(1000, 1000, 1080, 2520, s, true);
        inner = WallpaperRenderer.fit(1000, 1000, 1968, 2184, s, true);
        assertEquals(2.52f * 1.5f, cover[0], 0.01f);
        assertEquals(0.2f * 1080, cover[2], 0.01f);
        assertEquals(2.184f, inner[0], 0.01f);
        assertEquals(-0.1f * 1968, inner[2], 0.01f);
    }
}
