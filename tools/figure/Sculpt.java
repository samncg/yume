/**
 * The figure, sculpted: 1.75 m tall, about 7.7 heads, arms held out from the
 * sides and legs a little apart (so armpits and crotch have room). It faces
 * +z with its left at +x. Only the left half is described; the rest is its
 * mirror.
 *
 * There are two bodies, male and female, on the same skeleton but for how far
 * apart the shoulders and the hips are.
 *
 * Joint places are here too: the same numbers the app's skeleton uses, with
 * limbs given in their own straight-down space.
 */
final class Sculpt {
    // ---- joints (see the app's Joint and FigureRig)
    static final double ARM_OUT = 48, LEG_OUT = 9;
    static final double[] PELVIS = {0, 0.96, 0};
    static final double[] WAIST = {0, 1.04, -0.012};
    static final double[] CHEST = {0, 1.17, -0.016};
    static final double[] NECK = {0, 1.468, -0.028};
    static final double[] HEAD = {0, 1.575, -0.006};
    static final double[] CLAVICLE = {0.022, 1.425, 0.012};
    static final double UPPER_ARM = 0.295, FOREARM = 0.255, THIGH = 0.432, SHIN = 0.408;
    static final double ANKLE = 0.078; // above the sole

    /** Fingers in the hand's space (palm towards -x, thumb towards +z): base y, z, spread, three lengths, radii. */
    static final double[][] FINGERS = {
        // x, y, z, spread(deg about x), l1, l2, l3, r0, r1, r2, r3
        {0.001, -0.0915, 0.0305, 4.5, 0.042, 0.0245, 0.0185, 0.0098, 0.0088, 0.0078, 0.0066},
        {0.002, -0.0960, 0.0095, 1.0, 0.046, 0.0280, 0.0195, 0.0100, 0.0090, 0.0079, 0.0067},
        {0.001, -0.0925, -0.0110, -2.5, 0.0425, 0.0265, 0.0190, 0.0095, 0.0085, 0.0075, 0.0064},
        {-0.001, -0.0835, -0.0300, -7.0, 0.0335, 0.0195, 0.0170, 0.0084, 0.0075, 0.0067, 0.0058},
    };
    /** The thumb's joints in the hand's space. */
    static final double[][] THUMB = {
        {-0.006, -0.020, 0.022}, {-0.0185, -0.0565, 0.0475}, {-0.0235, -0.0850, 0.0635}, {-0.0255, -0.1075, 0.0725}
    };
    static final double[] THUMB_R = {0.0140, 0.0112, 0.0102, 0.0080};

    final boolean female;
    final double[] SHOULDER, HIP;
    final Mat arm, leg, fore, hand, shin, foot;
    private final Sdf body;

    /** Takes a muscle down for the female body: it shows less there. */
    private double f(double male, double female) { return this.female ? female : male; }

    private double[][] thinner(double[][] rows, double k) {
        if (female) for (double[] r : rows) for (int i = 3; i < 7; i++) r[i] *= k;
        return rows;
    }

    static Mat fingerFrame(int f) {
        double[] a = FINGERS[f];
        return Mat.translate(a[0], a[1], a[2]).times(Mat.rotX(-a[3]));
    }

    /** Distance to the figure's surface. */
    double at(double x, double y, double z) {
        return body.at(Math.abs(x), y, z);
    }

    Sculpt(boolean female) {
        this.female = female;
        SHOULDER = new double[]{f(0.176, 0.154), 1.392, -0.012};
        HIP = new double[]{f(0.088, 0.090), 0.918, 0};
        arm = Mat.translate(SHOULDER[0], SHOULDER[1], SHOULDER[2]).times(Mat.rotZ(ARM_OUT));
        leg = Mat.translate(HIP[0], HIP[1], HIP[2]).times(Mat.rotZ(LEG_OUT));
        fore = arm.times(Mat.translate(0, -UPPER_ARM, 0));
        hand = fore.times(Mat.translate(0, -FOREARM, 0));
        shin = leg.times(Mat.translate(0, -THIGH, 0));
        foot = shin.times(Mat.translate(0, -SHIN, 0));
        Sdf.Build b = new Sdf.Build();
        b.add(female ? femaleTrunk() : trunk(), 0);
        b.add(new Sdf.Placed(legs(), leg), 0.034);
        b.add(new Sdf.Placed(armShape(), arm), 0.034);
        b.add(female ? femaleHead() : head(), 0.018);
        // Between the legs and under the arm: kept open.
        body = b;
    }

    // ---------------------------------------------------------------- trunk

    private Sdf trunk() {
        Sdf.Build t = new Sdf.Build();
        // y, cx, cz, +x, -x, front, back, squareness
        t.add(Sdf.loftY(new double[][]{
            {0.835, 0, -0.005, 0.030, 0.030, 0.040, 0.045, 2.0},
            {0.860, 0, -0.005, 0.085, 0.085, 0.070, 0.070, 2.1},
            {0.900, 0, -0.005, 0.140, 0.140, 0.090, 0.092, 2.2},
            {0.950, 0, -0.005, 0.161, 0.161, 0.098, 0.098, 2.3},
            {1.000, 0, -0.005, 0.156, 0.156, 0.099, 0.088, 2.3},
            {1.050, 0, -0.005, 0.143, 0.143, 0.097, 0.075, 2.3},
            {1.105, 0, -0.005, 0.133, 0.133, 0.095, 0.071, 2.3},
            {1.160, 0, -0.005, 0.138, 0.138, 0.102, 0.080, 2.3},
            {1.220, 0, -0.005, 0.150, 0.150, 0.112, 0.093, 2.3},
            {1.280, 0, -0.005, 0.159, 0.159, 0.114, 0.103, 2.3},
            {1.340, 0, -0.005, 0.158, 0.158, 0.101, 0.107, 2.3},
            {1.390, 0, -0.008, 0.143, 0.143, 0.077, 0.100, 2.2},
            {1.430, 0, -0.015, 0.110, 0.110, 0.051, 0.082, 2.1},
            {1.465, 0, -0.022, 0.066, 0.066, 0.046, 0.058, 2.0},
            {1.500, 0, -0.024, 0.056, 0.056, 0.048, 0.052, 2.0},
        }), 0);
        // Neck: leaning forwards into the skull.
        t.add(Sdf.cone(0, 1.440, -0.026, 0.0530, 0, 1.590, -0.006, 0.0500), 0.03);
        // Trapezius, from the neck out to the shoulder, and down the back.
        t.add(Sdf.cone(0.026, 1.505, -0.036, 0.0200, 0.140, 1.420, -0.030, 0.0230), 0.045);
        t.add(Sdf.ellipsoid(0.045, 1.365, -0.085, 0.072, 0.110, 0.030, 8, 0, 12).both(0.03), 0.045);
        // Shoulder blades.
        t.add(Sdf.ellipsoid(0.090, 1.320, -0.088, 0.044, 0.070, 0.022, 6, 18, 10), 0.035);
        // Latissimus: the taper from the armpit to the waist.
        t.add(Sdf.cone(0.126, 1.315, -0.045, 0.048, 0.100, 1.130, -0.030, 0.034), 0.05);
        // Chest muscles, out towards the arm.
        t.add(Sdf.ellipsoid(0.074, 1.312, 0.070, 0.076, 0.052, 0.039, -14, 20, 12).both(0.012), 0.024);
        t.add(Sdf.cone(0.105, 1.335, 0.058, 0.032, 0.165, 1.375, 0.018, 0.026), 0.04);
        // The edge of the ribs below them.
        t.cut(Sdf.cone(0.014, 1.222, 0.1225, 0.003, 0.096, 1.128, 0.0895, 0.004).both(0.01), 0.030);
        // Abdomen: the centre line, and the sides of the belly muscle.
        t.cut(Sdf.cone(0, 1.225, 0.1210, 0.003, 0, 1.075, 0.1065, 0.003), 0.026);
        t.cut(Sdf.cone(0.072, 1.140, 0.107, 0.002, 0.062, 1.000, 0.104, 0.002), 0.028);
        t.cut(Sdf.ellipsoid(0, 1.052, 0.0975, 0.0045, 0.0070, 0.009), 0.008);
        // Lower belly, the hip bone, and the groin fold from it down.
        t.add(Sdf.ellipsoid(0, 0.985, 0.042, 0.090, 0.070, 0.052), 0.05);
        t.add(Sdf.ellipsoid(0.112, 1.000, 0.030, 0.030, 0.034, 0.040, 0, 30, 24), 0.05);
        t.cut(Sdf.cone(0.118, 0.965, 0.100, 0.003, 0.036, 0.868, 0.088, 0.003), 0.030);
        t.add(Sdf.ellipsoid(0, 0.885, 0.028, 0.055, 0.060, 0.050), 0.045);
        t.add(Sdf.ellipsoid(0, 0.862, -0.020, 0.050, 0.036, 0.070), 0.040);
        // Seat.
        t.add(Sdf.ellipsoid(0.076, 0.918, -0.064, 0.080, 0.084, 0.070, 0, 0, 14).both(0.010), 0.034);
        // The furrow of the spine, with the long muscles beside it.
        t.add(Sdf.cone(0.032, 1.260, -0.083, 0.024, 0.034, 1.010, -0.064, 0.024).both(0.016), 0.034);
        t.cut(Sdf.cone(0, 1.400, -0.1400, 0.0160, 0, 1.120, -0.1080, 0.0180), 0.034);
        t.cut(Sdf.cone(0, 1.120, -0.1080, 0.0180, 0, 0.980, -0.1200, 0.0100), 0.034);
        // Under the collar bone, where arm and chest meet.
        t.add(Sdf.ellipsoid(0.105, 1.400, 0.006, 0.060, 0.036, 0.034), 0.045);
        // Collar bones and the notch between them.
        t.add(Sdf.cone(0.020, 1.424, 0.0310, 0.0075, 0.085, 1.4360, 0.0170, 0.0070), 0.022);
        t.add(Sdf.cone(0.085, 1.436, 0.0170, 0.0070, 0.158, 1.4370, -0.012, 0.0090), 0.022);
        t.cut(Sdf.sphere(0, 1.442, 0.040, 0.009), 0.022);
        // Neck muscles, from behind the ear to the notch; the throat.
        t.add(Sdf.cone(0.052, 1.590, -0.018, 0.0110, 0.013, 1.440, 0.022, 0.0080), 0.018);
        t.add(Sdf.ellipsoid(0, 1.515, 0.034, 0.012, 0.018, 0.010), 0.020);
        return t;
    }

    /** The female trunk: a narrower ribcage and shoulders, a higher, smaller waist, a wider pelvis. */
    private Sdf femaleTrunk() {
        Sdf.Build t = new Sdf.Build();
        t.add(Sdf.loftY(new double[][]{
            {0.835, 0, -0.005, 0.030, 0.030, 0.038, 0.045, 2.0},
            {0.860, 0, -0.005, 0.090, 0.090, 0.066, 0.072, 2.1},
            {0.900, 0, -0.005, 0.146, 0.146, 0.086, 0.096, 2.15},
            {0.950, 0, -0.005, 0.163, 0.163, 0.094, 0.102, 2.2},
            {1.000, 0, -0.005, 0.153, 0.153, 0.093, 0.090, 2.2},
            {1.050, 0, -0.005, 0.131, 0.131, 0.088, 0.072, 2.2},
            {1.110, 0, -0.005, 0.112, 0.112, 0.081, 0.063, 2.2},
            {1.160, 0, -0.005, 0.114, 0.114, 0.085, 0.070, 2.2},
            {1.220, 0, -0.005, 0.125, 0.125, 0.092, 0.082, 2.2},
            {1.280, 0, -0.005, 0.135, 0.135, 0.092, 0.090, 2.2},
            {1.340, 0, -0.006, 0.137, 0.137, 0.085, 0.092, 2.2},
            {1.390, 0, -0.010, 0.124, 0.124, 0.067, 0.084, 2.1},
            {1.430, 0, -0.016, 0.094, 0.094, 0.044, 0.068, 2.0},
            {1.465, 0, -0.022, 0.054, 0.054, 0.039, 0.048, 2.0},
            {1.500, 0, -0.024, 0.046, 0.046, 0.041, 0.044, 2.0},
        }), 0);
        // Neck, longer and slimmer; a gentle slope to the shoulder.
        t.add(Sdf.cone(0, 1.440, -0.026, 0.0450, 0, 1.590, -0.006, 0.0420), 0.03);
        t.add(Sdf.cone(0.022, 1.490, -0.034, 0.0160, 0.122, 1.414, -0.028, 0.0200), 0.045);
        t.add(Sdf.ellipsoid(0.040, 1.365, -0.072, 0.062, 0.100, 0.028, 8, 0, 12).both(0.03), 0.045);
        t.add(Sdf.ellipsoid(0.078, 1.320, -0.073, 0.038, 0.064, 0.020, 6, 18, 10), 0.035);
        t.add(Sdf.cone(0.104, 1.315, -0.036, 0.042, 0.082, 1.140, -0.026, 0.032), 0.05);
        // Chest: the muscle above, the breasts on it, set a little outwards.
        t.add(Sdf.ellipsoid(0.066, 1.335, 0.050, 0.066, 0.048, 0.034, -10, 20, 12).both(0.02), 0.030);
        t.add(Sdf.cone(0.092, 1.342, 0.046, 0.028, 0.146, 1.376, 0.012, 0.023), 0.04);
        t.add(Sdf.ellipsoid(0.066, 1.280, 0.068, 0.0500, 0.0500, 0.0470, -12, 16, 0).both(0.016), 0.034);
        t.add(Sdf.ellipsoid(0.068, 1.308, 0.060, 0.0450, 0.0520, 0.0360, -28, 14, 0).both(0.02), 0.038);
        // The edge of the ribs, faint; the belly's middle and sides.
        t.cut(Sdf.cone(0.014, 1.200, 0.1020, 0.003, 0.082, 1.125, 0.0740, 0.004).both(0.01), 0.030);
        t.cut(Sdf.cone(0, 1.205, 0.1000, 0.003, 0, 1.075, 0.0930, 0.003), 0.026);
        t.cut(Sdf.ellipsoid(0, 1.052, 0.0885, 0.0045, 0.0065, 0.009), 0.008);
        t.add(Sdf.ellipsoid(0, 0.982, 0.044, 0.088, 0.068, 0.050), 0.05);
        t.add(Sdf.ellipsoid(0.112, 0.992, 0.024, 0.030, 0.034, 0.038, 0, 30, 24), 0.05);
        t.cut(Sdf.cone(0.120, 0.955, 0.096, 0.003, 0.036, 0.866, 0.086, 0.003), 0.030);
        t.add(Sdf.ellipsoid(0, 0.885, 0.026, 0.055, 0.060, 0.050), 0.045);
        t.add(Sdf.ellipsoid(0, 0.862, -0.020, 0.050, 0.036, 0.070), 0.040);
        // The widest point, on the outside of the hip.
        t.add(Sdf.ellipsoid(0.112, 0.905, -0.004, 0.066, 0.090, 0.066), 0.05);
        // Seat.
        t.add(Sdf.ellipsoid(0.080, 0.914, -0.068, 0.084, 0.088, 0.073, 0, 0, 14).both(0.010), 0.034);
        // The furrow of the spine.
        t.add(Sdf.cone(0.028, 1.250, -0.070, 0.021, 0.031, 1.010, -0.060, 0.023).both(0.016), 0.034);
        t.cut(Sdf.cone(0, 1.395, -0.1250, 0.0160, 0, 1.120, -0.0980, 0.0180), 0.034);
        t.cut(Sdf.cone(0, 1.120, -0.0980, 0.0180, 0, 0.985, -0.1240, 0.0100), 0.034);
        // Collar bones.
        t.add(Sdf.ellipsoid(0.092, 1.398, 0.002, 0.054, 0.034, 0.030), 0.045);
        t.add(Sdf.cone(0.018, 1.424, 0.0245, 0.0068, 0.074, 1.4340, 0.0130, 0.0062), 0.020);
        t.add(Sdf.cone(0.074, 1.434, 0.0130, 0.0062, 0.138, 1.4330, -0.012, 0.0080), 0.020);
        t.cut(Sdf.sphere(0, 1.441, 0.034, 0.009), 0.022);
        // Neck muscles and throat.
        t.add(Sdf.cone(0.045, 1.592, -0.018, 0.0095, 0.011, 1.440, 0.017, 0.0070), 0.020);
        t.add(Sdf.ellipsoid(0, 1.515, 0.026, 0.011, 0.018, 0.009), 0.020);
        return t;
    }

    // ----------------------------------------------------------------- head

    private Sdf head() {
        Sdf.Build h = new Sdf.Build();
        h.add(Sdf.ellipsoid(0, 1.6590, -0.006, 0.0760, 0.0905, 0.0950), 0);
        h.add(Sdf.ellipsoid(0, 1.640, -0.038, 0.0670, 0.070, 0.062), 0.03);
        // Face: from the chin up to the brow.
        h.add(Sdf.loftY(new double[][]{
            {1.5185, 0, 0.030, 0.018, 0.018, 0.046, 0.020, 2.2},
            {1.5260, 0, 0.025, 0.029, 0.029, 0.0575, 0.030, 2.2},
            {1.5380, 0, 0.020, 0.0410, 0.0410, 0.0625, 0.036, 2.2},
            {1.5500, 0, 0.018, 0.0490, 0.0490, 0.0630, 0.040, 2.2},
            {1.5650, 0, 0.015, 0.0555, 0.0555, 0.0680, 0.044, 2.2},
            {1.5850, 0, 0.012, 0.0610, 0.0610, 0.0710, 0.048, 2.2},
            {1.6100, 0, 0.010, 0.0650, 0.0650, 0.0730, 0.050, 2.2},
            {1.6300, 0, 0.008, 0.0660, 0.0660, 0.0760, 0.050, 2.2},
            {1.6550, 0, 0.006, 0.0665, 0.0665, 0.0825, 0.050, 2.2},
            {1.6800, 0, 0.004, 0.0640, 0.0640, 0.0800, 0.050, 2.1},
            {1.7050, 0, 0.000, 0.0520, 0.0520, 0.0660, 0.050, 2.0},
            {1.7250, 0, 0.000, 0.0300, 0.0300, 0.0400, 0.030, 2.0},
        }), 0.024);
        // Jaw: the corner under the ear, along to the chin.
        h.add(Sdf.cone(0.0520, 1.570, 0.002, 0.0120, 0.018, 1.5310, 0.0640, 0.0120).both(0.02), 0.024);
        h.add(Sdf.ellipsoid(0, 1.5320, 0.0760, 0.0180, 0.0125, 0.0105), 0.016);
        // Cheeks, and the cheek bones above them.
        h.add(Sdf.ellipsoid(0.0385, 1.5800, 0.0360, 0.0200, 0.0280, 0.0290), 0.030);
        h.add(Sdf.cone(0.0400, 1.6060, 0.0560, 0.0120, 0.0620, 1.6180, 0.020, 0.0080), 0.026);
        // Brow, and eye sockets with the closed lids in them.
        h.add(Sdf.cone(0.0120, 1.6510, 0.0820, 0.0060, 0.0440, 1.6560, 0.0670, 0.0060).both(0.015), 0.014);
        h.cut(Sdf.ellipsoid(0.0310, 1.6365, 0.0900, 0.0180, 0.0115, 0.0160, 0, 18, -4), 0.014);
        h.add(Sdf.ellipsoid(0.0312, 1.6355, 0.0685, 0.0150, 0.0110, 0.0125, 0, 14, 0), 0.005);
        h.cut(Sdf.cone(0.0190, 1.6325, 0.0830, 0.0004, 0.0312, 1.6310, 0.0825, 0.0004), 0.0030);
        h.cut(Sdf.cone(0.0312, 1.6310, 0.0825, 0.0004, 0.0440, 1.6335, 0.0760, 0.0004), 0.0030);
        // Nose: bridge, tip and wings.
        h.add(Sdf.cone(0, 1.6440, 0.0790, 0.0065, 0, 1.6030, 0.0965, 0.0075), 0.016);
        h.add(Sdf.ellipsoid(0, 1.5985, 0.0980, 0.0085, 0.0075, 0.0092), 0.010);
        h.add(Sdf.ellipsoid(0.0100, 1.5955, 0.0865, 0.0060, 0.0062, 0.0088).both(0.004), 0.008);
        // Mouth.
        h.cut(Sdf.cone(0, 1.5870, 0.0875, 0.0012, 0, 1.5800, 0.0875, 0.0012), 0.008);
        Sdf.Build lips = new Sdf.Build();
        lips.add(Sdf.cone(0.003, 1.5722, 0.0810, 0.0056, 0.0205, 1.5692, 0.0765, 0.0034).both(0.006), 0);
        lips.add(Sdf.cone(0, 1.5628, 0.0805, 0.0060, 0.0180, 1.5655, 0.0770, 0.0034).both(0.006), 0.0030);
        h.add(lips, 0.0060);
        h.cut(Sdf.ellipsoid(0, 1.5485, 0.0900, 0.0150, 0.0045, 0.0060), 0.012);
        // Ear.
        Sdf.Build e = new Sdf.Build();
        e.add(Sdf.ellipsoid(0, 0, 0, 0.0060, 0.0310, 0.0175), 0);
        e.add(Sdf.ellipsoid(0, -0.021, 0.004, 0.0050, 0.0120, 0.0090), 0.006);
        e.cut(Sdf.ellipsoid(0.0070, 0.0030, 0.0015, 0.0055, 0.0200, 0.0100), 0.004);
        h.add(new Sdf.Placed(e, Mat.translate(0.0770, 1.6260, -0.0080).times(Mat.rotY(22)).times(Mat.rotX(-9)).times(Mat.rotZ(-7))), 0.005);
        return h;
    }

    private Sdf femaleHead() {
        Sdf.Build h = new Sdf.Build();
        h.add(Sdf.ellipsoid(0, 1.6590, -0.008, 0.0745, 0.0905, 0.0930), 0);
        h.add(Sdf.ellipsoid(0, 1.640, -0.038, 0.0670, 0.070, 0.062), 0.03);
        // Face: from the chin up to the brow.
        h.add(Sdf.loftY(new double[][]{
            {1.5210, 0, 0.032, 0.013, 0.013, 0.043, 0.018, 2.0},
            {1.5280, 0, 0.026, 0.0235, 0.0235, 0.0555, 0.028, 2.1},
            {1.5390, 0, 0.020, 0.0350, 0.0350, 0.0605, 0.034, 2.1},
            {1.5520, 0, 0.018, 0.0440, 0.0440, 0.0620, 0.038, 2.1},
            {1.5670, 0, 0.015, 0.0515, 0.0515, 0.0660, 0.042, 2.1},
            {1.5870, 0, 0.012, 0.0580, 0.0580, 0.0690, 0.046, 2.1},
            {1.6120, 0, 0.010, 0.0625, 0.0625, 0.0710, 0.048, 2.1},
            {1.6320, 0, 0.008, 0.0640, 0.0640, 0.0745, 0.048, 2.1},
            {1.6550, 0, 0.006, 0.0645, 0.0645, 0.0790, 0.048, 2.1},
            {1.6800, 0, 0.004, 0.0620, 0.0620, 0.0790, 0.048, 2.1},
            {1.7050, 0, 0.000, 0.0510, 0.0510, 0.0660, 0.048, 2.0},
            {1.7250, 0, 0.000, 0.0300, 0.0300, 0.0400, 0.030, 2.0},
        }), 0.024);
        // Jaw: the corner under the ear, along to the chin.
        h.add(Sdf.cone(0.0470, 1.572, 0.004, 0.0110, 0.013, 1.5340, 0.0640, 0.0110).both(0.02), 0.030);
        h.add(Sdf.ellipsoid(0, 1.5335, 0.0745, 0.0130, 0.0115, 0.0100), 0.016);
        // Cheeks, and the cheek bones above them.
        h.add(Sdf.ellipsoid(0.0385, 1.5800, 0.0360, 0.0200, 0.0280, 0.0290), 0.030);
        h.add(Sdf.cone(0.0370, 1.6040, 0.0570, 0.0130, 0.0590, 1.6170, 0.022, 0.0080), 0.030);
        // Brow, and eye sockets with the closed lids in them.
        h.add(Sdf.cone(0.0120, 1.6530, 0.0780, 0.0045, 0.0430, 1.6570, 0.0640, 0.0045).both(0.015), 0.014);
        h.cut(Sdf.ellipsoid(0.0310, 1.6365, 0.0900, 0.0180, 0.0115, 0.0160, 0, 18, -4), 0.014);
        h.add(Sdf.ellipsoid(0.0308, 1.6355, 0.0680, 0.0158, 0.0118, 0.0125, 0, 14, 0), 0.005);
        h.cut(Sdf.cone(0.0190, 1.6325, 0.0830, 0.0004, 0.0312, 1.6310, 0.0825, 0.0004), 0.0030);
        h.cut(Sdf.cone(0.0312, 1.6310, 0.0825, 0.0004, 0.0440, 1.6335, 0.0760, 0.0004), 0.0030);
        // Nose: bridge, tip and wings.
        h.add(Sdf.cone(0, 1.6420, 0.0770, 0.0055, 0, 1.6045, 0.0930, 0.0062), 0.016);
        h.add(Sdf.ellipsoid(0, 1.6000, 0.0945, 0.0072, 0.0066, 0.0085), 0.010);
        h.add(Sdf.ellipsoid(0.0085, 1.5970, 0.0845, 0.0052, 0.0054, 0.0080).both(0.004), 0.008);
        // Mouth.
        h.cut(Sdf.cone(0, 1.5870, 0.0875, 0.0012, 0, 1.5800, 0.0875, 0.0012), 0.008);
        Sdf.Build lips = new Sdf.Build();
        lips.add(Sdf.cone(0.003, 1.5728, 0.0790, 0.0062, 0.0190, 1.5695, 0.0745, 0.0034).both(0.006), 0);
        lips.add(Sdf.cone(0, 1.5628, 0.0785, 0.0068, 0.0170, 1.5658, 0.0745, 0.0034).both(0.006), 0.0030);
        h.add(lips, 0.0060);
        h.cut(Sdf.ellipsoid(0, 1.5485, 0.0900, 0.0150, 0.0045, 0.0060), 0.012);
        // Ear.
        Sdf.Build e = new Sdf.Build();
        e.add(Sdf.ellipsoid(0, 0, 0, 0.0060, 0.0310, 0.0175), 0);
        e.add(Sdf.ellipsoid(0, -0.021, 0.004, 0.0050, 0.0120, 0.0090), 0.006);
        e.cut(Sdf.ellipsoid(0.0070, 0.0030, 0.0015, 0.0055, 0.0200, 0.0100), 0.004);
        h.add(new Sdf.Placed(e, Mat.translate(0.0745, 1.6260, -0.0080).times(Mat.rotY(22)).times(Mat.rotX(-9)).times(Mat.rotZ(-7))), 0.005);
        return h;
    }

    // ------------------------------------------------------------------ arm

    /** Straight down from the shoulder: outside +x, front (thumb side) +z. */
    private Sdf armShape() {
        Sdf.Build a = new Sdf.Build();
        double w = -(UPPER_ARM + FOREARM);
        a.add(Sdf.loftY(thinner(new double[][]{
            {w - 0.012, 0, 0.000, 0.0180, 0.0180, 0.0265, 0.0265, 2.3},
            {w, 0, 0.000, 0.0185, 0.0185, 0.0275, 0.0270, 2.3},
            {w + 0.030, 0, 0.000, 0.0200, 0.0205, 0.0275, 0.0260, 2.2},
            {w + 0.070, 0, 0.000, 0.0255, 0.0265, 0.0300, 0.0290, 2.1},
            {w + 0.120, 0, 0.000, 0.0345, 0.0345, 0.0365, 0.0350, 2.0},
            {w + 0.175, 0, 0.002, 0.0420, 0.0395, 0.0410, 0.0385, 2.0},
            {w + 0.215, 0, 0.002, 0.0435, 0.0400, 0.0405, 0.0385, 2.0},
            {-UPPER_ARM, 0, 0.000, 0.0395, 0.0385, 0.0365, 0.0375, 2.1},
            {-0.265, 0, 0.000, 0.0375, 0.0375, 0.0380, 0.0385, 2.1},
            {-0.225, 0, 0.000, 0.0385, 0.0375, 0.0440, 0.0430, 2.05},
            {-0.175, 0, 0.000, 0.0405, 0.0385, 0.0495, 0.0470, 2.0},
            {-0.125, 0, 0.000, 0.0430, 0.0395, 0.0495, 0.0490, 2.0},
            {-0.075, 0, 0.000, 0.0480, 0.0410, 0.0500, 0.0510, 2.0},
            {-0.030, 0, 0.000, 0.0500, 0.0400, 0.0510, 0.0520, 2.0},
            {0.020, 0, 0.000, 0.0420, 0.0350, 0.0430, 0.0450, 2.0},
        }, 0.86)), 0);
        // Deltoid.
        a.add(Sdf.ellipsoid(f(0.0080, 0.0050), -0.0350, 0.000, f(0.0520, 0.0430), f(0.0900, 0.0820), f(0.0610, 0.0510), 0, 0, 5), 0.028);
        a.cut(Sdf.cone(f(0.0420, 0.0400), -0.135, f(0.034, 0.036), 0.002, 0.0300, -0.180, 0.0455, 0.002), 0.022);
        // Biceps in front, triceps behind.
        a.add(Sdf.ellipsoid(0.000, -0.165, f(0.024, 0.016), f(0.0290, 0.0260), 0.0750, f(0.0285, 0.0255)), 0.020);
        a.add(Sdf.ellipsoid(0.004, -0.140, f(-0.026, -0.019), f(0.0300, 0.0270), 0.0850, f(0.0270, 0.0250)), 0.020);
        // Elbow: the point of the bone behind, the bumps at the sides.
        a.add(Sdf.ellipsoid(-0.002, -UPPER_ARM + 0.004, f(-0.0270, -0.0225), 0.0130, 0.0200, 0.0135), 0.016);
        a.add(Sdf.sphere(f(-0.0300, -0.0255), -UPPER_ARM + 0.006, -0.002, 0.0110), 0.014);
        // Outer forearm muscle, rising above the elbow.
        a.add(Sdf.cone(f(0.0250, 0.0200), -0.262, 0.010, f(0.0150, 0.0130), f(0.0180, 0.0140), -0.400, 0.010, f(0.0190, 0.0165)), 0.022);
        // Wrist bone.
        a.add(Sdf.sphere(0.0080, w + 0.014, f(-0.0200, -0.0170), f(0.0090, 0.0080)), 0.010);
        a.add(new Sdf.Placed(handShape(), Mat.translate(0, w, 0)), 0.018);
        return a;
    }

    /** The left hand from the wrist down: palm towards -x, thumb side +z. */
    private Sdf handShape() {
        Sdf.Build h = new Sdf.Build();
        h.add(Sdf.loftY(new double[][]{
            {-0.1010, 0.0010, 0.000, 0.0070, 0.0070, 0.0300, 0.0290, 2.6},
            {-0.0930, 0.0010, 0.000, 0.0118, 0.0118, 0.0395, 0.0375, 2.7},
            {-0.0780, 0.0010, 0.000, 0.0130, 0.0135, 0.0405, 0.0395, 2.7},
            {-0.0550, 0.0000, 0.000, 0.0140, 0.0150, 0.0385, 0.0390, 2.6},
            {-0.0300, 0.0000, 0.000, 0.0150, 0.0165, 0.0345, 0.0355, 2.5},
            {-0.0100, 0.0000, 0.000, 0.0170, 0.0175, 0.0290, 0.0300, 2.4},
            {0.0150, 0.0000, 0.000, 0.0130, 0.0130, 0.0210, 0.0210, 2.2},
        }), 0);
        // Pads at the base of the thumb and below the little finger; the hollow between.
        h.add(Sdf.ellipsoid(-0.0130, -0.0400, 0.0250, 0.0135, 0.0320, 0.0165, 28, 0, 0), 0.012);
        h.add(Sdf.ellipsoid(-0.0110, -0.0450, -0.0240, 0.0105, 0.0340, 0.0140), 0.012);
        h.cut(Sdf.ellipsoid(-0.0240, -0.0580, 0.0020, 0.0090, 0.0260, 0.0130), 0.012);
        Sdf.Build f = new Sdf.Build();
        for (int i = 0; i < 4; i++) {
            double[] s = FINGERS[i];
            Sdf.Build one = new Sdf.Build();
            double y1 = -s[4], y2 = y1 - s[5], y3 = y2 - s[6] + s[10];
            one.add(Sdf.cone(0, 0.014, 0, s[7] * 0.98, 0, y1, 0, s[8]), 0);
            one.add(Sdf.cone(0, y1, 0, s[8] * 0.985, 0, y2, 0, s[9]), 0.003);
            one.add(Sdf.cone(0, y2, 0, s[9] * 0.985, 0, y3, 0, s[10]), 0.003);
            // Knuckles on the back, pads on the palm side.
            one.add(Sdf.ellipsoid(0.0025, y1, 0, s[8] * 0.92, s[8] * 0.95, s[8] * 0.97), 0.004);
            one.add(Sdf.ellipsoid(-0.0022, y1 * 0.48, 0, s[8] * 0.95, s[4] * 0.34, s[8] * 0.93), 0.005);
            one.add(Sdf.ellipsoid(-0.0016, (y1 + y2) / 2, 0, s[9] * 0.97, s[5] * 0.34, s[9] * 0.95), 0.004);
            Sdf placed = new Sdf.Placed(one, fingerFrame(i));
            f.add(placed, 0.0025);
        }
        h.add(f, 0.0070);
        // Knuckles.
        for (double[] s : FINGERS) h.add(Sdf.ellipsoid(s[0] + 0.0048, s[1] + 0.002, s[2], 0.0085, 0.0110, 0.0085), 0.006);
        // Thumb.
        Sdf.Build t = new Sdf.Build();
        double[][] j = THUMB;
        double[] r = THUMB_R;
        t.add(Sdf.cone(j[0][0], j[0][1], j[0][2], r[0], j[1][0], j[1][1], j[1][2], r[1]), 0);
        t.add(Sdf.cone(j[1][0], j[1][1], j[1][2], r[1] * 0.98, j[2][0], j[2][1], j[2][2], r[2] * 0.97), 0.004);
        double k = 0.68;
        t.add(Sdf.cone(j[2][0], j[2][1], j[2][2], r[2],
            j[2][0] + (j[3][0] - j[2][0]) * k, j[2][1] + (j[3][1] - j[2][1]) * k, j[2][2] + (j[3][2] - j[2][2]) * k, r[3]), 0.004);
        h.add(t, 0.0120);
        return h;
    }

    // ------------------------------------------------------------------ leg

    /** Straight down from the hip joint: outside +x, front +z. */
    private Sdf legs() {
        Sdf.Build l = new Sdf.Build();
        double k = -THIGH, a = -(THIGH + SHIN);
        l.add(Sdf.loftY(thinner(new double[][]{
            {a - 0.020, 0.000, -0.004, 0.0270, 0.0270, 0.0290, 0.0300, 2.1},
            {a, 0.000, -0.004, 0.0290, 0.0295, 0.0290, 0.0320, 2.1},
            {a + 0.030, 0.000, -0.004, 0.0275, 0.0285, 0.0280, 0.0335, 2.1},
            {a + 0.075, 0.000, -0.004, 0.0295, 0.0300, 0.0305, 0.0350, 2.05},
            {a + 0.140, 0.000, -0.004, 0.0385, 0.0375, 0.0345, 0.0450, 2.0},
            {a + 0.205, 0.000, -0.004, 0.0480, 0.0465, 0.0385, 0.0585, 2.0},
            {a + 0.265, 0.000, -0.004, 0.0530, 0.0520, 0.0415, 0.0635, 2.0},
            {a + 0.320, 0.000, -0.003, 0.0510, 0.0510, 0.0430, 0.0560, 2.05},
            {a + 0.370, 0.000, -0.001, 0.0475, 0.0485, 0.0460, 0.0450, 2.1},
            {k, 0.000, 0.000, 0.0480, 0.0500, 0.0480, 0.0430, 2.15},
            {k + 0.040, 0.000, 0.000, 0.0500, 0.0530, 0.0520, 0.0470, 2.1},
            {k + 0.100, 0.000, 0.000, 0.0590, 0.0600, 0.0630, 0.0580, 2.05},
            {k + 0.180, 0.000, 0.000, 0.0720, 0.0680, 0.0760, 0.0710, 2.0},
            {k + 0.260, 0.000, 0.000, 0.0815, 0.0740, 0.0840, 0.0790, 2.0},
            {k + 0.340, 0.000, 0.000, 0.0860, 0.0780, 0.0860, 0.0830, 2.0},
            {-0.030, 0.000, 0.000, 0.0840, 0.0700, 0.0800, 0.0800, 2.0},
            {0.040, 0.000, 0.000, 0.0640, 0.0500, 0.0600, 0.0600, 2.0},
        }, 0.91)), 0);
        // Thigh: outer, inner (the teardrop above the knee) and front.
        l.add(Sdf.cone(f(0.0330, 0.0360), -0.080, f(0.0150, 0.0080), 0.0450, 0.0170, k + 0.060, 0.0120, 0.0270), 0.034);
        l.add(Sdf.ellipsoid(f(-0.0260, -0.0220), k + 0.090, f(0.0230, 0.0170), 0.0270, 0.0620, 0.0290, 0, 0, -6), 0.030);
        l.add(Sdf.ellipsoid(0.0050, -0.205, f(0.0440, 0.0380), 0.0360, 0.1500, 0.0400), 0.026);
        // Hamstrings, and the hollow behind the knee.
        l.add(Sdf.cone(0.0000, -0.100, -0.0350, 0.0440, 0.0000, k + 0.030, -0.0140, 0.0320), 0.030);
        l.cut(Sdf.ellipsoid(0.0000, k + 0.004, -0.0560, 0.0170, 0.0420, 0.0140), 0.022);
        // Kneecap, the tendon under it, the sides of the joint.
        l.add(Sdf.ellipsoid(0.0010, k + 0.012, 0.0370, 0.0230, 0.0280, 0.0150), 0.020);
        l.add(Sdf.cone(0.0010, k - 0.018, 0.0380, 0.0095, 0.0010, k - 0.062, 0.0330, 0.0110), 0.014);
        // Calf: two heads, the inner lower and fuller.
        l.add(Sdf.ellipsoid(f(-0.0230, -0.0200), a + 0.262, f(-0.0330, -0.0300), f(0.0285, 0.0270), 0.0740, f(0.0310, 0.0285), 4, 0, 0), 0.020);
        l.add(Sdf.ellipsoid(f(0.0230, 0.0195), a + 0.282, f(-0.0310, -0.0280), f(0.0270, 0.0250), 0.0700, f(0.0290, 0.0265), 4, 0, 0), 0.020);
        // Shin edge.
        l.add(Sdf.cone(-0.0040, k - 0.070, 0.0300, 0.0110, -0.0030, a + 0.060, 0.0120, 0.0060), 0.026);
        // Achilles tendon with its hollows, and the ankle bones.
        l.add(Sdf.cone(0.000, a + 0.120, -0.0360, 0.0120, 0.000, a - 0.010, -0.0380, 0.0095), 0.018);
        l.cut(Sdf.ellipsoid(0.0260, a + 0.020, -0.0270, 0.0060, 0.0260, 0.0080), 0.016);
        l.cut(Sdf.ellipsoid(-0.0260, a + 0.024, -0.0270, 0.0060, 0.0260, 0.0080), 0.016);
        l.add(Sdf.ellipsoid(0.0270, a - 0.002, -0.0030, 0.0100, 0.0155, 0.0125), 0.012);
        l.add(Sdf.ellipsoid(-0.0275, a + 0.006, 0.0020, 0.0100, 0.0155, 0.0125), 0.012);
        l.add(new Sdf.Placed(footShape(), Mat.translate(0, a, 0).times(Mat.rotY(6))), 0.020);
        return l;
    }

    /** The left foot round its ankle: toes towards +z, big toe at -x. */
    private Sdf footShape() {
        Sdf.Build f = new Sdf.Build();
        // z, cx, cy, +x, -x, up, down, squareness
        f.add(Sdf.loftZ(new double[][]{
            {-0.0600, 0.000, -0.052, 0.0080, 0.0080, 0.0100, 0.0120, 2.0},
            {-0.0540, 0.000, -0.052, 0.0200, 0.0200, 0.0240, 0.0230, 2.1},
            {-0.0400, 0.000, -0.052, 0.0280, 0.0280, 0.0380, 0.0275, 2.2},
            {-0.0150, 0.000, -0.050, 0.0320, 0.0310, 0.0480, 0.0290, 2.2},
            {0.0150, 0.001, -0.048, 0.0340, 0.0310, 0.0490, 0.0290, 2.2},
            {0.0450, 0.002, -0.048, 0.0370, 0.0320, 0.0390, 0.0280, 2.2},
            {0.0800, 0.002, -0.052, 0.0420, 0.0380, 0.0290, 0.0250, 2.2},
            {0.1100, 0.002, -0.057, 0.0460, 0.0440, 0.0215, 0.0205, 2.3},
            {0.1350, 0.001, -0.061, 0.0455, 0.0450, 0.0150, 0.0165, 2.3},
            {0.1550, 0.000, -0.065, 0.0390, 0.0400, 0.0090, 0.0120, 2.2},
        }), 0);
        // Arch: hollow on the inside.
        f.cut(Sdf.ellipsoid(-0.0300, -0.0830, 0.0420, 0.0250, 0.0150, 0.0420), 0.018);
        // Ball of the foot, the joint of the big toe.
        f.add(Sdf.ellipsoid(-0.0280, -0.0600, 0.1260, 0.0190, 0.0175, 0.0220), 0.012);
        f.add(Sdf.ellipsoid(0.0320, -0.0640, 0.1080, 0.0150, 0.0135, 0.0260), 0.012);
        // Toes.
        Sdf.Build t = new Sdf.Build();
        double[][] toes = {
            // base x, base z, tip x, tip z, base r, tip r
            {-0.0290, 0.140, -0.0240, 0.1840, 0.0135, 0.0125},
            {-0.0060, 0.142, -0.0030, 0.1810, 0.0092, 0.0088},
            {0.0105, 0.137, 0.0130, 0.1720, 0.0086, 0.0082},
            {0.0250, 0.129, 0.0265, 0.1600, 0.0082, 0.0078},
            {0.0375, 0.118, 0.0385, 0.1460, 0.0078, 0.0074},
        };
        for (double[] s : toes) {
            Sdf.Build one = new Sdf.Build();
            double mid = (s[1] + s[3]) / 2, mx = (s[0] + s[2]) / 2;
            one.add(Sdf.cone(s[0], -0.0625, s[1], s[4], mx, -0.0620, mid, s[4] * 0.94), 0);
            one.add(Sdf.cone(mx, -0.0620, mid, s[4] * 0.92, s[2], -ANKLE + s[5] * 0.93, s[3], s[5]), 0.004);
            t.add(one, 0.0030);
        }
        f.add(t, 0.0090);
        // A flat sole.
        f.cut((x, y, z) -> y + ANKLE + 0.0005, 0.006);
        return f;
    }
}
