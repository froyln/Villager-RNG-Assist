package io.github.froyln.vrng.core;

/** Linear congruential generator helpers (java.util.Random). */
public final class Lcg {
    public static final long A = 25214903917L;
    public static final long C = 11L;
    public static final long MASK = 0xFFFFFFFFFFFFL;

    private Lcg() {
    }

    public static long step(long state) {
        return state * A + C & MASK;
    }

    public static long[] jump(long steps) {
        long a = 1L, b = 0L, ma = A, mb = C;
        long n = steps;
        while (n > 0L) {
            if ((n & 1L) != 0L) {
                a = a * ma & MASK;
                b = b * ma + mb & MASK;
            }
            mb = mb * ma + mb & MASK;
            ma = ma * ma & MASK;
            n >>= 1;
        }
        return new long[]{a, b};
    }

    public static long advance(long seed, long steps) {
        long[] s = jump(steps);
        return s[0] * seed + s[1] & MASK;
    }

    public static long inverse(long a, int bits) {
        long x = a;
        for (int i = 0; i < 6; ++i) {
            x *= 2L - a * x;
        }
        return bits == 64 ? x : x & (1L << bits) - 1L;
    }

    /** Sound pitch to the 0..126 tone index used by the 1.12.2 client sound. */
    public static int tone(float f, float f2) {
        float f3 = (f - f2) * 0.2f + 1.0f;
        return (int) (f3 * 63.0f);
    }

    public static int toneAfter(long seed) {
        long s1 = step(seed);
        long s2 = step(s1);
        return tone((float) ((int) (s1 >>> 24)) / 1.6777216E7f,
                (float) ((int) (s2 >>> 24)) / 1.6777216E7f);
    }
}
