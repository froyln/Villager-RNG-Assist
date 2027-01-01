package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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
        Set<Long> found = new LinkedHashSet<>();
        search(ticks, pitches, minExtra, maxExtra, new int[pitches.length], 1, found);
        return found;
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
            float x = (int) (s >>> 24) / (float) (1 << 24);
            float y = (int) (next >>> 24) / (float) (1 << 24);
            if ((x - y) * 0.2F + 1.0F != p[i]) return -1;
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
