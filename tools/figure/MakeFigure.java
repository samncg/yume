import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Builds the posable figure's two bodies for the app. From this folder:
 *
 *   javac -d out *.java
 *   java -Xmx3g -cp out MakeFigure ../../app/src/main/resources/yume [preview folder]
 *
 * -Donly=female makes just that one.
 */
public final class MakeFigure {
    public static void main(String[] a) throws Exception {
        for (boolean female : new boolean[]{false, true}) {
            String name = female ? "female" : "male";
            if (!System.getProperty("only", name).equals(name)) continue;
            make(female, new File(a[0], "figure_" + name + ".bin"), a.length > 1 ? new File(a[1], name) : null);
        }
    }

    private static void make(boolean female, File to, File dir) throws Exception {
        long t0 = System.currentTimeMillis();
        Sculpt s = new Sculpt(female);
        Mesher m = new Mesher(s);
        TriMesh t = m.extract(Double.parseDouble(System.getProperty("grid", "0.003")));
        System.out.println("extracted " + t.verts() + " vertices, " + (System.currentTimeMillis() - t0) + " ms");
        t = m.simplify(t, Integer.getInteger("verts", 16500));
        m.relax(t, 12);
        System.out.println("figure: " + t.verts() + " vertices, " + t.faces() + " triangles, " + (System.currentTimeMillis() - t0) + " ms");
        double[] n = new double[t.p.length];
        double[] g = new double[4];
        for (int i = 0; i < t.verts(); i++) {
            m.grad(t.p[i * 3], t.p[i * 3 + 1], t.p[i * 3 + 2], g);
            System.arraycopy(g, 0, n, i * 3, 3);
        }
        Rig rig = new Rig(t, s, n);
        rig.write(to);
        System.out.println("done, " + (System.currentTimeMillis() - t0) + " ms");
        if (dir != null) {
            dir.mkdirs();
            boolean wire = Boolean.getBoolean("wire");
            BufferedImage im = new BufferedImage(1800, 900, BufferedImage.TYPE_INT_RGB);
            double[] yaw = {0, 45, 90, 180};
            for (int i = 0; i < 4; i++) Preview.draw(im, i * 450, 0, 450, 900, t, n, rig.ao, null, yaw[i], 0, 0, 0.88, 0, 480, wire);
            javax.imageio.ImageIO.write(im, "png", new File(dir, "body.png"));
            BufferedImage d = new BufferedImage(1800, 1200, BufferedImage.TYPE_INT_RGB);
            double[][] v = {
                {0, 0, 0, 1.60, 0, 2000}, {40, 0, 0, 1.60, 0, 2000}, {90, 0, 0, 1.60, 0, 2000}, {180, 0, 0, 1.50, 0, 1500},
                {60, 10, 0.66, 0.92, 0, 2200}, {-70, 0, 0.66, 0.92, 0, 2200}, {30, 25, 0.21, 0.06, 0.05, 1500}, {-90, 5, 0.21, 0.06, 0.05, 1500}};
            for (int i = 0; i < 8; i++)
                Preview.draw(d, (i % 4) * 450, (i / 4) * 600, 450, 600, t, n, rig.ao, null, v[i][0], v[i][1], v[i][2], v[i][3], v[i][4], v[i][5], wire);
            javax.imageio.ImageIO.write(d, "png", new File(dir, "detail.png"));
            // Bones, each in its own colour, blended by weight; and where the guide lines run.
            int[] col = new int[t.verts()];
            for (int i = 0; i < col.length; i++) {
                double r = 0, gg = 0, b = 0;
                for (int q = 0; q < Rig.BONES; q++) {
                    int c = java.awt.Color.HSBtoRGB(q * 0.381966f, 0.75f, 1f);
                    r += rig.w[q][i] * ((c >> 16) & 255); gg += rig.w[q][i] * ((c >> 8) & 255); b += rig.w[q][i] * (c & 255);
                }
                col[i] = ((int) Math.min(255, r) << 16) | ((int) Math.min(255, gg) << 8) | (int) Math.min(255, b);
            }
            BufferedImage wi = new BufferedImage(1800, 900, BufferedImage.TYPE_INT_RGB);
            Preview.draw(wi, 0, 0, 700, 900, t, n, null, col, 0, 0, 0, 0.88, 0, 480, false);
            Preview.draw(wi, 700, 0, 400, 900, t, n, null, col, 180, 0, 0, 0.88, 0, 480, false);
            Preview.draw(wi, 1100, 0, 700, 900, t, n, null, col, -70, 0, 0.66, 0.92, 0, 3000, true);
            javax.imageio.ImageIO.write(wi, "png", new File(dir, "bones.png"));
        }
    }
}
