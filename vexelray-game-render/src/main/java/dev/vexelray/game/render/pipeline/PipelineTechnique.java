package dev.vexelray.game.render.pipeline;

import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.diag.Diagnostics;
import dev.vexelray.engine.FrameContext;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.TechniqueContext;
import dev.vexelray.engine.vulkan.VulkanTechniqueContext;
import dev.vexelray.target.AttachmentFormat;
import dev.vexelray.vulkan.present.ImagePass;
import dev.vexelray.vulkan.present.ImageSet;
import dev.vexelray.vulkan.present.PassImage;
import dev.vexelray.vulkan.present.Recorder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs a {@link Plan} as one technique: the passes with pictures of their own before the host's pass begins, the last ones in
 * it. The pictures are of its own making, one of each: they are used within a frame, and frames are drawn in turn.
 */
final class PipelineTechnique implements RenderTechnique {

    /** A step on a device. */
    private static final class Live {
        final Plan.Step step;
        /** Null for one into the host's target. */
        ImagePass pass;
        Pass.Drawing drawing;
        final PassFrame frame = new PassFrame();
        /** Bound once, so no frame makes one. */
        final Recorder recorder = (cmd, width, height) -> drawing.record(frame);

        Live(Plan.Step step) {
            this.step = step;
        }
    }

    /** What is as large as a frame, made again at another size. */
    private static final class Sized {
        final Map<String, PassImage> images = new HashMap<>();
        final ImagePass.Into[] into;
        final ImageSet[] read;
        final Deque<AutoCloseable> made = new ArrayDeque<>();
        final int width;
        final int height;
        long freeAt;

        Sized(int width, int height, int steps) {
            this.width = width;
            this.height = height;
            this.into = new ImagePass.Into[steps];
            this.read = new ImageSet[steps];
        }
    }

    private final Plan plan;
    private final List<String> names;
    private final Live[] steps;
    /** Everything made that lives as long as it is realised, the last made first. */
    private final Deque<AutoCloseable> made = new ArrayDeque<>();
    private final Map<Pass.Shared<?>, Pass.Shared.Live> shared = new IdentityHashMap<>();
    private final List<Pass.Shared.Live> told = new ArrayList<>();
    private final List<Sized> old = new ArrayList<>();
    private VulkanDevice device;
    private Sized sized;

    PipelineTechnique(Plan plan) {
        this.plan = plan;
        this.names = plan.steps().stream().filter(s -> !s.last()).map(s -> s.pass().name()).toList();
        this.steps = plan.steps().stream().map(Live::new).toArray(Live[]::new);
    }

    @Override
    public List<String> passes() {
        return names;
    }

    @Override
    public void realize(TechniqueContext ctx) {
        for (String name : plan.leftOut()) {
            Diagnostics.dropped("pipeline-pass:" + name, "the pass '" + name + "'",
                    "nothing in its pipeline reads what it draws, so it is not drawn; add the pass that does, or take it out");
        }
        device = ((VulkanTechniqueContext) ctx).device();
        for (Live live : steps) {
            if (!live.step.last()) {
                List<AttachmentFormat> colours = live.step.writes().stream().map(Picture::format)
                        .filter(f -> !f.isDepth()).toList();
                live.pass = keep(made, new ImagePass(device, colours, live.step.hasDepth()));
            }
        }
        sized = sized(Math.max(1, ctx.width()), Math.max(1, ctx.height()));
        for (int k = 0; k < steps.length; k++) {
            steps[k].drawing = keep(made, steps[k].step.pass().make(new Making(steps[k], sized.read[k], ctx)));
        }
    }

    private static <C extends AutoCloseable> C keep(Deque<AutoCloseable> made, C one) {
        made.push(one);
        return one;
    }

    private Sized sized(int width, int height) {
        Sized s = new Sized(width, height, steps.length);
        try {
            for (int k = 0; k < steps.length; k++) {
                Plan.Step step = steps[k].step;
                for (Picture p : step.writes()) {
                    if (!s.images.containsKey(p.name())) {
                        s.images.put(p.name(), keep(s.made, new PassImage(device, p.format(), p.scale().width(width),
                                p.scale().height(height))));
                    }
                }
                if (!step.last()) {
                    s.into[k] = keep(s.made, steps[k].pass.into(
                            step.writes().stream().map(p -> s.images.get(p.name())).toArray(PassImage[]::new)));
                }
                if (!step.reads().isEmpty()) {
                    s.read[k] = keep(s.made, new ImageSet(device, step.reads().stream()
                            .map(r -> new ImageSet.Read(s.images.get(r.picture().name()), r.smooth())).toList()));
                }
            }
            return s;
        } catch (RuntimeException e) {
            close(s.made);
            throw e;
        }
    }

    /** What a pass is told as it is made. */
    private final class Making implements PassContext {
        private final Live live;
        private final ImageSet read;
        private final TechniqueContext host;

        Making(Live live, ImageSet read, TechniqueContext host) {
            this.live = live;
            this.read = read;
            this.host = host;
        }

        @Override
        public VulkanDevice device() {
            return device;
        }

        @Override
        public long renderPass() {
            return live.pass == null ? host.renderPass() : live.pass.renderPass();
        }

        @Override
        public int colours() {
            return live.step.colours();
        }

        @Override
        public boolean hasDepth() {
            return live.pass == null ? host.hasDepth() : live.step.hasDepth();
        }

        @Override
        public long pictures() {
            return read == null ? 0 : read.layout();
        }

        @Override
        public boolean has(Picture picture) {
            return place(picture) >= 0;
        }

        @Override
        public int binding(Picture picture) {
            int at = place(picture);
            if (at < 0) {
                throw new IllegalArgumentException("the pass '" + live.step.pass().name() + "' has no " + picture
                        + " to read: it did not say it reads it, or nothing draws it");
            }
            return at;
        }

        private int place(Picture picture) {
            List<Read> reads = live.step.reads();
            for (int k = 0; k < reads.size(); k++) {
                if (reads.get(k).picture().equals(picture)) {
                    return k;
                }
            }
            return -1;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <L extends Pass.Shared.Live> L shared(Pass.Shared<L> asked) {
            L known = (L) shared.get(asked);
            if (known == null) {
                known = keep(made, asked.make(device));
                shared.put(asked, known);
                told.add(known);
            }
            return known;
        }
    }

    @Override
    public void prepare(FrameContext frame) {
        while (!old.isEmpty() && frame.frameIndex() >= old.getFirst().freeAt) {
            close(old.removeFirst().made);
        }
        int width = Math.max(1, frame.width());
        int height = Math.max(1, frame.height());
        if (width != sized.width || height != sized.height) {
            Sized next = sized(width, height);
            // One on its way may still draw with these.
            sized.freeAt = frame.frameIndex() + FrameContext.FRAMES_IN_FLIGHT;
            old.add(sized);
            sized = next;
        }
        for (int k = 0; k < told.size(); k++) {
            told.get(k).frame(frame);
        }
        for (int k = 0; k < names.size(); k++) {
            ImagePass.Into into = sized.into[k];
            say(k, frame, into.width(), into.height());
            into.record(frame.commandBuffer(), steps[k].step.kept(), steps[k].recorder);
            frame.passDone(k);
        }
    }

    @Override
    public void record(FrameContext frame) {
        for (int k = names.size(); k < steps.length; k++) {
            say(k, frame, frame.width(), frame.height());
            steps[k].drawing.record(steps[k].frame);
        }
    }

    private void say(int step, FrameContext frame, int width, int height) {
        PassFrame to = steps[step].frame;
        to.frame = frame;
        to.width = width;
        to.height = height;
        to.pictures = sized.read[step] == null ? 0 : sized.read[step].set();
    }

    @Override
    public void close() {
        close(made);
        shared.clear();
        told.clear();
        old.forEach(s -> close(s.made));
        old.clear();
        if (sized != null) {
            close(sized.made);
            sized = null;
        }
    }

    private static void close(Deque<AutoCloseable> made) {
        while (!made.isEmpty()) {
            try {
                made.pop().close();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
