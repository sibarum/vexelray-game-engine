package dev.vexelray.game.shadelets;

import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;

import java.util.ArrayList;
import java.util.List;

/**
 * A convex solid with flat faces that an object is cut to: what is drawn of the object, and what is stood on, is what lies
 * in both. It is in the object's own space, so it goes where the object goes and grows with it, and a shell turned before
 * it is given ({@link #turned}) is cut from the same fractal at another angle.
 *
 * <p>It is held as planes, which is how a ray finds where it goes in and comes out, and how the CPU twin cuts; and as the
 * faces between them, which is how it is rasterised.
 */
public final class Shell {

    /** The most planes a shell has. A ray asks each once. */
    public static final int MOST_PLANES = 1024;

    private static final double BOUND = 1e5;
    private static final double ON = 1e-7;

    /** Everything on or behind a plane: the points {@code p} where {@code normal . p <= distance}. */
    public record Plane(Vec normal, float distance) {
        public Plane {
            double length = normal.length();
            normal = normal.unit();
            distance = (float) (distance / length);
            if (!Float.isFinite(distance)) {
                throw new IllegalArgumentException("a plane is somewhere, not at " + distance);
            }
        }
    }

    /** One face: its plane, and its corners in order around it. */
    public record Face(Plane plane, List<Vec> corners) {
        public Face {
            corners = List.copyOf(corners);
        }
    }

    private final List<Face> faces;

    private Shell(List<Face> faces) {
        this.faces = List.copyOf(faces);
    }

    /** What is behind every one of {@code planes}. One that cuts nothing off is dropped. */
    public static Shell of(List<Plane> planes) {
        List<Plane> each = new ArrayList<>();
        for (Plane p : planes) {
            if (each.stream().noneMatch(q -> same(p, q))) {
                each.add(p);
            }
        }
        if (each.size() > MOST_PLANES) {
            throw new IllegalArgumentException("a shell has " + MOST_PLANES + " planes at most, not " + each.size());
        }
        List<Face> faces = new ArrayList<>();
        for (Plane plane : each) {
            List<double[]> face = sheet(plane);
            for (Plane by : each) {
                if (by != plane) {
                    face = clipped(face, by);
                }
            }
            if (area(face) < 1e-10) {
                continue;
            }
            List<Vec> corners = new ArrayList<>();
            for (double[] c : face) {
                if (Math.max(Math.abs(c[0]), Math.max(Math.abs(c[1]), Math.abs(c[2]))) > BOUND) {
                    throw new IllegalArgumentException("these planes do not close: a shell has an inside");
                }
                corners.add(new Vec((float) c[0], (float) c[1], (float) c[2]));
            }
            faces.add(new Face(plane, corners));
        }
        if (faces.size() < 4) {
            throw new IllegalArgumentException("these planes leave no solid between them");
        }
        return new Shell(faces);
    }

    /**
     * The smallest shell around some points: a convex mesh from its corners. A mesh with hollows loses them.
     *
     * @param points up to 256 of them, not all in one plane
     */
    public static Shell around(List<Vec> points) {
        int n = points.size();
        if (n < 4 || n > 256) {
            throw new IllegalArgumentException("a shell goes around 4 to 256 points, not " + n);
        }
        double size = points.stream().mapToDouble(p -> p.minus(points.getFirst()).length()).max().orElseThrow();
        double on = size * 1e-5;
        List<Plane> planes = new ArrayList<>();
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                for (int c = b + 1; c < n; c++) {
                    Plane plane = through(points.get(a), points.get(b), points.get(c), size, points, on);
                    if (plane != null && planes.stream().noneMatch(q -> same(plane, q))) {
                        planes.add(plane);
                    }
                }
            }
        }
        return of(planes);
    }

    /** The plane through three points, facing away from all the others; null where they are on both sides. */
    private static Plane through(Vec a, Vec b, Vec c, double size, List<Vec> points, double on) {
        Vec u = b.minus(a);
        Vec v = c.minus(a);
        double x = (double) u.y() * v.z() - (double) u.z() * v.y();
        double y = (double) u.z() * v.x() - (double) u.x() * v.z();
        double z = (double) u.x() * v.y() - (double) u.y() * v.x();
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length < size * size * 1e-9) {
            return null;
        }
        boolean above = false;
        boolean below = false;
        for (Vec p : points) {
            double d = ((p.x() - a.x()) * x + (p.y() - a.y()) * y + (p.z() - a.z()) * z) / length;
            above |= d > on;
            below |= d < -on;
        }
        if (above == below) {
            return null;
        }
        double way = above ? -1 / length : 1 / length;
        Vec normal = new Vec((float) (x * way), (float) (y * way), (float) (z * way));
        return new Plane(normal, (float) normal.dot(a));
    }

    public static Shell box(float halfX, float halfY, float halfZ) {
        return of(List.of(new Plane(Vec.X, halfX), new Plane(Vec.X.times(-1), halfX), new Plane(Vec.Y, halfY),
                new Plane(Vec.Y.times(-1), halfY), new Plane(Vec.Z, halfZ), new Plane(Vec.Z.times(-1), halfZ)));
    }

    /**
     * A ball of flat faces, nearly even in size and mostly six-sided, each touching the sphere of {@code radius} at its
     * middle.
     *
     * @param fineness 1 or more: it has {@code 10 * fineness^2 + 2} faces
     */
    public static Shell ball(float radius, int fineness) {
        if (fineness < 1 || fineness > 10) {
            throw new IllegalArgumentException("a ball's fineness is 1 to 10, not " + fineness);
        }
        double g = (1 + Math.sqrt(5)) / 2;
        List<Vec> ico = new ArrayList<>();
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                float s = a;
                float t = (float) (b * g);
                ico.add(new Vec(0, s, t));
                ico.add(new Vec(s, t, 0));
                ico.add(new Vec(t, 0, s));
            }
        }
        List<Plane> planes = new ArrayList<>();
        for (int a = 0; a < 12; a++) {
            for (int b = a + 1; b < 12; b++) {
                for (int c = b + 1; c < 12; c++) {
                    if (near(ico.get(a), ico.get(b)) && near(ico.get(b), ico.get(c)) && near(ico.get(a), ico.get(c))) {
                        for (int i = 0; i <= fineness; i++) {
                            for (int j = 0; i + j <= fineness; j++) {
                                Vec at = ico.get(a).times(i).plus(ico.get(b).times(j))
                                        .plus(ico.get(c).times(fineness - i - j));
                                Plane plane = new Plane(at.unit(), radius);
                                if (planes.stream().noneMatch(q -> same(plane, q))) {
                                    planes.add(plane);
                                }
                            }
                        }
                    }
                }
            }
        }
        return of(planes);
    }

    private static boolean near(Vec a, Vec b) {
        return a.minus(b).length() < 2.1;
    }

    /** This shell turned about the middle of the object's space; what it cuts stays as it was. */
    public Shell turned(Rotor by) {
        return of(faces.stream().map(f -> new Plane(by.apply(f.plane().normal()), f.plane().distance())).toList());
    }

    /** Its faces; every plane of it has one. */
    public List<Face> faces() {
        return faces;
    }

    /** How far a point is outside it, by the plane it is farthest over; below 0 inside. Never more than the truth. */
    public double over(Vec p) {
        double most = Double.NEGATIVE_INFINITY;
        for (Face f : faces) {
            most = Math.max(most, f.plane().normal().dot(p) - f.plane().distance());
        }
        return most;
    }

    private static boolean same(Plane a, Plane b) {
        return a.normal().minus(b.normal()).length() < 1e-5 && Math.abs(a.distance() - b.distance()) < 1e-5;
    }

    /** A square of a plane, larger than any shell. */
    private static List<double[]> sheet(Plane plane) {
        double[] n = {plane.normal().x(), plane.normal().y(), plane.normal().z()};
        double[] off = Math.abs(n[0]) < 0.6 ? new double[] {1, 0, 0} : new double[] {0, 1, 0};
        double[] u = cross(n, off);
        double l = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        for (int k = 0; k < 3; k++) {
            u[k] /= l;
        }
        double[] v = cross(n, u);
        List<double[]> out = new ArrayList<>();
        for (double[] c : new double[][] {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}) {
            double[] p = new double[3];
            for (int k = 0; k < 3; k++) {
                p[k] = n[k] * plane.distance() + (u[k] * c[0] + v[k] * c[1]) * BOUND * 4;
            }
            out.add(p);
        }
        return out;
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** What of a polygon is behind a plane. */
    private static List<double[]> clipped(List<double[]> polygon, Plane by) {
        List<double[]> out = new ArrayList<>();
        for (int k = 0; k < polygon.size(); k++) {
            double[] a = polygon.get(k);
            double[] b = polygon.get((k + 1) % polygon.size());
            double da = over(a, by);
            double db = over(b, by);
            if (da <= ON) {
                out.add(a);
            }
            if (da > ON && db < -ON || da < -ON && db > ON) {
                double t = da / (da - db);
                out.add(new double[] {a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]), a[2] + t * (b[2] - a[2])});
            }
        }
        return out;
    }

    private static double over(double[] p, Plane by) {
        return p[0] * by.normal().x() + p[1] * by.normal().y() + p[2] * by.normal().z() - by.distance();
    }

    private static double area(List<double[]> polygon) {
        double[] sum = new double[3];
        for (int k = 2; k < polygon.size(); k++) {
            double[] o = polygon.getFirst();
            double[] a = polygon.get(k - 1);
            double[] b = polygon.get(k);
            double[] c = cross(new double[] {a[0] - o[0], a[1] - o[1], a[2] - o[2]},
                    new double[] {b[0] - o[0], b[1] - o[1], b[2] - o[2]});
            for (int i = 0; i < 3; i++) {
                sum[i] += c[i];
            }
        }
        return Math.sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2]) / 2;
    }
}
