package dev.vexelray.game.render.pipeline;

/**
 * How large a picture is: a share of the frame, or a size of its own whatever the frame's.
 *
 * @param share of the frame's width and of its height; 0 for one with a size of its own
 */
public record Scale(double share, int width, int height) {

    public static final Scale FULL = of(1);
    public static final Scale HALF = of(0.5);

    public Scale {
        if (share == 0 ? width < 1 || height < 1 : !(share > 0 && share <= 4) || width != 0 || height != 0) {
            throw new IllegalArgumentException("a picture is a share of the frame above 0, or some pixels by some, not "
                    + share + ", " + width + " x " + height);
        }
    }

    /** A share of the frame's width and of its height, rounded up. */
    public static Scale of(double share) {
        return new Scale(share, 0, 0);
    }

    /** This many pixels, whatever the frame is: a shadow map. */
    public static Scale fixed(int width, int height) {
        return new Scale(0, width, height);
    }

    int width(int frame) {
        return share == 0 ? width : Math.max(1, (int) Math.ceil(frame * share));
    }

    int height(int frame) {
        return share == 0 ? height : Math.max(1, (int) Math.ceil(frame * share));
    }

    @Override
    public String toString() {
        return share == 0 ? width + " x " + height : share + " of the frame";
    }
}
