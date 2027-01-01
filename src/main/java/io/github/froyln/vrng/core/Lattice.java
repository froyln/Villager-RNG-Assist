package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Lattice search used by the seed cracker: LLL reduction followed by enumeration
 * inside the given intervals. Derived from decompiled code.
 */
public final class Lattice {
    private Lattice() {
    }

    public static List<Long> search(long[] basis, long[] lo, long[] hi, int bits, int maxResults) {
        int n = basis.length;
        long one = 1L << bits;
        long[][] reduced = new long[n][n];
        reduced[0][0] = 1L;
        for (int i = 1; i < n; ++i) {
            reduced[0][i] = basis[i] & (one - 1L);
            reduced[i][i] = one;
        }
        lll(reduced, 0.99);
        double[][] ortho = new double[n][n];
        double[][] mu = new double[n][n];
        double[] norm = new double[n];
        for (int i = 0; i < n; ++i) {
            for (int j = 0; j < n; ++j) {
                ortho[i][j] = reduced[i][j];
            }
            for (int j = 0; j < i; ++j) {
                double dot = 0.0;
                for (int k = 0; k < n; ++k) {
                    dot += (double) reduced[i][k] * ortho[j][k];
                }
                mu[i][j] = dot / norm[j];
                for (int k = 0; k < n; ++k) {
                    ortho[i][k] -= mu[i][j] * ortho[j][k];
                }
            }
            double sum = 0.0;
            for (int k = 0; k < n; ++k) {
                sum += ortho[i][k] * ortho[i][k];
            }
            norm[i] = sum;
        }
        double[] center = new double[n];
        double radius = 0.0;
        for (int k = 0; k < n; ++k) {
            center[k] = (double) lo[k] / 2.0 + (double) hi[k] / 2.0;
            double half = ((double) hi[k] - (double) lo[k]) / 2.0 + 1.0;
            radius += half * half;
        }
        double[] target = new double[n];
        for (int i = 0; i < n; ++i) {
            double dot = 0.0;
            for (int j = 0; j < n; ++j) {
                dot += center[j] * ortho[i][j];
            }
            target[i] = dot / norm[i];
        }
        ArrayList<Long> out = new ArrayList<Long>();
        long[] coeff = new long[n];
        enumerate(n - 1, 0.0, radius, coeff, reduced, mu, norm, target, lo, hi, out, maxResults);
        return out;
    }

    private static void enumerate(int level, double dist, double limit, long[] coeff,
                                  long[][] basis, double[][] mu, double[] norm, double[] target,
                                  long[] lo, long[] hi, List<Long> out, int maxResults) {
        if (out.size() >= maxResults) {
            return;
        }
        int n = coeff.length;
        double center = target[level];
        for (int i = level + 1; i < n; ++i) {
            center -= (double) coeff[i] * mu[i][level];
        }
        double remaining = limit - dist;
        if (remaining < 0.0) {
            return;
        }
        double span = Math.sqrt(remaining / norm[level]);
        long from = (long) Math.ceil(center - span);
        long to = (long) Math.floor(center + span);
        for (long i = from; i <= to; ++i) {
            coeff[level] = i;
            double diff = (double) i - center;
            double next = dist + diff * diff * norm[level];
            if (level == 0) {
                boolean ok = true;
                long first = 0L;
                for (int j = 0; j < n && ok; ++j) {
                    long v = 0L;
                    for (int k = 0; k < n; ++k) {
                        v += coeff[k] * basis[k][j];
                    }
                    if (v < lo[j] || v > hi[j]) {
                        ok = false;
                    }
                    if (j != 0) continue;
                    first = v;
                }
                if (!ok) continue;
                out.add(first);
                if (out.size() < maxResults) continue;
                return;
            }
            enumerate(level - 1, next, limit, coeff, basis, mu, norm, target, lo, hi, out, maxResults);
        }
        coeff[level] = 0L;
    }

    static void lll(long[][] basis, double delta) {
        int rows = basis.length;
        int cols = basis[0].length;
        double[][] mu = new double[rows][rows];
        double[] norm = new double[rows];
        double[][] ortho = new double[rows][cols];
        for (int i = 0; i < rows; ++i) {
            for (int j = 0; j < cols; ++j) {
                ortho[i][j] = basis[i][j];
            }
            for (int k = 0; k < i; ++k) {
                double dot = 0.0;
                for (int j = 0; j < cols; ++j) {
                    dot += (double) basis[i][j] * ortho[k][j];
                }
                mu[i][k] = dot / norm[k];
                for (int j = 0; j < cols; ++j) {
                    ortho[i][j] -= mu[i][k] * ortho[k][j];
                }
            }
            double sum = 0.0;
            for (int j = 0; j < cols; ++j) {
                sum += ortho[i][j] * ortho[i][j];
            }
            norm[i] = sum;
        }
        int i = 1;
        int guard = 0;
        while (i < rows && guard++ < 200000) {
            reduce(basis, mu, i, i - 1);
            if (norm[i] < (delta - mu[i][i - 1] * mu[i][i - 1]) * norm[i - 1]) {
                double m = mu[i][i - 1];
                double newNorm = norm[i] + m * m * norm[i - 1];
                mu[i][i - 1] = m * norm[i - 1] / newNorm;
                norm[i] = norm[i - 1] * norm[i] / newNorm;
                norm[i - 1] = newNorm;
                long[] row = basis[i];
                basis[i] = basis[i - 1];
                basis[i - 1] = row;
                for (int j = 0; j < i - 1; ++j) {
                    double tmp = mu[i][j];
                    mu[i][j] = mu[i - 1][j];
                    mu[i - 1][j] = tmp;
                }
                for (int j = i + 1; j < rows; ++j) {
                    double old = mu[j][i];
                    mu[j][i] = mu[j][i - 1] - m * old;
                    mu[j][i - 1] = old + mu[i][i - 1] * mu[j][i];
                }
                i = Math.max(1, i - 1);
                continue;
            }
            for (int j = i - 2; j >= 0; --j) {
                reduce(basis, mu, i, j);
            }
            ++i;
        }
    }

    private static void reduce(long[][] basis, double[][] mu, int i, int j) {
        if (Math.abs(mu[i][j]) > 0.5) {
            long q = Math.round(mu[i][j]);
            for (int k = 0; k < basis[i].length; ++k) {
                basis[i][k] -= q * basis[j][k];
            }
            mu[i][j] -= (double) q;
            for (int k = 0; k < j; ++k) {
                mu[i][k] -= (double) q * mu[j][k];
            }
        }
    }
}
