package com.ratedplay.rating.engine;

import java.util.List;

/**
 * Glicko-2 for one rating period (Glickman, 2013). Pure maths in the internal (mu, phi) scale.
 * Returns, besides the new state, each game's exact contribution to the rating change:
 * mu' - mu = phi'^2 * sum(g_j (s_j - E_j)), so the contributions sum to the total by construction.
 */
public final class Glicko2 {

    public static final double SCALE = 173.7178; // 400 / ln(10)
    public static final double CENTRE = 1500.0;
    private static final double CONVERGENCE = 1e-6;

    private Glicko2() {
    }

    public record Opponent(double rating, double deviation, double score) {
    }

    public record Result(double rating, double deviation, double volatility, double[] contributions, double[] expected) {
    }

    public static double expected(double rating, double opponentRating, double opponentDeviation) {
        double mu = (rating - CENTRE) / SCALE;
        double muJ = (opponentRating - CENTRE) / SCALE;
        return e(mu, muJ, g(opponentDeviation / SCALE));
    }

    public static Result update(double rating, double deviation, double volatility, List<Opponent> games, double tau) {
        double mu = (rating - CENTRE) / SCALE;
        double phi = deviation / SCALE;
        if (games.isEmpty()) {
            double phiStar = Math.sqrt(phi * phi + volatility * volatility);
            return new Result(rating, phiStar * SCALE, volatility, new double[0], new double[0]);
        }

        int n = games.size();
        double[] gj = new double[n];
        double[] ej = new double[n];
        double vInv = 0;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            Opponent o = games.get(i);
            double muJ = (o.rating() - CENTRE) / SCALE;
            gj[i] = g(o.deviation() / SCALE);
            ej[i] = e(mu, muJ, gj[i]);
            vInv += gj[i] * gj[i] * ej[i] * (1 - ej[i]);
            sum += gj[i] * (o.score() - ej[i]);
        }
        double v = 1.0 / vInv;
        double delta = v * sum;

        double newSigma = newVolatility(phi, v, delta, volatility, tau);
        double phiStar = Math.sqrt(phi * phi + newSigma * newSigma);
        double newPhi = 1.0 / Math.sqrt(1.0 / (phiStar * phiStar) + 1.0 / v);

        double[] contributions = new double[n];
        double newMu = mu;
        for (int i = 0; i < n; i++) {
            double c = newPhi * newPhi * gj[i] * (games.get(i).score() - ej[i]);
            contributions[i] = c * SCALE;
            newMu += c;
        }
        return new Result(newMu * SCALE + CENTRE, newPhi * SCALE, newSigma, contributions, ej);
    }

    private static double newVolatility(double phi, double v, double delta, double sigma, double tau) {
        double a = Math.log(sigma * sigma);
        double phi2 = phi * phi;
        double delta2 = delta * delta;
        java.util.function.DoubleUnaryOperator f = x -> {
            double ex = Math.exp(x);
            double denom = phi2 + v + ex;
            return ex * (delta2 - phi2 - v - ex) / (2 * denom * denom) - (x - a) / (tau * tau);
        };

        double bigA = a;
        double bigB;
        if (delta2 > phi2 + v) {
            bigB = Math.log(delta2 - phi2 - v);
        } else {
            int k = 1;
            while (f.applyAsDouble(a - k * tau) < 0) {
                k++;
            }
            bigB = a - k * tau;
        }
        double fA = f.applyAsDouble(bigA);
        double fB = f.applyAsDouble(bigB);
        int guard = 0;
        while (Math.abs(bigB - bigA) > CONVERGENCE && guard++ < 100) {
            double bigC = bigA + (bigA - bigB) * fA / (fB - fA);
            double fC = f.applyAsDouble(bigC);
            if (fC * fB <= 0) {
                bigA = bigB;
                fA = fB;
            } else {
                fA = fA / 2;
            }
            bigB = bigC;
            fB = fC;
        }
        return Math.exp(bigA / 2);
    }

    private static double g(double phi) {
        return 1.0 / Math.sqrt(1 + 3 * phi * phi / (Math.PI * Math.PI));
    }

    private static double e(double mu, double muJ, double g) {
        return 1.0 / (1 + Math.exp(-g * (mu - muJ)));
    }
}
