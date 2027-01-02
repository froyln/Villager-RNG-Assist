package io.github.froyln.vrng.core;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** Recovers a villager's Random state from adult sound pitches. No Minecraft code. */
public final class Cracker {
    private static final long M = 0x5DEECE66DL, C = 0xBL;
    private static final long MASK48 = (1L << 48) - 1, MASK46 = (1L << 46) - 1;

    /**
     * ticks[i] and pitches[i] describe sound i. The calls between two sounds are tried from
     * tickGap+minExtra to tickGap+maxExtra. Returns every possible state after the LAST pitch.
     */
    public static Set<Long> crack(long[] ticks, float[] pitches, int minExtra, int maxExtra) {
        // Four pitches already pin down the 48-bit state. Following the remaining ones is a plain
        // replay, so a wide range of extra calls stays cheap.
        int base = Math.min(4, pitches.length);
        Set<Long> found = new LinkedHashSet<>();
        search(ticks, Arrays.copyOf(pitches, base), minExtra, maxExtra, new int[base], 1, found);
        for (int i = base; i < pitches.length && !found.isEmpty(); i++) {
            int gap = (int) (ticks[i] - ticks[i - 1]);
            Set<Long> next = new LinkedHashSet<>();
            for (long end : found) follow(end, gap + minExtra, gap + maxExtra, pitches[i], next);
            found = next;
        }
        return found;
    }

    /** Adds the states after {@code pitch} when it lies from..to calls after the previous pitch. */
    private static void follow(long end, int from, int to, float pitch, Set<Long> out) {
        long s = end; // state after the second nextFloat of the previous pitch: call 1
        for (int call = 2; call <= to; call++) {
            s = (s * M + C) & MASK48;
            long next = (s * M + C) & MASK48;
            if (call >= from && pitch(s, next) == pitch) out.add(next);
        }
    }

    private static float pitch(long first, long second) {
        float x = (int) (first >>> 24) / (float) (1 << 24);
        float y = (int) (second >>> 24) / (float) (1 << 24);
        return (x - y) * 0.2F + 1.0F;
    }

    private static void search(long[] ticks, float[] p, int min, int max, int[] at, int i, Set<Long> found) {
        if (i == p.length) {
            solve(p, at, found);
            return;
        }
        int gap = (int) (ticks[i] - ticks[i - 1]);
        for (int extra = min; extra <= max; extra++) {
            at[i] = at[i - 1] + gap + extra;
            search(ticks, p, min, max, at, i + 1, found);
        }
    }

    /** at[i] = calls from the first pitch's first nextFloat to pitch i's first nextFloat. */
    private static void solve(float[] p, int[] at, Set<Long> found) {
        int n = p.length;
        long[] mult = new long[n], lo = new long[n], hi = new long[n];
        long width = (long) (1e-6 * (1L << 46));
        for (int i = 0; i < n; i++) {
            long a = 1, b = 0;
            for (int k = 0; k < at[i]; k++) {
                a = (a * M) & MASK48;
                b = (b * M + C) & MASK48;
            }
            long diff = Math.round((p[i] - 1.0) / 0.2F * (1L << 48));
            long center = ((diff - (1 - M) * b + C) & MASK48) >> 2;
            mult[i] = a;
            lo[i] = center - width;
            hi[i] = center + width;
        }
        // Inverse of (1 - M) / 4 modulo a power of two (Newton's method)
        long t = (1 - M) >> 2, inv = t;
        for (int k = 0; k < 6; k++) inv *= 2 - t * inv;

        for (long u : Lattice.search(mult, lo, hi, 46, 16)) {
            long low = (u * inv) & MASK46;
            for (long top = 0; top < 4; top++) {
                long end = verify(low | (top << 46), p, at);
                if (end >= 0) found.add(end);
            }
        }
    }

    /** Replays the exact float math; returns the state after the last pitch, or -1. */
    private static long verify(long first, float[] p, int[] at) {
        long s = first;
        int pos = 0;
        for (int i = 0; i < p.length; i++) {
            for (; pos < at[i]; pos++) s = (s * M + C) & MASK48;
            long next = (s * M + C) & MASK48;
            if (pitch(s, next) != p[i]) return -1;
            if (i == p.length - 1) return next;
        }
        return -1;
    }

    public static void main(String[] args) {
        long[] ticks = {2275, 2298, 2319, 2341, 2363};
        float[] pitches = {1.0666162F, 0.9660221F, 0.82506764F, 0.8746008F, 0.99071425F};
        long start = System.currentTimeMillis();
        System.out.println("found " + crack(ticks, pitches, 1, 7)
                + " expected 199938037544172 in " + (System.currentTimeMillis() - start) + " ms");
    }
}
