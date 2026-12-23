package dev.vexelray.game.render.pipeline;

import dev.vexelray.target.AttachmentFormat;

import java.util.Objects;

/**
 * What passes meet through, said and not held: one draws it and others, after it, read it. Two of one name are one picture, so
 * they must be alike.
 */
public record Picture(String name, AttachmentFormat format, Scale scale) {

    public Picture {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("a picture has a name");
        }
        Objects.requireNonNull(scale, "scale");
        if (format == AttachmentFormat.SWAPCHAIN || format == AttachmentFormat.DEPTH24_STENCIL8) {
            throw new IllegalArgumentException("the picture '" + name + "' cannot be " + format);
        }
        Objects.requireNonNull(format, "format");
    }

    /** One as large as the frame. */
    public Picture(String name, AttachmentFormat format) {
        this(name, format, Scale.FULL);
    }

    /** The same at another size. */
    public Picture at(Scale scale) {
        return new Picture(name, format, scale);
    }

    @Override
    public String toString() {
        return "'" + name + "' (" + format + ", " + scale + ")";
    }
}
