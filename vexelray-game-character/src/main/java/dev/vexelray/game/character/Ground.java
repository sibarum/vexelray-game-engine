package dev.vexelray.game.character;

import dev.vexelray.game.fractal.Twin;

/** What a body meets: a solid, as the distance to its surface. The y axis is up. */
public interface Ground {

    /** The solid at a point, by the promises of {@link Twin.Sample}. */
    Twin.Sample at(float x, float y, float z);

    /** Which way is out at a point, as {@link Twin#normal}: unit, or all 0 where there is no telling. */
    float[] normal(float x, float y, float z, float eps);

    /**
     * Some objects of a composition as one solid. It answers from the tables {@code twin} holds when asked, and on the
     * thread {@code twin} is confined to. One whose shell is farther off than something else is not asked about, so name
     * what has no shell first.
     */
    static Ground of(Twin twin, int... objects) {
        if (objects.length == 0) {
            throw new IllegalArgumentException("a ground is made of at least one object");
        }
        int[] all = objects.clone();
        return new Ground() {
            @Override
            public Twin.Sample at(float x, float y, float z) {
                Twin.Sample nearest = twin.at(all[0], x, y, z);
                float clear = nearest.clear();
                for (int k = 1; k < all.length; k++) {
                    // By its shell it is neither nearer nor in the way of what is clear.
                    if (twin.off(all[k], x, y, z) > Math.max(clear, nearest.distance())) {
                        continue;
                    }
                    Twin.Sample s = twin.at(all[k], x, y, z);
                    clear = Math.min(clear, s.clear());
                    if (s.distance() < nearest.distance()) {
                        nearest = s;
                    }
                }
                // An object farther off by its estimate may be the one less is proved about.
                return clear == nearest.clear() ? nearest : new Twin.Sample(nearest.distance(),
                        clear / Math.abs(nearest.distance()), nearest.trapA(), nearest.trapB());
            }

            @Override
            public float[] normal(float x, float y, float z, float eps) {
                int nearest = all[0];
                float least = Float.POSITIVE_INFINITY;
                for (int object : all) {
                    if (twin.off(object, x, y, z) > Math.max(least, 0)) {
                        continue;
                    }
                    float d = all.length == 1 ? 0 : twin.at(object, x, y, z).distance();
                    if (d < least) {
                        least = d;
                        nearest = object;
                    }
                }
                return twin.normal(nearest, x, y, z, eps);
            }
        };
    }
}
