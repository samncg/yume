import java.util.ArrayList;
import java.util.List;

/**
 * Signed distance pieces the figure is sculpted from: lofts (a limb or the
 * trunk as a run of cross sections), round cones, ellipsoids, and smooth
 * unions and cuts of them. Distances are in metres and only approximate;
 * the mesher projects onto the zero surface, so that is enough.
 */
interface Sdf {
    double at(double x, double y, double z);

    // ---------------------------------------------------------- pieces

    static Sdf ellipsoid(double cx, double cy, double cz, double rx, double ry, double rz) {
        return (x, y, z) -> {
            double px = x - cx, py = y - cy, pz = z - cz;
            double a = px / rx, b = py / ry, c = pz / rz;
            double k0 = Math.sqrt(a * a + b * b + c * c);
            double d = px / (rx * rx), e = py / (ry * ry), f = pz / (rz * rz);
            double k1 = Math.sqrt(d * d + e * e + f * f);
            if (k1 < 1e-9) return -Math.min(rx, Math.min(ry, rz));
            return k0 * (k0 - 1) / k1;
        };
    }

    /** An ellipsoid turned by degrees about x, then y, then z, round its own centre. */
    static Sdf ellipsoid(double cx, double cy, double cz, double rx, double ry, double rz, double ax, double ay, double az) {
        Sdf e = ellipsoid(0, 0, 0, rx, ry, rz);
        return new Placed(e, Mat.translate(cx, cy, cz).times(Mat.rotZ(az)).times(Mat.rotY(ay)).times(Mat.rotX(ax)));
    }

    /** A cone with round ends: radius r1 at a, r2 at b. */
    static Sdf cone(double ax, double ay, double az, double r1, double bx, double by, double bz, double r2) {
        double bax = bx - ax, bay = by - ay, baz = bz - az;
        double l2 = bax * bax + bay * bay + baz * baz;
        double rr = r1 - r2;
        double a2 = l2 - rr * rr;
        double il2 = 1.0 / l2;
        return (x, y, z) -> {
            double pax = x - ax, pay = y - ay, paz = z - az;
            double yy = pax * bax + pay * bay + paz * baz;
            double zz = yy - l2;
            double qx = pax * l2 - bax * yy, qy = pay * l2 - bay * yy, qz = paz * l2 - baz * yy;
            double x2 = qx * qx + qy * qy + qz * qz;
            double y2 = yy * yy * l2;
            double z2 = zz * zz * l2;
            double k = Math.signum(rr) * rr * rr * x2;
            if (Math.signum(zz) * a2 * z2 > k) return Math.sqrt(x2 + z2) * il2 - r2;
            if (Math.signum(yy) * a2 * y2 < k) return Math.sqrt(x2 + y2) * il2 - r1;
            return (Math.sqrt(x2 * a2 * il2) + yy * rr) * il2 - r1;
        };
    }

    static Sdf sphere(double cx, double cy, double cz, double r) {
        return (x, y, z) -> Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz)) - r;
    }

    // ------------------------------------------------------- combining

    static double smin(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0) / k;
        return Math.min(a, b) - h * h * k * 0.25;
    }

    static double smax(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0) / k;
        return Math.max(a, b) + h * h * k * 0.25;
    }

    default Sdf mirrored() {
        return (x, y, z) -> at(-x, y, z);
    }

    /** Both sides at once: a piece on +x and its mirror, smoothly joined. */
    default Sdf both(double k) {
        return (x, y, z) -> smin(at(x, y, z), at(-x, y, z), k);
    }

    // ------------------------------------------------------------ lofts

    /**
     * A run of cross sections along an axis. Each section gives the centre
     * (two coordinates), the reach to four sides, and how square it is
     * (2 an ellipse, more is boxier).
     *
     * The axis is y (sections across x and z) or z (across x and y).
     */
    final class Loft implements Sdf {
        private final boolean alongZ;
        private final double[] t;
        private final Spline[] s = new Spline[7];
        private final double lo, hi;

        /** rows: t, cu, cv, +u, -u, +v, -v, exponent. */
        Loft(boolean alongZ, double[][] rows) {
            this.alongZ = alongZ;
            t = new double[rows.length];
            for (int i = 0; i < t.length; i++) t[i] = rows[i][0];
            for (int k = 0; k < 7; k++) {
                double[] v = new double[rows.length];
                for (int i = 0; i < v.length; i++) v[i] = rows[i][k + 1];
                s[k] = new Spline(t, v);
            }
            lo = t[0];
            hi = t[t.length - 1];
        }

        /** Distance from the section outline at tt (negative inside). */
        private double section(double tt, double u, double v) {
            double pu = u - s[0].at(tt), pv = v - s[1].at(tt);
            double a = Math.max(1e-4, pu >= 0 ? s[2].at(tt) : s[3].at(tt));
            double b = Math.max(1e-4, pv >= 0 ? s[4].at(tt) : s[5].at(tt));
            double n = Math.max(1.6, s[6].at(tt));
            double qu = Math.abs(pu) / a, qv = Math.abs(pv) / b;
            double k = Math.pow(Math.pow(qu, n) + Math.pow(qv, n), 1.0 / n);
            if (k < 1e-6) return -Math.min(a, b);
            // First order distance: the value over its slope.
            double gu = Math.pow(qu / k, n - 1) / a, gv = Math.pow(qv / k, n - 1) / b;
            return (k - 1) / Math.sqrt(gu * gu + gv * gv);
        }

        @Override
        public double at(double x, double y, double z) {
            double tt = alongZ ? z : y;
            double v = alongZ ? y : z;
            double c = Math.max(lo, Math.min(hi, tt));
            double d = section(c, x, v);
            double over = Math.abs(tt - c);
            if (over == 0) {
                double cap = Math.max(lo - tt, tt - hi);
                return Math.max(d, cap);
            }
            return d > 0 ? Math.sqrt(d * d + over * over) : over;
        }
    }

    static Sdf loftY(double[][] rows) { return new Loft(false, rows); }

    static Sdf loftZ(double[][] rows) { return new Loft(true, rows); }

    // ------------------------------------------------------- placement

    /** A piece modelled in its own space, placed by a rigid matrix. */
    final class Placed implements Sdf {
        final Sdf s;
        final Mat inv;

        Placed(Sdf s, Mat m) {
            this.s = s;
            this.inv = m.rigidInverse();
        }

        @Override
        public double at(double x, double y, double z) {
            double[] m = inv.m;
            return s.at(
                m[0] * x + m[1] * y + m[2] * z + m[3],
                m[4] * x + m[5] * y + m[6] * z + m[7],
                m[8] * x + m[9] * y + m[10] * z + m[11]);
        }
    }

    /** Pieces joined in order, each with its own softness. */
    final class Build implements Sdf {
        private final List<Sdf> parts = new ArrayList<>();
        private final List<double[]> how = new ArrayList<>();

        Build add(Sdf s, double k) {
            parts.add(s);
            how.add(new double[]{k, 1});
            return this;
        }

        /** Carves s away, softly. */
        Build cut(Sdf s, double k) {
            parts.add(s);
            how.add(new double[]{k, -1});
            return this;
        }

        @Override
        public double at(double x, double y, double z) {
            double d = 1e3;
            for (int i = 0; i < parts.size(); i++) {
                double[] h = how.get(i);
                double p = parts.get(i).at(x, y, z);
                d = h[1] > 0 ? (i == 0 ? p : smin(d, p, h[0])) : smax(d, -p, h[0]);
            }
            return d;
        }
    }

    /** Monotone cubic through points: no overshoot between sections. */
    final class Spline {
        private final double[] x, y, m;

        Spline(double[] x, double[] y) {
            this.x = x;
            this.y = y;
            int n = x.length;
            m = new double[n];
            double[] d = new double[n - 1];
            for (int i = 0; i < n - 1; i++) d[i] = (y[i + 1] - y[i]) / (x[i + 1] - x[i]);
            m[0] = d[0];
            m[n - 1] = d[n - 2];
            for (int i = 1; i < n - 1; i++) {
                if (d[i - 1] * d[i] <= 0) m[i] = 0;
                else {
                    double h0 = x[i] - x[i - 1], h1 = x[i + 1] - x[i];
                    double w1 = 2 * h1 + h0, w2 = h1 + 2 * h0;
                    m[i] = (w1 + w2) / (w1 / d[i - 1] + w2 / d[i]);
                }
            }
        }

        double at(double t) {
            int n = x.length;
            if (t <= x[0]) return y[0];
            if (t >= x[n - 1]) return y[n - 1];
            int i = 0;
            while (t > x[i + 1]) i++;
            double h = x[i + 1] - x[i], s = (t - x[i]) / h;
            double s2 = s * s, s3 = s2 * s;
            return (2 * s3 - 3 * s2 + 1) * y[i] + (s3 - 2 * s2 + s) * h * m[i] + (-2 * s3 + 3 * s2) * y[i + 1] + (s3 - s2) * h * m[i + 1];
        }
    }
}

/** A 3 x 4 matrix, row by row. */
final class Mat {
    final double[] m;

    Mat(double... m) { this.m = m; }

    static Mat translate(double x, double y, double z) { return new Mat(1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z); }

    static Mat rotX(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new Mat(1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0);
    }

    static Mat rotY(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new Mat(c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0);
    }

    static Mat rotZ(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new Mat(c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0);
    }

    Mat times(Mat o) {
        double[] r = new double[12];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 4; j++) {
                double v = 0;
                for (int k = 0; k < 3; k++) v += m[i * 4 + k] * o.m[k * 4 + j];
                r[i * 4 + j] = v + (j == 3 ? m[i * 4 + 3] : 0);
            }
        }
        return new Mat(r);
    }

    Mat rigidInverse() {
        double[] r = new double[12];
        for (int i = 0; i < 3; i++) {
            double t = 0;
            for (int j = 0; j < 3; j++) {
                r[i * 4 + j] = m[j * 4 + i];
                t += m[j * 4 + i] * m[j * 4 + 3];
            }
            r[i * 4 + 3] = -t;
        }
        return new Mat(r);
    }

    double[] point(double x, double y, double z) {
        return new double[]{
            m[0] * x + m[1] * y + m[2] * z + m[3],
            m[4] * x + m[5] * y + m[6] * z + m[7],
            m[8] * x + m[9] * y + m[10] * z + m[11]};
    }
}
