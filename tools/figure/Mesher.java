import java.util.Arrays;
import java.util.HashMap;
import java.util.PriorityQueue;
import java.util.stream.IntStream;

/** A triangle mesh: x y z per vertex, three indices per triangle. */
final class TriMesh {
    double[] p;
    int[] f;

    TriMesh(double[] p, int[] f) {
        this.p = p;
        this.f = f;
    }

    int verts() { return p.length / 3; }

    int faces() { return f.length / 3; }
}

/** Turns the sculpted distance field into one even, closed triangle mesh. */
final class Mesher {
    private final Sculpt s;

    Mesher(Sculpt s) { this.s = s; }

    void grad(double x, double y, double z, double[] g) {
        double e = 4e-4;
        g[0] = s.at(x + e, y, z) - s.at(x - e, y, z);
        g[1] = s.at(x, y + e, z) - s.at(x, y - e, z);
        g[2] = s.at(x, y, z + e) - s.at(x, y, z - e);
        double l = Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
        g[3] = l / (2 * e);
        if (l > 1e-12) { g[0] /= l; g[1] /= l; g[2] /= l; }
    }

    /** Moves every vertex onto the surface. */
    void project(double[] p, int steps) {
        IntStream.range(0, p.length / 3).parallel().forEach(i -> {
            double[] g = new double[4];
            for (int k = 0; k < steps; k++) {
                double d = s.at(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]);
                if (Math.abs(d) < 2e-6) break;
                grad(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], g);
                double m = Math.max(-0.004, Math.min(0.004, d / Math.max(0.3, g[3])));
                for (int c = 0; c < 3; c++) p[i * 3 + c] -= g[c] * m;
            }
        });
    }

    /** Surface nets on a grid of h metres. */
    TriMesh extract(double h) {
        double x0 = -0.80, y0 = -0.02, z0 = -0.20;
        int nx = (int) (1.60 / h) + 2, ny = (int) (1.80 / h) + 2, nz = (int) (0.42 / h) + 2;
        float[] d = new float[nx * ny * nz];
        int b = 8;
        int bx = (nx + b - 1) / b, by = (ny + b - 1) / b, bz = (nz + b - 1) / b;
        IntStream.range(0, bx * by * bz).parallel().forEach(bi -> {
            int ix = bi % bx, iy = (bi / bx) % by, iz = bi / (bx * by);
            double half = b * h / 2;
            double c = s.at(x0 + (ix * b) * h + half, y0 + (iy * b) * h + half, z0 + (iz * b) * h + half);
            boolean skip = Math.abs(c) > half * 1.75 * 2.2;
            for (int k = iz * b; k < Math.min(nz, iz * b + b); k++)
                for (int j = iy * b; j < Math.min(ny, iy * b + b); j++)
                    for (int i = ix * b; i < Math.min(nx, ix * b + b); i++)
                        d[(k * ny + j) * nx + i] = (float) (skip ? c : s.at(x0 + i * h, y0 + j * h, z0 + k * h));
        });
        int[] id = new int[d.length];
        Arrays.fill(id, -1);
        double[] p = new double[3 << 20];
        int n = 0;
        int[] off = {0, 1, nx, nx + 1, nx * ny, nx * ny + 1, nx * ny + nx, nx * ny + nx + 1};
        for (int k = 0; k < nz - 1; k++) for (int j = 0; j < ny - 1; j++) for (int i = 0; i < nx - 1; i++) {
            int c = (k * ny + j) * nx + i;
            int mask = 0;
            for (int q = 0; q < 8; q++) if (d[c + off[q]] < 0) mask |= 1 << q;
            if (mask == 0 || mask == 255) continue;
            double sx = 0, sy = 0, sz = 0;
            int cnt = 0;
            for (int a = 0; a < 8; a++) for (int ax = 1; ax < 8; ax <<= 1) {
                int e = a | ax;
                if (e == a) continue;
                double da = d[c + off[a]], de = d[c + off[e]];
                if ((da < 0) == (de < 0)) continue;
                double t = da / (da - de);
                sx += (a & 1) + (ax == 1 ? t : 0);
                sy += ((a >> 1) & 1) + (ax == 2 ? t : 0);
                sz += ((a >> 2) & 1) + (ax == 4 ? t : 0);
                cnt++;
            }
            id[c] = n;
            if (n * 3 + 3 > p.length) p = Arrays.copyOf(p, p.length * 2);
            p[n * 3] = x0 + (i + sx / cnt) * h;
            p[n * 3 + 1] = y0 + (j + sy / cnt) * h;
            p[n * 3 + 2] = z0 + (k + sz / cnt) * h;
            n++;
        }
        int[] f = new int[n * 8];
        int m = 0;
        int[] step = {1, nx, nx * ny};
        for (int k = 1; k < nz - 1; k++) for (int j = 1; j < ny - 1; j++) for (int i = 1; i < nx - 1; i++) {
            int c = (k * ny + j) * nx + i;
            for (int a = 0; a < 3; a++) {
                boolean in = d[c] < 0, out = d[c + step[a]] < 0;
                if (in == out) continue;
                int u = step[(a + 1) % 3], v = step[(a + 2) % 3];
                int q0 = id[c], q1 = id[c - u], q2 = id[c - u - v], q3 = id[c - v];
                if (q0 < 0 || q1 < 0 || q2 < 0 || q3 < 0) continue;
                if (m + 6 > f.length) f = Arrays.copyOf(f, f.length * 2);
                if (in) { f[m++] = q0; f[m++] = q1; f[m++] = q2; f[m++] = q0; f[m++] = q2; f[m++] = q3; }
                else { f[m++] = q0; f[m++] = q2; f[m++] = q1; f[m++] = q0; f[m++] = q3; f[m++] = q2; }
            }
        }
        return biggest(new TriMesh(Arrays.copyOf(p, n * 3), Arrays.copyOf(f, m)));
    }

    /** Only the largest connected piece. */
    static TriMesh biggest(TriMesh t) {
        int n = t.verts();
        int[] root = new int[n];
        for (int i = 0; i < n; i++) root[i] = i;
        for (int i = 0; i < t.f.length; i += 3) {
            join(root, t.f[i], t.f[i + 1]);
            join(root, t.f[i], t.f[i + 2]);
        }
        int[] size = new int[n];
        for (int i = 0; i < n; i++) size[find(root, i)]++;
        int best = 0, pieces = 0;
        for (int i = 0; i < n; i++) { if (size[i] > 0) pieces++; if (size[i] > size[best]) best = i; }
        if (pieces > 1) System.out.println("pieces: " + pieces + " (kept " + size[best] + " of " + n + " vertices)");
        boolean[] keep = new boolean[t.f.length / 3];
        for (int i = 0; i < keep.length; i++) keep[i] = find(root, t.f[i * 3]) == best;
        return compact(t.p, t.f, keep);
    }

    private static int find(int[] r, int i) { while (r[i] != i) { r[i] = r[r[i]]; i = r[i]; } return i; }

    private static void join(int[] r, int a, int b) { r[find(r, a)] = find(r, b); }

    static TriMesh compact(double[] p, int[] f, boolean[] keep) {
        int[] map = new int[p.length / 3];
        Arrays.fill(map, -1);
        double[] q = new double[p.length];
        int[] g = new int[f.length];
        int n = 0, m = 0;
        for (int t = 0; t < keep.length; t++) {
            if (!keep[t]) continue;
            for (int c = 0; c < 3; c++) {
                int v = f[t * 3 + c];
                if (map[v] < 0) {
                    map[v] = n;
                    System.arraycopy(p, v * 3, q, n * 3, 3);
                    n++;
                }
                g[m++] = map[v];
            }
        }
        return new TriMesh(Arrays.copyOf(q, n * 3), Arrays.copyOf(g, m));
    }

    // ------------------------------------------------------ fewer triangles

    /** How long edges may be at a point: short where detail is. */
    static double sizeAt(double x, double y, double z) {
        x = Math.abs(x);
        double big = 0.0165;
        double face = y > 1.50 ? (z > 0.03 || x > 0.066 ? 0.0056 : 0.0105) : big;
        double hand = x > 0.64 || (x > 0.60 && z > 0.035) ? 0.0048 : x > 0.54 ? 0.0075 : big;
        double foot = y < 0.11 ? (z > 0.11 ? 0.0060 : 0.0100) : big;
        double joint = Math.min(Math.min(face, hand), foot);
        // Where the body bends it needs more to fold with.
        double knee = Math.abs(y - 0.49) < 0.09 ? 0.0125 : big;
        double arm = x > 0.17 && y < 1.36 ? 0.0115 : big;
        return Math.min(joint, Math.min(knee, arm));
    }

    private record Edge(double cost, int a, int b, int va, int vb, double x, double y, double z) implements Comparable<Edge> {
        @Override public int compareTo(Edge o) { return Double.compare(cost, o.cost); }
    }

    /** Quadric edge collapse down to the wanted number of vertices. */
    TriMesh simplify(TriMesh t, int target) {
        int n = t.verts();
        double[] p = t.p.clone();
        int[] f = t.f.clone();
        int nf = f.length / 3;
        double[][] q = new double[n][10];
        int[][] vf = new int[n][];
        int[] cnt = new int[n];
        for (int v : f) cnt[v]++;
        for (int i = 0; i < n; i++) vf[i] = new int[cnt[i]];
        Arrays.fill(cnt, 0);
        for (int i = 0; i < nf; i++) for (int c = 0; c < 3; c++) { int v = f[i * 3 + c]; vf[v][cnt[v]++] = i; }
        double[] nn = new double[4];
        for (int i = 0; i < nf; i++) {
            plane(p, f, i, nn);
            double w = nn[3];
            double d = -(nn[0] * p[f[i * 3] * 3] + nn[1] * p[f[i * 3] * 3 + 1] + nn[2] * p[f[i * 3] * 3 + 2]);
            double[] e = {nn[0] * nn[0] * w, nn[0] * nn[1] * w, nn[0] * nn[2] * w, nn[0] * d * w, nn[1] * nn[1] * w, nn[1] * nn[2] * w, nn[1] * d * w, nn[2] * nn[2] * w, nn[2] * d * w, d * d * w};
            for (int c = 0; c < 3; c++) for (int k = 0; k < 10; k++) q[f[i * 3 + c]][k] += e[k];
        }
        boolean[] dead = new boolean[nf];
        int[] ver = new int[n];
        boolean[] gone = new boolean[n];
        PriorityQueue<Edge> heap = new PriorityQueue<>();
        for (int i = 0; i < nf; i++) for (int c = 0; c < 3; c++) {
            int a = f[i * 3 + c], b = f[i * 3 + (c + 1) % 3];
            if (a < b) heap.add(cost(p, q, ver, a, b));
        }
        int left = n;
        while (left > target && !heap.isEmpty()) {
            Edge e = heap.poll();
            int a = e.a, b = e.b;
            if (gone[a] || gone[b] || ver[a] != e.va || ver[b] != e.vb) continue;
            // Only edges whose ends share exactly two neighbours keep the surface whole.
            int shared = 0;
            int[] na = ring(f, vf[a], dead, a), nb = ring(f, vf[b], dead, b);
            for (int u : na) for (int v : nb) if (u == v) shared++;
            if (shared != 2 || flips(p, f, vf[a], dead, a, b, e) || flips(p, f, vf[b], dead, b, a, e)) continue;
            p[a * 3] = e.x; p[a * 3 + 1] = e.y; p[a * 3 + 2] = e.z;
            for (int k = 0; k < 10; k++) q[a][k] += q[b][k];
            int[] all = new int[vf[a].length + vf[b].length];
            int m = 0;
            for (int i : vf[a]) if (!dead[i]) {
                if (f[i * 3] == b || f[i * 3 + 1] == b || f[i * 3 + 2] == b) dead[i] = true;
                else all[m++] = i;
            }
            for (int i : vf[b]) if (!dead[i]) {
                for (int c = 0; c < 3; c++) if (f[i * 3 + c] == b) f[i * 3 + c] = a;
                all[m++] = i;
            }
            vf[a] = Arrays.copyOf(all, m);
            gone[b] = true;
            ver[a]++;
            left--;
            for (int u : ring(f, vf[a], dead, a)) heap.add(cost(p, q, ver, Math.min(a, u), Math.max(a, u)));
        }
        boolean[] keep = new boolean[nf];
        for (int i = 0; i < nf; i++) keep[i] = !dead[i];
        return compact(p, f, keep);
    }

    private static int[] ring(int[] f, int[] faces, boolean[] dead, int v) {
        int[] r = new int[faces.length * 2];
        int m = 0;
        for (int i : faces) {
            if (dead[i]) continue;
            for (int c = 0; c < 3; c++) {
                int u = f[i * 3 + c];
                if (u == v) continue;
                boolean had = false;
                for (int k = 0; k < m; k++) if (r[k] == u) { had = true; break; }
                if (!had) r[m++] = u;
            }
        }
        return Arrays.copyOf(r, m);
    }

    private static void plane(double[] p, int[] f, int i, double[] n) {
        int a = f[i * 3] * 3, b = f[i * 3 + 1] * 3, c = f[i * 3 + 2] * 3;
        double ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
        double vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
        n[0] = uy * vz - uz * vy; n[1] = uz * vx - ux * vz; n[2] = ux * vy - uy * vx;
        double l = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        n[3] = l / 2;
        if (l > 1e-18) { n[0] /= l; n[1] /= l; n[2] /= l; }
    }

    private static boolean flips(double[] p, int[] f, int[] faces, boolean[] dead, int v, int other, Edge e) {
        for (int i : faces) {
            if (dead[i]) continue;
            int a = f[i * 3], b = f[i * 3 + 1], c = f[i * 3 + 2];
            if (a == other || b == other || c == other) continue;
            int u = a == v ? b : b == v ? c : a, w = a == v ? c : b == v ? a : b;
            double ux = p[u * 3], uy = p[u * 3 + 1], uz = p[u * 3 + 2], wx = p[w * 3] - ux, wy = p[w * 3 + 1] - uy, wz = p[w * 3 + 2] - uz;
            double ox = p[v * 3] - ux, oy = p[v * 3 + 1] - uy, oz = p[v * 3 + 2] - uz;
            double nx = e.x - ux, ny = e.y - uy, nz = e.z - uz;
            double ax = wy * oz - wz * oy, ay = wz * ox - wx * oz, az = wx * oy - wy * ox;
            double bx = wy * nz - wz * ny, by = wz * nx - wx * nz, bz = wx * ny - wy * nx;
            double la = Math.sqrt(ax * ax + ay * ay + az * az), lb = Math.sqrt(bx * bx + by * by + bz * bz);
            if (lb < 1e-12 || ax * bx + ay * by + az * bz < 0.35 * la * lb) return true;
            // No slivers.
            double ll = Math.max(wx * wx + wy * wy + wz * wz, nx * nx + ny * ny + nz * nz);
            if (lb < 0.22 * ll) return true;
        }
        return false;
    }

    private static Edge cost(double[] p, double[][] q, int[] ver, int a, int b) {
        double mx = (p[a * 3] + p[b * 3]) / 2, my = (p[a * 3 + 1] + p[b * 3 + 1]) / 2, mz = (p[a * 3 + 2] + p[b * 3 + 2]) / 2;
        double dx = p[a * 3] - p[b * 3], dy = p[a * 3 + 1] - p[b * 3 + 1], dz = p[a * 3 + 2] - p[b * 3 + 2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double e = err(q[a], mx, my, mz) + err(q[b], mx, my, mz);
        double r = len / sizeAt(mx, my, mz);
        // Mostly an even mesh of the wanted size; flat places give way first.
        double c = r * r * (1 + Math.max(0, r - 1) * 6) + Math.sqrt(Math.max(0, e)) * 900;
        return new Edge(c, a, b, ver[a], ver[b], mx, my, mz);
    }

    private static double err(double[] q, double x, double y, double z) {
        return q[0] * x * x + 2 * q[1] * x * y + 2 * q[2] * x * z + 2 * q[3] * x + q[4] * y * y + 2 * q[5] * y * z + 2 * q[6] * y + q[7] * z * z + 2 * q[8] * z + q[9];
    }

    // ----------------------------------------------------------- tidying

    static int[][] neighbours(TriMesh t) {
        int n = t.verts();
        int[][] r = new int[n][8];
        int[] c = new int[n];
        for (int i = 0; i < t.f.length; i += 3) for (int k = 0; k < 3; k++) {
            int a = t.f[i + k], b = t.f[i + (k + 1) % 3];
            if (c[a] == r[a].length) r[a] = Arrays.copyOf(r[a], c[a] * 2);
            r[a][c[a]++] = b;
        }
        for (int i = 0; i < n; i++) r[i] = Arrays.copyOf(r[i], c[i]);
        return r;
    }

    /** Swaps edges that make better shaped triangles the other way. */
    static int flipEdges(TriMesh t) {
        HashMap<Long, Integer> half = new HashMap<>();
        int[] f = t.f;
        double[] p = t.p;
        for (int i = 0; i < f.length; i++) half.put(key(f[i], f[i % 3 == 2 ? i - 2 : i + 1]), i);
        int flips = 0;
        for (int i = 0; i < f.length; i++) {
            int i1 = i % 3 == 2 ? i - 2 : i + 1, i2 = i % 3 == 0 ? i + 2 : i - 1;
            int a = f[i], b = f[i1], c = f[i2];
            Integer o = half.get(key(b, a));
            if (o == null || half.getOrDefault(key(a, b), -1) != i) continue;
            int o1 = o % 3 == 2 ? o - 2 : o + 1, o2 = o % 3 == 0 ? o + 2 : o - 1;
            if (f[o] != b || f[o1] != a) continue;
            int d = f[o2];
            if (c == d || half.containsKey(key(c, d)) || half.containsKey(key(d, c))) continue;
            // Delaunay: flip when the angles facing the edge add to more than a half turn.
            if (angle(p, c, a, b) + angle(p, d, a, b) <= Math.PI + 0.02) continue;
            double[] n1 = new double[4], n2 = new double[4];
            int[] tmp = {c, d, b, c, a, d};
            plane(p, tmp, 0, n1);
            plane(p, tmp, 1, n2);
            if (n1[0] * n2[0] + n1[1] * n2[1] + n1[2] * n2[2] < 0.5) continue;
            // a b c + b a d  ->  c a d + d b c
            half.remove(key(a, b)); half.remove(key(b, a));
            int ti = i / 3 * 3, to = o / 3 * 3;
            f[ti] = c; f[ti + 1] = a; f[ti + 2] = d;
            f[to] = d; f[to + 1] = b; f[to + 2] = c;
            for (int k = 0; k < 3; k++) {
                half.put(key(f[ti + k], f[ti + (k + 1) % 3]), ti + k);
                half.put(key(f[to + k], f[to + (k + 1) % 3]), to + k);
            }
            flips++;
        }
        return flips;
    }

    private static long key(int a, int b) { return ((long) a << 32) | b; }

    private static double angle(double[] p, int at, int a, int b) {
        double ux = p[a * 3] - p[at * 3], uy = p[a * 3 + 1] - p[at * 3 + 1], uz = p[a * 3 + 2] - p[at * 3 + 2];
        double vx = p[b * 3] - p[at * 3], vy = p[b * 3 + 1] - p[at * 3 + 1], vz = p[b * 3 + 2] - p[at * 3 + 2];
        double d = ux * vx + uy * vy + uz * vz;
        double l = Math.sqrt((ux * ux + uy * uy + uz * uz) * (vx * vx + vy * vy + vz * vz));
        return Math.acos(Math.max(-1, Math.min(1, d / Math.max(l, 1e-18))));
    }

    /** Evens the vertices out along the surface, then puts them back on it. */
    void relax(TriMesh t, int rounds) {
        for (int r = 0; r < rounds; r++) {
            int flips = flipEdges(t);
            int[][] nb = neighbours(t);
            double[] p = t.p, q = p.clone();
            IntStream.range(0, t.verts()).parallel().forEach(i -> {
                double cx = 0, cy = 0, cz = 0;
                for (int j : nb[i]) { cx += p[j * 3]; cy += p[j * 3 + 1]; cz += p[j * 3 + 2]; }
                int c = nb[i].length;
                if (c == 0) return;
                double[] g = new double[4];
                grad(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], g);
                double dx = cx / c - p[i * 3], dy = cy / c - p[i * 3 + 1], dz = cz / c - p[i * 3 + 2];
                double dn = dx * g[0] + dy * g[1] + dz * g[2];
                q[i * 3] += 0.5 * (dx - dn * g[0]);
                q[i * 3 + 1] += 0.5 * (dy - dn * g[1]);
                q[i * 3 + 2] += 0.5 * (dz - dn * g[2]);
            });
            t.p = q;
            project(t.p, 4);
            if (r == rounds - 1) System.out.println("last round: " + flips + " edges swapped");
        }
    }
}
