package app.dawn.launcher;

import static org.junit.Assert.*;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

public class LogicTest {
    @Test public void calculatorWorks() {
        assertEquals("14", Calc.eval("2+3*4"));
        assertEquals("20", Calc.eval("(2 + 3) × 4"));
        assertEquals("0.3", Calc.eval("0.1+0.2"));
        assertEquals("-9", Calc.eval("-3^2"));
        assertEquals("1234.5", Calc.eval("1,234+0.5"));
        assertEquals("2.5", Calc.eval("10÷4"));
    }

    @Test public void calculatorIgnoresOrdinarySearches() {
        for (String s : new String[]{"whatsapp", "2048", "1+", "5/0", "", "-", "a+b", "1..2+3", "(1+2", "12-"}) assertNull(s, Calc.eval(s));
    }

    @Test public void searchRanksBestMatchFirst() {
        assertEquals(0, Apps.rank("Maps", "ma"));
        assertEquals(1, Apps.rank("Google Maps", "ma"));
        assertEquals(2, Apps.rank("Google Play Store", "gps"));
        assertEquals(3, Apps.rank("WhatsApp", "app"));
        assertEquals(3, Apps.rank("You Tube", "youtube"));
        assertEquals(-1, Apps.rank("Maps", "xyz"));
    }

    @Test public void everyWallpaperIsShownBeforeAnyRepeats() {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 2497; i++) keys.add("k" + i);
        Set<String> seen = new HashSet<>();
        for (long day = 20812; day < 20812 + keys.size(); day++) assertTrue(seen.add(Wallpapers.pick(keys, 42, day)));
        assertEquals(Wallpapers.pick(keys, 42, 20812), Wallpapers.pick(keys, 42, 20812));
        assertNotEquals(Wallpapers.pick(keys, 42, 20812), Wallpapers.pick(keys, 42, 20813));
    }

    @Test public void indexIsWellFormed() throws Exception {
        Set<String> seen = new HashSet<>();
        for (String s : Files.readAllLines(Paths.get("src/main/assets/index.txt"))) {
            String[] p = s.split("\t", 2);
            assertEquals(s, 2, p.length);
            assertTrue(s, "pan".indexOf(p[0].charAt(0)) >= 0 && !p[1].isEmpty());
            assertTrue("repeated " + p[0], seen.add(p[0]));
        }
        assertTrue(seen.size() > 1500);
    }

    @Test public void widgetPlacesSurviveSavingAndUpgrading() {
        String now = "7:28:200:304:120:1,9:0:16:64:64:2";
        assertEquals(now, Widgets.format(Widgets.parse(now, 304)));
        assertEquals("7:28:200:304:120:1,9:28:332:304:60:1", Widgets.format(Widgets.parse("7:120,9:60", 304)));
        assertTrue(Widgets.parse("", 304).isEmpty());
    }

    @Test public void clearLookHidesTheCardAndKeepsTheText() {
        assertEquals(0, alpha(Widgets.clear(1, true), 1, 1), .02);    // white card
        assertEquals(1, alpha(Widgets.clear(1, true), 0, 1), .02);    // black text on it
        assertEquals(.5, alpha(Widgets.clear(1, true), 0, .5f), .02); // its soft edge
        assertEquals(0, alpha(Widgets.clear(.2f, false), .2f, 1), .02); // dark card
        assertEquals(1, alpha(Widgets.clear(.2f, false), 1, 1), .02);   // white text on it
        assertEquals(0, alpha(Widgets.clear(.2f, false), 0, 0), .02);   // empty area
        assertEquals(0, alpha(Widgets.clear(1, true), 0, 0), .02);
    }

    private static double alpha(float[] m, float grey, float a) {
        return Math.max(0, Math.min(1, (m[15] + m[16] + m[17]) * grey + m[18] * a + m[19] / 255));
    }
}
