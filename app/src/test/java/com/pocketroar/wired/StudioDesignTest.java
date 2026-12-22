package com.pocketroar.wired;

import org.junit.Test;
import static com.pocketroar.wired.StudioColors.*;
import static org.junit.Assert.*;

public class StudioDesignTest {
    @Test public void monitorFitsFixedAspectWithoutCroppingInWideOrNarrowWindows() {
        assertEquals(new PreviewFit.Size(384, 216), PreviewFit.inside(400, 216));
        assertEquals(new PreviewFit.Size(320, 180), PreviewFit.inside(320, 260));
        assertEquals(new PreviewFit.Size(375, 211), PreviewFit.inside(375, 212));
        assertEquals(new PreviewFit.Size(1, 1), PreviewFit.inside(1, 1));
        assertEquals(new PreviewFit.Size(0, 0), PreviewFit.inside(0, 130));
    }

    @Test public void textControlsAndStatusRemainLegibleAgainstTheirOwnSurfaces() {
        assertTextContrast(TEXT, WINDOW);
        assertTextContrast(SECONDARY, WINDOW);
        assertTextContrast(SECONDARY, PANEL);
        assertTextContrast(TEXT, CONTROL);
        assertTextContrast(DISABLED, PANEL);
        assertTextContrast(MINT_INK, MINT);
        assertTextContrast(MINT, MINT_SHADE);
        assertTextContrast(AMBER, AMBER_SHADE);
        assertTextContrast(STOP_TEXT, STOP_SHADE);
        assertTrue("Field outline must be distinct from the panel", ratio(STROKE, PANEL) >= 3.0);
    }

    private static void assertTextContrast(int foreground, int background) {
        assertTrue(String.format("text #%08x on #%08x", foreground, background),
            ratio(foreground, background) >= 4.5);
    }

    private static double ratio(int first, int second) {
        double a = luminance(first), b = luminance(second);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    private static double luminance(int color) {
        return .2126 * channel((color >>> 16) & 255) + .7152 * channel((color >>> 8) & 255)
            + .0722 * channel(color & 255);
    }

    private static double channel(int value) {
        double srgb = value / 255.0;
        return srgb <= .04045 ? srgb / 12.92 : Math.pow((srgb + .055) / 1.055, 2.4);
    }
}
