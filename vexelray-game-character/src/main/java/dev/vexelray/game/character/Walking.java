package dev.vexelray.game.character;

import dev.vexelray.game.core.Act;
import dev.vexelray.game.core.Behaviour;
import dev.vexelray.game.fractal.Twin;

/**
 * Walks a body over a {@link Ground}: the behaviour of a {@link Stance}, for an entity with a {@link Walker} and,
 * if it is to go anywhere, a {@link Steer}.
 *
 * <pre>{@code
 * Rules.builder().part("walker", Walker.class).part("steer", Steer.class).part("stance", Stance.class)
 *         .behaviour(Stance.class, new Walking(Ground.of(twin, sponge)));
 * }</pre>
 *
 * <h4>What it does not do</h4>
 *
 * <ul>
 * <li><b>Fall through.</b> No move is longer than half the radius, or than the solid is proved to be away from the
 * middle of any of its balls, so none of those ever crosses a surface, however fast it goes. A place is kept only if
 * the whole body fits there, by the ground's distance, to a thousandth of its radius.
 * <li><b>Trust a normal.</b> A fractal has none to depend on. One only suggests a way out, and the distance says whether
 * it was. Whether a body stands is not asked of a normal at all: it is let down a little, and has footing if that takes
 * it nowhere.
 * <li><b>Creep.</b> A body that wants to stay and has footing keeps its place to the last bit.
 * </ul>
 */
public final class Walking implements Behaviour<Stance> {

    /** How far into the ground a body may be, in radii. Below what is seen, above what a float loses. */
    private static final double SKIN = 1e-3;

    /** How far apart the normal's points are, and the least a straight move feels ahead, in radii. */
    private static final double FEEL = 1.0 / 16;

    /** How far a body is let down to see whether it stands, in radii. */
    private static final double PROBE = 0.1;

    /** How much of a proved distance is used, for what the proof's arithmetic rounds away. */
    private static final double PROVED = 0.9;

    /** Pushes tried before a place is given up, and moves one step is cut into: past either it goes less far. */
    private static final int PUSHES = 12;
    private static final int MOVES = 128;

    private final Ground ground;

    public Walking(Ground ground) {
        this.ground = ground;
    }

    @Override
    public Stance step(Stance stance, Act act) {
        Walker walker = act.get(Walker.class).orElseThrow(() -> new IllegalStateException(
                act.self() + " has a stance and no walker"));
        return walk(walker, stance, act.get(Steer.class).orElse(Steer.STAY), act.dt().toSeconds());
    }

    @Override
    public Stance hear(Stance stance, Object event, Act act) {
        if (event instanceof Steer steer) {
            act.set(steer);
        }
        return stance;
    }

    /** Where a body is after {@code dt} seconds: the whole of it, with no world. */
    public Stance walk(Walker body, Stance from, Steer steer, double dt) {
        return new Walk(body).step(from, steer, dt);
    }

    private record V(double x, double y, double z) {
        V plus(V o, double by) {
            return new V(x + o.x * by, y + o.y * by, z + o.z * by);
        }

        V minus(V o) {
            return plus(o, -1);
        }

        double level() {
            return Math.hypot(x, z);
        }

        double length() {
            return Math.sqrt(x * x + y * y + z * z);
        }
    }

    /**
     * A body at a place.
     *
     * @param gap    from the ball nearest the solid to it, negative where it is in it
     * @param middle that ball's middle
     * @param clear  how far every ball's middle may go and cross no surface; without limit once one is in the solid
     */
    private record Fit(double gap, V middle, double clear) {
    }

    /** One step of one body. */
    private final class Walk {
        private final Walker body;
        private final double r;
        private final double skin;
        private final int balls;

        Walk(Walker body) {
            this.body = body;
            this.r = body.radius();
            this.skin = SKIN * r;
            // The hair less is a float height that is a whole number of radii.
            this.balls = 1 + (int) Math.ceil((body.height() - 2 * r) / r - 1e-4);
        }

        Stance step(Stance from, Steer steer, double dt) {
            V p = new V(from.x(), from.y(), from.z());
            double push = (from.grounded() ? body.push() : body.airPush()) * dt;
            double dvx = steer.x() - from.vx();
            double dvz = steer.z() - from.vz();
            double change = Math.hypot(dvx, dvz);
            double share = change <= push ? 1 : push / change;
            V v = new V(from.vx() + dvx * share, from.vy(), from.vz() + dvz * share);

            if (from.grounded() && !(steer.jump() && body.jump() > 0)) {
                return onGround(p, v, dt);
            }
            return inAir(p, from.grounded() ? new V(v.x, body.jump(), v.z) : v, dt);
        }

        private Stance onGround(V p, V v, double dt) {
            V move = new V(v.x * dt, 0, v.z * dt);
            if (move.level() == 0) {
                return stands(p) ? stance(p, v, true) : inAir(p, v, dt);
            }
            V to = slide(p, move, true);
            double gone = along(p, to, move);
            if (gone < 0.99 && body.step() > 0) {
                V over = stepOver(p, move, gone);
                if (over != null) {
                    return stance(over, slowed(v, move, level(over.minus(p)), dt), true);
                }
            }
            V after = slowed(v, move, level(to.minus(p)), dt);
            double moved = to.minus(p).length();
            if (moved < skin && moved < move.level() / 2 && stands(p)) {
                // Pressed into a corner, whose sides push it about within the skin: it stays where it is.
                return stance(p, after, true);
            }
            V down = glide(to, -(body.step() + 2 * skin));
            if (stands(down) || footingAhead(down, move, p.y)) {
                // Less than this is the skin's play, and following it would be a tremble.
                return stance(to.y - down.y > 2 * skin ? down : to, after, true);
            }
            return stance(to, after, false);
        }

        /** The move made from as high as it can step, and set down; null if that is no better or there is no footing. */
        private V stepOver(V p, V move, double gone) {
            V up = glide(p, body.step());
            V over = slide(up, move, true);
            if (along(p, over, move) < gone + 0.1 * (1 - gone)) {
                return null;
            }
            double most = up.y - p.y + body.step();
            V down = glide(over, -most);
            if (down.y > p.y + body.step() + skin) {
                return null;  // the slide itself climbed
            }
            return stands(down) || footingAhead(over, move, p.y) ? down : null;
        }

        /**
         * Whether there is footing a radius on from {@code from}, a step up or down from {@code y} at the most. A round
         * foot on the edge of a step has none of its own, and is on its way to some.
         */
        private boolean footingAhead(V from, V move, double y) {
            double on = r / move.level();
            V ahead = slide(from, new V(move.x * on, 0, move.z * on), true);
            ahead = glide(ahead, Math.min(0, y - body.step() - skin - ahead.y));
            return Math.abs(ahead.y - y) <= body.step() + skin && stands(ahead);
        }

        private V level(V v) {
            return new V(v.x, 0, v.z);
        }

        private Stance inAir(V p, V v, double dt) {
            double vy = Math.max(v.y - body.gravity() * dt, -body.fall());
            V move = new V(v.x * dt, (v.y + vy) / 2 * dt, v.z * dt);
            V to = slide(p, move, false);
            V after = slowed(new V(v.x, vy, v.z), move, to.minus(p), dt);
            if (move.y <= 0 && stands(to)) {
                return stance(glide(to, -PROBE * r), after, true);
            }
            return stance(to, after, false);
        }

        private Stance stance(V p, V v, boolean grounded) {
            return new Stance((float) p.x, (float) p.y, (float) p.z, (float) v.x, grounded ? 0 : (float) v.y, (float) v.z,
                    grounded);
        }

        /**
         * {@code v} less what the solid took off the move. Being pushed is not speed: what is left is no more than the
         * part of {@code v} that already went that way, which is what sliding along a surface leaves.
         */
        private V slowed(V v, V meant, V made, double dt) {
            V left = v.plus(made.minus(meant), 1 / dt);
            double kept = left.x * v.x + left.y * v.y + left.z * v.z;
            double is = left.x * left.x + left.y * left.y + left.z * left.z;
            return kept <= 0 ? new V(0, 0, 0) : kept < is ? new V(0, 0, 0).plus(left, kept / is) : left;
        }

        /** How much of {@code move}, a level one, was made. */
        private double along(V from, V to, V move) {
            V made = to.minus(from);
            return (made.x * move.x + made.z * move.z) / (move.x * move.x + move.z * move.z);
        }

        /**
         * Whether it has footing. Let down onto a slope and pushed back out of it, a body comes to rest lower by the
         * square of the slope's sine; in a crack it cannot sink into, by nothing, however steep its sides.
         */
        private boolean stands(V p) {
            double probe = PROBE * r;
            V down = pushedOut(p.plus(new V(0, -1, 0), probe), false);
            double sine = Math.sin(body.slope());
            return fit(down).gap < -skin || p.y - down.y <= probe * sine * sine + 2 * skin;
        }

        /** Straight up by {@code by}, or down, as far as it fits. */
        private V glide(V p, double by) {
            double most = Math.abs(by);
            V way = new V(0, Math.signum(by), 0);
            // It stops short of all the skin allows, so that a move from there is not pushed back at once.
            double allowed = Math.min(-skin / 2, fit(p).gap - skin / 8);
            double at = 0;
            double blocked = most;
            while (at < most) {
                double next = Math.min(most, at + Math.max(fit(p.plus(way, at)).gap, FEEL * r));
                if (fit(p.plus(way, next)).gap < allowed) {
                    blocked = next;
                    while (blocked - at > skin / 4) {
                        double half = (at + blocked) / 2;
                        if (fit(p.plus(way, half)).gap < allowed) {
                            blocked = half;
                        } else {
                            at = half;
                        }
                    }
                    break;
                }
                at = next;
            }
            return p.plus(way, at);
        }

        /** Moves by {@code move}, along whatever is in the way. {@code level}: walking, see {@link #pushedOut}. */
        private V slide(V p, V move, boolean level) {
            double length = move.length();
            double left = length;
            Fit fit = fit(p);
            for (int k = 0; k < MOVES && left > 0; k++) {
                double part = Math.min(left, Math.min(r / 2, fit.clear));
                V to = pushedOut(p.plus(move, part / length), level);
                Fit there = fit(to);
                // A place it does not fit is no place to be, unless it is a way out of a worse one.
                if (there.gap < -skin && there.gap <= fit.gap) {
                    break;
                }
                p = to;
                fit = there;
                left -= part;
            }
            return p;
        }

        /**
         * The nearest place it fits, as well as pushes along the normal find it; it may not. {@code level}: what is too
         * steep to walk on pushes sideways only, so that walking at it does not climb it, nor a low ceiling press a
         * body into the floor.
         */
        private V pushedOut(V p, boolean level) {
            for (int k = 0; k < PUSHES; k++) {
                Fit fit = fit(p);
                if (fit.gap >= -0.75 * skin) {
                    break;
                }
                float[] n = ground.normal((float) fit.middle.x, (float) fit.middle.y, (float) fit.middle.z,
                        (float) (FEEL * r));
                V out = new V(n[0], n[1], n[2]);
                if (level && Math.abs(out.y) < Math.cos(body.slope()) && out.level() > 0) {
                    double side = out.level() * out.level();
                    out = new V(out.x / side, 0, out.z / side);
                }
                double by = -fit.gap;
                p = p.plus(out, Math.min(by, fit.clear / Math.max(1, out.length())));
            }
            return p;
        }

        private Fit fit(V p) {
            double gap = Double.POSITIVE_INFINITY;
            double clear = Double.POSITIVE_INFINITY;
            boolean inside = false;
            V middle = null;
            for (int k = 0; k < balls; k++) {
                double up = balls == 1 ? 0 : (body.height() - 2 * r) * k / (balls - 1);
                V ball = new V(p.x, p.y + r + up, p.z);
                Twin.Sample s = ground.at((float) ball.x, (float) ball.y, (float) ball.z);
                inside |= s.solid();
                clear = Math.min(clear, s.clear());
                if (s.distance() - r < gap) {
                    gap = s.distance() - r;
                    middle = ball;
                }
            }
            return new Fit(gap, middle, inside ? Double.POSITIVE_INFINITY : clear * PROVED);
        }
    }
}
