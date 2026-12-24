package dev.vexelray.game.pane;

import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.game.math.Rotor;
import dev.vexelray.game.render.Camera;
import dev.vexelray.gui.core.Drawn;
import dev.vexelray.gui.core.Gui;
import dev.vexelray.gui.core.Node;
import dev.vexelray.gui.core.TechniqueView;
import dev.vexelray.gui.widget.TechniquePane;

import java.util.List;
import java.util.function.Function;

/**
 * A world in a box of a vexelray-gui window: its techniques over one depth buffer, seen from one camera that the view's
 * {@code @Draw} moves. Whatever is put in {@link #node} is drawn over it.
 *
 * <pre>{@code
 * WorldPane pane = new WorldPane(gui, camera ->
 *         List.of(new WorldPipeline(shaders, tables, camera).standard().technique()));
 * // and in the view's asked half, in every frame:
 * WorldPane.camera(out, state.view(), state.turn(), x, y, z);
 * }</pre>
 *
 * Built and closed on the GUI thread, as every widget is.
 */
public final class WorldPane implements AutoCloseable {

    private final TechniqueView view;
    private final Node node;

    /** @param techniques what draws the world, in order, each made with the camera's numbers it is to read */
    public WorldPane(Gui gui, Function<Camera.Numbers, List<RenderTechnique>> techniques) {
        TechniqueView.Params params = new TechniqueView.Params();
        view = TechniqueView.of(params, techniques.apply(params::get)).depth(true);
        node = new TechniquePane(gui, view).node();
    }

    /** The box, to lay out like any other, and to put a HUD in. */
    public Node node() {
        return node;
    }

    /** What a view's drawn state holds, to move the camera of. */
    public TechniqueView view() {
        return view;
    }

    /** Sees this frame from a place. Allocates nothing, as an asked half must not. */
    public static void camera(Drawn out, TechniqueView view, Rotor turn, float x, float y, float z) {
        out.param(view, 0, turn.s());
        out.param(view, 1, turn.yz());
        out.param(view, 2, turn.zx());
        out.param(view, 3, turn.xy());
        out.param(view, 4, x);
        out.param(view, 5, y);
        out.param(view, 6, z);
    }

    @Override
    public void close() {
        view.close();
    }
}
