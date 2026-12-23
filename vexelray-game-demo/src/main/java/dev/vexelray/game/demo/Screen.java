package dev.vexelray.game.demo;

import dev.vexelray.framework.api.Draw;
import dev.vexelray.game.demo.Messages.Going;
import dev.vexelray.game.demo.Messages.Seen;
import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.math.Vec;
import dev.vexelray.game.pane.WorldPane;
import dev.vexelray.game.render.ShellTechnique;
import dev.vexelray.game.render.WorldTechnique;
import dev.vexelray.game.shadelets.WorldTables;
import dev.vexelray.gui.core.Drawn;
import dev.vexelray.gui.core.Frame;
import dev.vexelray.gui.core.Gui;
import dev.vexelray.gui.core.Node;
import dev.vexelray.gui.core.NodeEvent;
import dev.vexelray.gui.core.TechniqueView;
import dev.vexelray.gui.core.input.DragEvent;
import dev.vexelray.gui.core.input.Hold;
import dev.vexelray.gui.core.input.Shortcut;
import dev.vexelray.gui.core.layout.LayoutEnums.AlignItems;
import dev.vexelray.gui.core.layout.LayoutEnums.Direction;
import dev.vexelray.gui.core.layout.Length;
import dev.vexelray.gui.core.style.Role;
import dev.vexelray.gui.keymap.Keymap;
import dev.vexelray.gui.widget.TitleBar;
import dev.vexelray.runtime.api.Subscribe;
import dev.vexelray.runtime.api.View;
import sibarum.atchung.Sender;
import sibarum.tactroller.api.Key;

import java.util.List;
import java.util.Locale;

/**
 * The window: the world, and a line over it saying where the person is.
 *
 * <p>Which way they look is held here and drawn in the frame the pointer moved, never waiting for the world; where they are
 * comes from {@link WorldLane}, and each frame is drawn between two of its steps.
 */
@View
final class Screen implements AutoCloseable {

    /** Metres a second. */
    static final float SPEED = 3.5f;

    /** Radians for each pixel dragged. */
    static final double TURN = 0.004;

    /** As far up or down as they look, in radians: short of straight, where there is no way ahead. */
    static final double MOST_PITCH = 1.5;

    /** How far behind the newest step a frame is drawn, past the one step it has to be: half of one, for a late one. */
    private static final long SLACK = WorldLane.STEP / 2;

    private static final String AHEAD = "walk.ahead";
    private static final String BACK = "walk.back";
    private static final String LEFT = "walk.left";
    private static final String RIGHT = "walk.right";
    private static final String JUMP = "walk.jump";

    /** What the asked half draws: which way the eye looks, and where it is. */
    record Scene(TechniqueView view, Rotor turn, Seen seen) {
    }

    Scene scene;

    private final Gui gui;
    private final WorldPane pane;
    private final Node where;
    private final Sender<Going> going;
    private double yaw;
    private double pitch;
    private boolean ahead;
    private boolean back;
    private boolean left;
    private boolean right;
    private boolean jump;
    private long jumps;
    private Going last = new Going(0, 0, false, 0);
    private long said;

    Screen(Gui gui, Keymap keys, TitleBar titleBar, Sender<Going> going) {
        this.gui = gui;
        this.going = going;
        WorldTables tables = Sponge.place().tables();
        pane = new WorldPane(gui, camera -> List.of(new WorldTechnique(new Sponge.Shader(), tables, Sponge.SKY, camera),
                new ShellTechnique(new Sponge.Shells(), tables, camera)));
        where = gui.text("").textColor(gui.theme().color(Role.INK));
        Node hint = gui.text("W A S D to walk   ·   drag to look   ·   Space to jump")
                .textColor(gui.theme().color(Role.INK));
        Node hud = gui.row().width(Length.AUTO).height(Length.AUTO).gap(Length.rem(2))
                .padding(Length.rem(0.4f), Length.rem(1)).background(gui.theme().color(Role.PANEL)).children(hint, where);
        pane.node().direction(Direction.COLUMN).alignItems(AlignItems.START).children(hud);
        gui.landmark("world", pane.node());
        gui.landmark("where", where);
        gui.root().direction(Direction.COLUMN).background(gui.theme().color(Role.PAGE))
                .children(titleBar.node(), pane.node());

        gui.hear(pane.node(), NodeEvent.DRAG, this::look);
        gui.dragLocksPointer(pane.node(), true);
        keys.hold(AHEAD, "Walk ahead", Shortcut.of(Key.W), Shortcut.of(Key.UP));
        keys.hold(BACK, "Walk back", Shortcut.of(Key.S), Shortcut.of(Key.DOWN));
        keys.hold(LEFT, "Walk left", Shortcut.of(Key.A), Shortcut.of(Key.LEFT));
        keys.hold(RIGHT, "Walk right", Shortcut.of(Key.D), Shortcut.of(Key.RIGHT));
        keys.hold(JUMP, "Jump", Shortcut.of(Key.SPACE));

        Vec start = new Vec(0, Sponge.GROUND + WorldLane.EYE, -Sponge.HALF - 6);
        scene = new Scene(pane.view(), Rotor.NONE, new Seen(start, start, start, 0, true, true));
    }

    private void look(DragEvent drag) {
        if (drag.phase() != DragEvent.Phase.MOVE) {
            return;
        }
        yaw = Math.IEEEremainder(yaw + drag.dx() * TURN, 2 * Math.PI);
        pitch = Math.clamp(pitch - drag.dy() * TURN, -MOST_PITCH, MOST_PITCH);
        scene = new Scene(scene.view(), Rotor.turn(Vec.Z, Vec.X, yaw).times(Rotor.turn(Vec.Z, Vec.Y, pitch)), scene.seen());
        go();
    }

    /** A key pressed or let go of. */
    @Subscribe
    public void held(Hold hold) {
        String of = hold.address();
        if (of.equals(gui.address(AHEAD))) {
            ahead = hold.down();
        } else if (of.equals(gui.address(BACK))) {
            back = hold.down();
        } else if (of.equals(gui.address(LEFT))) {
            left = hold.down();
        } else if (of.equals(gui.address(RIGHT))) {
            right = hold.down();
        } else if (of.equals(gui.address(JUMP))) {
            jump = hold.down();
            jumps = hold.starts();
        }
        go();
    }

    /** Tells the world which way, if it is another way than it was last told. */
    private void go() {
        double f = (ahead ? 1 : 0) - (back ? 1 : 0);
        double r = (right ? 1 : 0) - (left ? 1 : 0);
        double k = f == 0 && r == 0 ? 0 : SPEED / Math.hypot(f, r);
        Going now = new Going((float) (k * (f * Math.sin(yaw) + r * Math.cos(yaw))),
                (float) (k * (f * Math.cos(yaw) - r * Math.sin(yaw))), jump, jumps);
        if (!now.equals(last)) {
            last = now;
            going.send(now);
        }
    }

    /** Where the world says the eye is. The line over it is written four times a second, and once they stand still. */
    @Subscribe
    public void seen(Seen s) {
        scene = new Scene(scene.view(), scene.turn(), s);
        if (s.rest() || s.at() - said > 250_000_000L) {
            said = s.at();
            Vec at = s.last();
            where.text(String.format(Locale.ROOT, "x %.2f  y %.2f  z %.2f%s", at.x(), at.y() - WorldLane.EYE, at.z(),
                    s.grounded() ? "" : "  in the air"));
        }
    }

    @Draw
    public static long draw(Scene s, Frame frame, Drawn out) {
        Seen seen = s.seen();
        // 0 is the first of the three steps, 2 the last.
        float along = 1 + (frame.monoNanos() - SLACK - seen.at()) / (float) WorldLane.STEP;
        along = Math.clamp(along, 0f, 2f);
        Vec from = along < 1 ? seen.first() : seen.second();
        Vec to = along < 1 ? seen.second() : seen.last();
        float t = along < 1 ? along : along - 1;
        WorldPane.camera(out, s.view(), s.turn(), from.x() + t * (to.x() - from.x()), from.y() + t * (to.y() - from.y()),
                from.z() + t * (to.z() - from.z()));
        return seen.rest() ? Frame.NEVER : frame.presentNanos();
    }

    @Override
    public void close() {
        pane.close();
    }
}
