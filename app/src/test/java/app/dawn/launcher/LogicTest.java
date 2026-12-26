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
}
