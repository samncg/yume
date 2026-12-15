import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.IntStream;
import java.util.zip.GZIPOutputStream;

/**
 * What the app needs besides the surface: which bones move each vertex and
 * how much, how hidden each vertex is from the sky, and the guide lines
 * drawn on the body. The bone numbers are shared with the app's FigureRig.
 */
final class Rig {
    static final int PELVIS = 0, WAIST = 1, CHEST = 2, NECK = 3, HEAD = 4, LEFT = 5, SIDE = 26;
    // Offsets within a side.
    static final int CLAV = 0, ARM0 = 1, ARM1 = 2, FORE0 = 3, FORE1 = 4, HAND = 5, FINGER = 6, THUMB = 18, THIGH0 = 21, THIGH1 = 22, SHIN = 23, FOOT = 24, TOES = 25;
    static final int BONES = LEFT + 2 * SIDE;

    final TriMesh t;
    final Sculpt s;
    final int n;
    final float[][] w; // by bone
    final float[] ao;
    final List<double[]> guidePoints = new ArrayList<>(); // a, b, t
    final List<int[]> guideSegs = new ArrayList<>(); // p, q, kind

    private record Seg(int bone, double[] a, double[] b, double near) {}

    Rig(TriMesh t, Sculpt s, double[] nrm) {
        this.t = t;
        this.s = s;
        n = t.verts();
        w = weights();
        ao = occlusion(nrm);
        guides();
    }

    // ------------------------------------------------------------- weights

    private List<Seg> bones() {
        List<Seg> r = new ArrayList<>();
        r.add(new Seg(PELVIS, v(0, 0.90, -0.02), v(0, 1.025, -0.01), 0));
        r.add(new Seg(PELVIS, v(-0.10, 0.985, 0), v(0.10, 0.985, 0), 0.01));
        r.add(new Seg(PELVIS, v(-0.07, 0.925, -0.065), v(0.07, 0.925, -0.065), 0.01));
        r.add(new Seg(WAIST, v(0, 1.05, -0.012), v(0, 1.155, -0.014), 0));
        r.add(new Seg(WAIST, v(-0.07, 1.10, 0), v(0.07, 1.10, 0), 0));
        r.add(new Seg(CHEST, v(0, 1.185, -0.016), v(0, 1.44, -0.022), 0));
        r.add(new Seg(CHEST, v(-0.09, 1.225, 0), v(0.09, 1.225, 0), 0));
        r.add(new Seg(CHEST, v(-0.085, 1.31, 0), v(0.085, 1.31, 0), 0.005));
        r.add(new Seg(NECK, v(0, 1.478, -0.028), v(0, 1.555, -0.012), 0));
        r.add(new Seg(HEAD, v(0, 1.60, -0.01), v(0, 1.69, -0.01), 0.02));
        r.add(new Seg(HEAD, v(0, 1.575, 0.01), v(0, 1.545, 0.06), 0.005));
        for (int side = 0; side < 2; side++) {
            int b = LEFT + side * SIDE;
            double m = side == 0 ? 1 : -1;
            r.add(new Seg(b + CLAV, m(v(0.045, 1.428, 0.004), m), m(v(0.140, 1.420, -0.012), m), 0));
            r.add(new Seg(b + ARM0, m(s.arm.point(0, -0.020, 0), m), m(s.arm.point(0, -Sculpt.UPPER_ARM, 0), m), 0));
            r.add(new Seg(b + FORE0, m(s.fore.point(0, 0, 0), m), m(s.fore.point(0, -Sculpt.FOREARM, 0), m), 0));
            for (int f = 0; f < 4; f++) {
                double[] fg = Sculpt.FINGERS[f];
                r.add(new Seg(b + HAND, m(s.hand.point(0, -0.004, 0), m), m(s.hand.point(fg[0], fg[1] + 0.012, fg[2]), m), 0));
                Mat fr = s.hand.times(Sculpt.fingerFrame(f));
                double y1 = -fg[4], y2 = y1 - fg[5], y3 = y2 - fg[6];
                r.add(new Seg(b + FINGER + f * 3, m(fr.point(0, 0, 0), m), m(fr.point(0, y1, 0), m), 0));
                r.add(new Seg(b + FINGER + f * 3 + 1, m(fr.point(0, y1, 0), m), m(fr.point(0, y2, 0), m), 0));
                r.add(new Seg(b + FINGER + f * 3 + 2, m(fr.point(0, y2, 0), m), m(fr.point(0, y3, 0), m), 0));
            }
            for (int k = 0; k < 3; k++)
                r.add(new Seg(b + THUMB + k, m(s.hand.point(Sculpt.THUMB[k][0], Sculpt.THUMB[k][1], Sculpt.THUMB[k][2]), m),
                    m(s.hand.point(Sculpt.THUMB[k + 1][0], Sculpt.THUMB[k + 1][1], Sculpt.THUMB[k + 1][2]), m), 0));
            r.add(new Seg(b + THIGH0, m(s.leg.point(0, -0.045, 0), m), m(s.leg.point(0, -Sculpt.THIGH, 0), m), 0));
            r.add(new Seg(b + SHIN, m(s.shin.point(0, 0, 0), m), m(s.shin.point(0, -Sculpt.SHIN, 0), m), 0));
            r.add(new Seg(b + FOOT, m(s.foot.point(0, -0.004, 0), m), m(s.foot.point(0.008, -0.050, 0.118), m), 0));
            r.add(new Seg(b + FOOT, m(s.foot.point(0, -0.020, 0), m), m(s.foot.point(0, -0.050, -0.035), m), 0));
            r.add(new Seg(b + TOES, m(s.foot.point(-0.022, -0.064, 0.146), m), m(s.foot.point(-0.012, -0.066, 0.185), m), 0));
            r.add(new Seg(b + TOES, m(s.foot.point(0.034, -0.066, 0.134), m), m(s.foot.point(0.044, -0.066, 0.152), m), 0));
            r.add(new Seg(b + TOES, m(s.foot.point(-0.022, -0.064, 0.146), m), m(s.foot.point(0.034, -0.066, 0.134), m), 0));
        }
        return r;
    }

    private static double[] v(double x, double y, double z) { return new double[]{x, y, z}; }

    private static double[] m(double[] p, double m) { return new double[]{p[0] * m, p[1], p[2]}; }

    private static double dist(double[] p, int i, Seg s) {
        double dx = s.b[0] - s.a[0], dy = s.b[1] - s.a[1], dz = s.b[2] - s.a[2];
        double px = p[i * 3] - s.a[0], py = p[i * 3 + 1] - s.a[1], pz = p[i * 3 + 2] - s.a[2];
        double q = Math.max(0, Math.min(1, (px * dx + py * dy + pz * dz) / Math.max(1e-12, dx * dx + dy * dy + dz * dz)));
        px -= q * dx; py -= q * dy; pz -= q * dz;
        return Math.sqrt(px * px + py * py + pz * pz);
    }

    /**
     * Heat spreading over the skin from the nearest bone (as in "Automatic
     * rigging and animation of 3D characters", Baran and Popovic 2007):
     * smooth blends at the joints, and nothing leaks from finger to finger
     * or thigh to thigh, as it has to travel along the surface.
     */
    private float[][] weights() {
        List<Seg> segs = bones();
        double[] p = t.p;
        int[] near = new int[n];
        double[] heat = new double[n];
        double[] area = new double[n];
        for (int i = 0; i < n; i++) {
            double best = 1e9;
            for (Seg g : segs) {
                double d = dist(p, i, g) - g.near;
                if (d < best) { best = d; near[i] = g.bone; }
            }
            heat[i] = 1.0 / Math.pow(Math.max(best, 0.004), 2);
        }
        int[][] nb = new int[n][];
        double[][] cw = new double[n][];
        List<HashMap<Integer, Double>> acc = new ArrayList<>();
        for (int i = 0; i < n; i++) acc.add(new HashMap<>());
        for (int i = 0; i < t.f.length; i += 3) {
            for (int k = 0; k < 3; k++) {
                int a = t.f[i + k], b = t.f[i + (k + 1) % 3], c = t.f[i + (k + 2) % 3];
                double ux = p[a * 3] - p[c * 3], uy = p[a * 3 + 1] - p[c * 3 + 1], uz = p[a * 3 + 2] - p[c * 3 + 2];
                double vx = p[b * 3] - p[c * 3], vy = p[b * 3 + 1] - p[c * 3 + 1], vz = p[b * 3 + 2] - p[c * 3 + 2];
                double cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
                double cr = Math.sqrt(cx * cx + cy * cy + cz * cz);
                double cot = Math.max(0.02, (ux * vx + uy * vy + uz * vz) / Math.max(cr, 1e-12)) / 2;
                acc.get(a).merge(b, cot, Double::sum);
                acc.get(b).merge(a, cot, Double::sum);
                area[a] += cr / 6; // a third of the triangle, met once per corner
            }
        }
        for (int i = 0; i < n; i++) {
            nb[i] = new int[acc.get(i).size()];
            cw[i] = new double[nb[i].length];
            int k = 0;
            for (var e : acc.get(i).entrySet()) { nb[i][k] = e.getKey(); cw[i][k++] = e.getValue(); }
        }
        float[][] out = new float[BONES][n];
        IntStream.range(0, BONES).parallel().forEach(b -> {
            double[] x = new double[n];
            boolean any = false;
            for (int i = 0; i < n; i++) if (near[i] == b) { x[i] = 1; any = true; }
            if (!any) return;
            for (int it = 0; it < 900; it++) for (int i = 0; i < n; i++) {
                double h = area[i] * heat[i];
                double num = near[i] == b ? h : 0, den = h;
                for (int k = 0; k < nb[i].length; k++) { num += cw[i][k] * x[nb[i][k]]; den += cw[i][k]; }
                x[i] = num / den;
            }
            for (int i = 0; i < n; i++) out[b][i] = (float) x[i];
        });
        // The side of the chest under the armpit stays with the ribs when the arm goes up.
        for (int i = 0; i < n; i++) for (int side = 0; side < 2; side++) {
            int b = LEFT + side * SIDE;
            double[] q = s.arm.rigidInverse().point(p[i * 3] * (side == 0 ? 1 : -1), p[i * 3 + 1], p[i * 3 + 2]);
            double k = Math.max(0, Math.min(1, (-q[0] - 0.050) / 0.065));
            k = k * k * (3 - 2 * k) * Math.max(0, Math.min(1, (q[1] + 0.26) / 0.06));
            float off = (float) (out[b + ARM0][i] * k);
            out[b + ARM0][i] -= off;
            out[CHEST][i] += off;
        }
        // And all of it once more evened out.
        IntStream.range(0, BONES).parallel().forEach(b -> {
            for (int r = 0; r < 6; r++) {
                float[] q = new float[n];
                for (int i = 0; i < n; i++) {
                    float sum = out[b][i] * 2;
                    for (int j : nb[i]) sum += out[b][j];
                    q[i] = sum / (nb[i].length + 2);
                }
                out[b] = q;
            }
        });
        // Twisting is spread along the limb: each long bone is two.
        for (int i = 0; i < n; i++) for (int side = 0; side < 2; side++) {
            int b = LEFT + side * SIDE;
            double m = side == 0 ? 1 : -1;
            split(out, i, b + ARM0, b + ARM1, along(s.arm, i, m, Sculpt.UPPER_ARM), 0.10, 0.80);
            split(out, i, b + FORE0, b + FORE1, along(s.fore, i, m, Sculpt.FOREARM), 0.10, 0.95);
            split(out, i, b + THIGH0, b + THIGH1, along(s.leg, i, m, Sculpt.THIGH), 0.10, 0.80);
        }
        return out;
    }

    private double along(Mat frame, int i, double m, double len) {
        return -frame.rigidInverse().point(t.p[i * 3] * m, t.p[i * 3 + 1], t.p[i * 3 + 2])[1] / len;
    }

    private static void split(float[][] w, int i, int a, int b, double at, double from, double to) {
        double q = Math.max(0, Math.min(1, (at - from) / (to - from)));
        q = q * q * (3 - 2 * q);
        float all = w[a][i];
        w[a][i] = (float) (all * (1 - q));
        w[b][i] = (float) (all * q);
    }

    // ----------------------------------------------------------- occlusion

    /** How much of the sky each vertex sees past the body close by (creases are darker). */
    private float[] occlusion(double[] nrm) {
        int rays = 48;
        double[][] dir = new double[rays][3];
        for (int i = 0; i < rays; i++) {
            double z = Math.sqrt((i + 0.5) / rays), a = i * 2.399963;
            double r = Math.sqrt(1 - z * z);
            dir[i] = new double[]{r * Math.cos(a), r * Math.sin(a), z};
        }
        float[] out = new float[n];
        double reach = 0.075;
        IntStream.range(0, n).parallel().forEach(i -> {
            double nx = nrm[i * 3], ny = nrm[i * 3 + 1], nz = nrm[i * 3 + 2];
            double ax = Math.abs(nx) < 0.8 ? 1 : 0, ay = 1 - ax;
            double ux = ay * nz, uy = -ax * nz, uz = ax * ny - ay * nx;
            double l = Math.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= l; uy /= l; uz /= l;
            double vx = ny * uz - nz * uy, vy = nz * ux - nx * uz, vz = nx * uy - ny * ux;
            double open = 0;
            for (double[] d : dir) {
                double dx = d[0] * ux + d[1] * vx + d[2] * nx, dy = d[0] * uy + d[1] * vy + d[2] * ny, dz = d[0] * uz + d[1] * vz + d[2] * nz;
                double q = 0.004;
                double hit = 1;
                while (q < reach) {
                    double e = s.at(t.p[i * 3] + dx * q + nx * 0.0015, t.p[i * 3 + 1] + dy * q + ny * 0.0015, t.p[i * 3 + 2] + dz * q + nz * 0.0015);
                    if (e < 0.0004) { hit = q / reach; break; }
                    q += Math.max(0.0015, e * 0.8);
                }
                open += hit;
            }
            out[i] = (float) (open / rays);
        });
        // A little even, so it shades without speckle.
        int[][] nb = Mesher.neighbours(t);
        float[] a = out;
        for (int r = 0; r < 2; r++) {
            float[] b = new float[n];
            for (int i = 0; i < n; i++) {
                float q = a[i] * 2;
                for (int j : nb[i]) q += a[j];
                b[i] = q / (nb[i].length + 2);
            }
            a = b;
        }
        return a;
    }

    // --------------------------------------------------------- guide lines

    private interface Field { double at(int i); }

    private double sum(int i, int... bones) {
        double q = 0;
        for (int b : bones) q += w[b][i];
        return q;
    }

    private double trunk(int i) { return sum(i, PELVIS, WAIST, CHEST, NECK, HEAD, LEFT + CLAV, LEFT + SIDE + CLAV); }

    private void guides() {
        double[] p = t.p;
        // Down the middle, all the way round.
        contour(0, i -> p[i * 3] - 1e-5, i -> Math.abs(p[i * 3]) < 0.06 && p[i * 3 + 1] > 0.80 ? 1 : 0);
        // Face: the eye line right round the head, the base of the nose, the mouth; and ear to ear over the top.
        Field head = i -> p[i * 3 + 1] > 1.5 && Math.abs(p[i * 3]) < 0.0775 ? 1 : 0;
        contour(1, i -> p[i * 3 + 1] - 1.6370, head);
        contour(1, i -> p[i * 3 + 1] - 1.5905 - 0.02 * p[i * 3 + 2], i -> p[i * 3 + 2] > 0.012 && Math.abs(p[i * 3]) < 0.070 ? 1 : 0);
        contour(1, i -> p[i * 3 + 1] - 1.5675, i -> p[i * 3 + 2] > 0.030 ? 1 : 0);
        contour(1, i -> p[i * 3 + 2] + 0.0060, i -> p[i * 3 + 1] > 1.6605 ? 1 : 0);
        // Trunk: neck, chest, the end of the ribs, waist, hips.
        contour(2, i -> p[i * 3 + 1] - 1.462 + 0.42 * (p[i * 3 + 2] + 0.02), i -> trunk(i) > 0.5 && Math.abs(p[i * 3]) < 0.10 ? 1 : 0);
        Field torso = i -> trunk(i) > 0.5 ? 1 : 0;
        contour(2, i -> p[i * 3 + 1] - 1.286 - 0.10 * p[i * 3 + 2], torso);
        contour(2, i -> p[i * 3 + 1] - 1.185 + 0.10 * p[i * 3 + 2], torso);
        contour(2, i -> p[i * 3 + 1] - 1.095 + 0.06 * p[i * 3 + 2], torso);
        contour(2, i -> p[i * 3 + 1] - 0.975 + 0.05 * p[i * 3 + 2], torso);
        for (int side = 0; side < 2; side++) {
            double m = side == 0 ? 1 : -1;
            int b = LEFT + side * SIDE;
            Mat ai = s.arm.rigidInverse(), hi = s.hand.rigidInverse(), li = s.leg.rigidInverse(), fi = s.foot.times(Mat.rotY(6)).rigidInverse();
            double[][] la = new double[n][], lh = new double[n][], ll = new double[n][], lf = new double[n][];
            for (int i = 0; i < n; i++) {
                la[i] = ai.point(p[i * 3] * m, p[i * 3 + 1], p[i * 3 + 2]);
                lh[i] = hi.point(p[i * 3] * m, p[i * 3 + 1], p[i * 3 + 2]);
                ll[i] = li.point(p[i * 3] * m, p[i * 3 + 1], p[i * 3 + 2]);
                lf[i] = fi.point(p[i * 3] * m, p[i * 3 + 1], p[i * 3 + 2]);
            }
            Field arm = i -> p[i * 3] * m > 0.10 && la[i][1] > -0.60 && Math.hypot(la[i][0], la[i][2]) < 0.13 ? 1 : 0;
            // Where the arm joins: a ring over the shoulder and through the armpit.
            contour(2, i -> la[i][1] + 0.052 - 0.55 * la[i][0], arm);
            contour(2, i -> la[i][1] + 0.170, arm);
            contour(2, i -> la[i][1] + Sculpt.UPPER_ARM, arm);
            contour(2, i -> la[i][1] + Sculpt.UPPER_ARM + 0.115, arm);
            contour(2, i -> la[i][1] + Sculpt.UPPER_ARM + Sculpt.FOREARM - 0.004, arm);
            contour(2, i -> lh[i][1] + 0.088 + 0.10 * Math.abs(lh[i][2]), i -> lh[i][1] < -0.05 && lh[i][1] > -0.13 && lh[i][2] < 0.043 && sum(i, b + THUMB, b + THUMB + 1, b + THUMB + 2) < 0.4 ? 1 : 0);
            Field leg = i -> p[i * 3] * m > 0.0015 && ll[i][1] > -0.86 ? 1 : 0;
            // The groin: up over the hip outside, down into the crotch inside.
            contour(2, i -> ll[i][1] + 0.062 - 0.62 * ll[i][0] + 0.10 * ll[i][2], leg);
            contour(2, i -> ll[i][1] + 0.235, leg);
            contour(2, i -> ll[i][1] + Sculpt.THIGH - 0.006, leg);
            contour(2, i -> ll[i][1] + Sculpt.THIGH + 0.135, leg);
            contour(2, i -> ll[i][1] + Sculpt.THIGH + Sculpt.SHIN - 0.030, leg);
            contour(2, i -> lf[i][2] - 0.118 + 0.25 * lf[i][0], i -> p[i * 3 + 1] < 0.12 && p[i * 3] * m > 0 ? 1 : 0);
        }
    }

    /** Where the field crosses zero, triangle by triangle, in places the region allows. */
    private void contour(int kind, Field g, Field region) {
        HashMap<Long, Integer> at = new HashMap<>();
        double[] v = new double[n];
        boolean[] ok = new boolean[n];
        for (int i = 0; i < n; i++) {
            v[i] = g.at(i);
            if (v[i] == 0) v[i] = 1e-9;
            ok[i] = region.at(i) > 0.5;
        }
        for (int i = 0; i < t.f.length; i += 3) {
            if (!ok[t.f[i]] || !ok[t.f[i + 1]] || !ok[t.f[i + 2]]) continue;
            int[] e = new int[2];
            int c = 0;
            for (int k = 0; k < 3; k++) {
                int a = t.f[i + k], b = t.f[i + (k + 1) % 3];
                if ((v[a] < 0) == (v[b] < 0) || c == 2) continue;
                int lo = Math.min(a, b), hi = Math.max(a, b);
                long key = ((long) lo << 32) | hi;
                Integer q = at.get(key);
                if (q == null) {
                    q = guidePoints.size();
                    guidePoints.add(new double[]{lo, hi, v[lo] / (v[lo] - v[hi])});
                    at.put(key, q);
                }
                e[c++] = q;
            }
            if (c == 2) guideSegs.add(new int[]{e[0], e[1], kind});
        }
    }

    // --------------------------------------------------------------- write

    /**
     * "YFIG", format, counts (vertices, triangles, guide points, guide
     * segments), then: positions (tenths of a millimetre), sky seen, four
     * bones and their shares, triangles, guide points (two vertices and how
     * far between them), guide segments (two points and what kind of line).
     * Packed with gzip.
     */
    void write(File file) throws Exception {
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(file)) {{ def.setLevel(9); }})) {
            o.writeInt(0x59464947);
            o.writeInt(1);
            o.writeInt(n);
            o.writeInt(t.faces());
            o.writeInt(guidePoints.size());
            o.writeInt(guideSegs.size());
            for (int c = 0; c < 3; c++) for (int i = 0; i < n; i++) o.writeShort((int) Math.round(t.p[i * 3 + c] * 10000));
            for (int i = 0; i < n; i++) o.writeByte(Math.round(Math.max(0, Math.min(1, ao[i])) * 255));
            int[][] bi = new int[n][4], bw = new int[n][4];
            for (int i = 0; i < n; i++) {
                double sum = 0;
                double[] best = new double[4];
                for (int b = 0; b < BONES; b++) {
                    double q = w[b][i];
                    for (int k = 0; k < 4; k++) if (q > best[k]) {
                        for (int j = 3; j > k; j--) { best[j] = best[j - 1]; bi[i][j] = bi[i][j - 1]; }
                        best[k] = q;
                        bi[i][k] = b;
                        break;
                    }
                }
                for (double q : best) sum += q;
                int left = 255;
                for (int k = 3; k > 0; k--) { bw[i][k] = (int) Math.round(best[k] / sum * 255); left -= bw[i][k]; }
                bw[i][0] = left;
            }
            for (int k = 0; k < 4; k++) for (int i = 0; i < n; i++) o.writeByte(bi[i][k]);
            for (int k = 0; k < 4; k++) for (int i = 0; i < n; i++) o.writeByte(bw[i][k]);
            for (int q : t.f) o.writeShort(q);
            for (double[] g : guidePoints) { o.writeShort((int) g[0]); o.writeShort((int) g[1]); o.writeByte((int) Math.round(g[2] * 255)); }
            for (int[] g : guideSegs) { o.writeShort(g[0]); o.writeShort(g[1]); o.writeByte(g[2]); }
        }
        System.out.println("guides: " + guideSegs.size() + " pieces; wrote " + file.length() / 1024 + " KB");
    }
}
