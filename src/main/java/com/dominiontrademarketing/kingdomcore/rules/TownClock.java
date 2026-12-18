package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;

/**
 * The town's day for its sounds (town life plan item 6): when the bell tolls, when the smith works, when the bard
 * plays, and what the night watch calls. Plain numbers only, so it is unit tested. Minecraft day time 0 is 6 AM,
 * 6000 noon, 12000 6 PM, 18000 midnight.
 */
public final class TownClock {
    /** Dawn, dusk and midnight: day time and how many strokes of the bell. */
    public static final int[][] BELL = {{0, 3}, {12000, 3}, {18000, 1}};
    /** The night watch calls the hour at 8 PM, 10 PM, 2 AM and 4 AM (midnight has the bell). */
    public static final int[] WATCH = {14000, 16000, 20000, 22000};
    /** A clock jump bigger than this (sleeping, /time set) skips the events in between instead of playing them all. */
    public static final int MAX_STEP = 200;

    private TownClock() {}

    /** True if day time {@code mark} was passed going from {@code prev} to {@code now} (both any long, wraps daily). */
    public static boolean crossed(long prev, long now, int mark) {
        long step = now - prev;
        if (step <= 0 || step > MAX_STEP) return false;
        long p = Math.floorMod(prev, 24000L), n = p + step;
        return (p < mark && n >= mark) || (p < mark + 24000L && n >= mark + 24000L);
    }

    /** Hour of the day, 0..23, for a day time. */
    public static int hour(long dayTime) {
        return (int) ((Math.floorMod(dayTime, 24000L) / 1000 + 6) % 24);
    }

    /** What the night watch calls at this hour. */
    public static String watchCall(int hour) {
        String h = switch (hour) {
            case 0 -> "Midnight";
            case 12 -> "Noon";
            default -> WORDS[hour % 12] + " o'clock";
        };
        return h + ", and all's well!";
    }

    private static final String[] WORDS = {"Twelve", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight",
            "Nine", "Ten", "Eleven"};

    /** The smith works from 7 AM to 5:30 PM. */
    public static boolean forgeHours(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        return t >= 1000 && t <= 11500;
    }

    /** The bard plays from 6 PM to 1 AM. */
    public static boolean bardHours(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        return t >= 12000 && t <= 19000;
    }

    /** One note of a tune: when (ticks from the start), note block pitch click 0..24, and whether it is bass. */
    public record Note(int at, int click, boolean bass) {
        /** The sound's pitch: click 12 is 1.0, one octave each way is 0.5 / 2.0, like a note block. */
        public float pitch() {
            return (float) Math.pow(2.0, (click - 12) / 12.0);
        }
    }

    /**
     * A tune written as "click:ticks click:ticks ..." for the melody; a bass note (root, then fifth) falls on every
     * {@code bar} ticks. Rests are "-:ticks".
     */
    public static List<Note> tune(String melody, int bar, int root, int fifth) {
        List<Note> out = new ArrayList<>();
        int t = 0;
        for (String part : melody.trim().split("\\s+")) {
            String[] kv = part.split(":");
            int len = Integer.parseInt(kv[1]);
            if (!kv[0].equals("-")) out.add(new Note(t, Integer.parseInt(kv[0]), false));
            t += len;
        }
        int end = t;
        for (int b = 0, i = 0; b < end; b += bar, i++) out.add(new Note(b, i % 2 == 0 ? root : fifth, true));
        out.sort((a, c) -> Integer.compare(a.at(), c.at()));
        return out;
    }

    /** Length of a tune in ticks (its last note plus a beat). */
    public static int length(List<Note> notes) {
        int last = 0;
        for (Note n : notes) last = Math.max(last, n.at());
        return last + 8;
    }

    /** Three short folk tunes for the tavern (G major reel, E minor air, quick jig). */
    public static final List<List<Note>> TUNES = List.of(
            tune("13:4 12:4 10:4 8:8 5:4 6:4 8:4 10:8 8:4 6:4 5:4 3:8 1:4 3:4 5:4 6:4 8:4 10:4 8:12 "
                    + "13:4 15:4 17:4 15:8 13:4 12:4 10:4 8:8 10:4 12:4 13:4 12:4 10:4 8:4 13:16", 12, 1, 8),
            tune("10:6 8:2 6:4 5:4 3:4 5:4 6:8 5:4 3:4 1:4 3:4 5:12 10:6 12:2 13:4 12:4 10:4 8:4 6:4 5:4 3:4 5:4 10:16",
                    16, 10, 5),
            tune("1:3 5:3 8:3 13:6 8:3 13:3 15:6 13:3 12:3 10:6 8:6 10:3 8:3 6:3 5:3 3:6 1:12 "
                    + "8:3 10:3 12:3 13:6 12:3 10:3 8:6 6:3 5:3 3:6 5:6 1:12", 12, 1, 8));
}
