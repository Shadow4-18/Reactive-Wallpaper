package com.reactivewallpaper;

import static org.junit.Assert.assertEquals;

import java.util.Calendar;
import java.util.GregorianCalendar;

import org.junit.Test;

public class SeasonDateTest {
    private static int kind(int year, int month, int day, boolean southern) {
        return SeasonLayer.forDate(new GregorianCalendar(year, month, day), southern);
    }

    @Test
    public void holidays() {
        assertEquals(SeasonLayer.CHRISTMAS, kind(2026, Calendar.DECEMBER, 11, false));
        assertEquals(SeasonLayer.CHRISTMAS, kind(2026, Calendar.DECEMBER, 25, true));
        assertEquals(SeasonLayer.NEW_YEAR, kind(2026, Calendar.DECEMBER, 31, false));
        assertEquals(SeasonLayer.NEW_YEAR, kind(2027, Calendar.JANUARY, 1, false));
        assertEquals(SeasonLayer.WINTER, kind(2027, Calendar.JANUARY, 2, false));
        assertEquals(SeasonLayer.VALENTINE, kind(2027, Calendar.FEBRUARY, 14, false));
        // 2027's Lunar New Year is February 6th; lanterns until the Lantern Festival on the 20th,
        // except during Valentine's week.
        assertEquals(SeasonLayer.LUNAR_NEW_YEAR, kind(2027, Calendar.FEBRUARY, 4, false));
        assertEquals(SeasonLayer.LUNAR_NEW_YEAR, kind(2027, Calendar.FEBRUARY, 6, false));
        assertEquals(SeasonLayer.VALENTINE, kind(2027, Calendar.FEBRUARY, 12, false));
        assertEquals(SeasonLayer.LUNAR_NEW_YEAR, kind(2027, Calendar.FEBRUARY, 20, false));
        assertEquals(SeasonLayer.WINTER, kind(2027, Calendar.FEBRUARY, 21, false));
        assertEquals(SeasonLayer.WINTER, kind(2027, Calendar.FEBRUARY, 3, false));
        // 2028's falls in January.
        assertEquals(SeasonLayer.LUNAR_NEW_YEAR, kind(2028, Calendar.JANUARY, 26, false));
    }

    @Test
    public void seasons() {
        assertEquals(SeasonLayer.HALLOWEEN, kind(2026, Calendar.OCTOBER, 20, false));
        assertEquals(SeasonLayer.PETALS, kind(2026, Calendar.APRIL, 1, false));
        assertEquals(SeasonLayer.LEAVES, kind(2026, Calendar.APRIL, 1, true));
        assertEquals(SeasonLayer.FIREFLIES, kind(2026, Calendar.JULY, 1, false));
    }
}
