import java.awt.image.BufferedImage;
import java.util.Arrays;

/** A plain picture of the mesh, to look at while sculpting. */
final class Preview {
    /** Turned by yaw and pitch degrees round (cx, cy, cz), that many pixels per metre. */
    static void draw(BufferedImage out, int ox, int oy, int w, int h, TriMesh t, double[] nrm, float[] ao, int[] colour,
                     double yaw, double pitch, double cx, double cy, double cz, double scale, boolean wire) {
        int ss = 3, W = w * ss, H = h * ss;
        double[] zb = new double[W * H];
        Arrays.fill(zb, -1e9);
        int[] px = new int[W * H];
        Arrays.fill(px, 0xF4F2EE);
        Mat m = Mat.rotX(pitch).times(Mat.rotY(-yaw));
        int n = t.verts();
        double[] v = new double[n * 3], nn = new double[n * 3];
        for (int i = 0; i < n; i++) {
            double[] q = m.point(t.p[i * 3] - cx, t.p[i * 3 + 1] - cy, t.p[i * 3 + 2] - cz);
            v[i * 3] = W / 2.0 + q[0] * scale * ss;
            v[i * 3 + 1] = H / 2.0 - q[1] * scale * ss;
            v[i * 3 + 2] = q[2];
            double[] r = m.point(nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]);
            System.arraycopy(r, 0, nn, i * 3, 3);
        }
        double[] l1 = {-0.45, 0.62, 0.64}, l2 = {0.75, 0.15, -0.2};
        for (int i = 0; i < t.f.length; i += 3) {
            int a = t.f[i], b = t.f[i + 1], c = t.f[i + 2];
            double xa = v[a * 3], ya = v[a * 3 + 1], xb = v[b * 3], yb = v[b * 3 + 1], xc = v[c * 3], yc = v[c * 3 + 1];
            double area = (xb - xa) * (yc - ya) - (xc - xa) * (yb - ya);
            if (Math.abs(area) < 1e-9) continue;
            int x0 = (int) Math.max(0, Math.floor(Math.min(xa, Math.min(xb, xc)))), x1 = (int) Math.min(W - 1, Math.ceil(Math.max(xa, Math.max(xb, xc))));
            int y0 = (int) Math.max(0, Math.floor(Math.min(ya, Math.min(yb, yc)))), y1 = (int) Math.min(H - 1, Math.ceil(Math.max(ya, Math.max(yb, yc))));
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                double u = ((xb - x) * (yc - y) - (xc - x) * (yb - y)) / area, q = ((xc - x) * (ya - y) - (xa - x) * (yc - y)) / area, r = 1 - u - q;
                if (u < 0 || q < 0 || r < 0) continue;
                double z = u * v[a * 3 + 2] + q * v[b * 3 + 2] + r * v[c * 3 + 2];
                int k = y * W + x;
                if (z <= zb[k]) continue;
                zb[k] = z;
                double nx = u * nn[a * 3] + q * nn[b * 3] + r * nn[c * 3], ny = u * nn[a * 3 + 1] + q * nn[b * 3 + 1] + r * nn[c * 3 + 1], nz = u * nn[a * 3 + 2] + q * nn[b * 3 + 2] + r * nn[c * 3 + 2];
                double ln = Math.sqrt(nx * nx + ny * ny + nz * nz);
                nx /= ln; ny /= ln; nz /= ln;
                double o = ao == null ? 1 : u * ao[a] + q * ao[b] + r * ao[c];
                double li = 0.16 * o * (0.6 + 0.4 * ny) + 0.72 * Math.max(0, nx * l1[0] + ny * l1[1] + nz * l1[2]) * (0.4 + 0.6 * o) + 0.16 * Math.max(0, nx * l2[0] + ny * l2[1] + nz * l2[2]);
                double g = Math.pow(Math.min(1, li), 1 / 2.2);
                int col = colour == null ? 0xE6D3C2 : colour[a];
                if (wire && Math.min(u, Math.min(q, r)) < 0.06) g *= 0.6;
                px[k] = ((int) (((col >> 16) & 255) * g) << 16) | ((int) (((col >> 8) & 255) * g) << 8) | (int) ((col & 255) * g);
            }
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int r = 0, g = 0, b = 0;
            for (int j = 0; j < ss; j++) for (int i = 0; i < ss; i++) {
                int c = px[(y * ss + j) * W + x * ss + i];
                r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255;
            }
            int q = ss * ss;
            out.setRGB(ox + x, oy + y, (r / q << 16) | (g / q << 8) | (b / q));
        }
    }
}
