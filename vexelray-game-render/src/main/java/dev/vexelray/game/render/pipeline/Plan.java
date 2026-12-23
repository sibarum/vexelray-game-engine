package dev.vexelray.game.render.pipeline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A {@link Pipeline} that has been checked: what is drawn of it, in order, each pass with what it finds.
 *
 * @param steps   those with pictures of their own, then those into the host's target
 * @param leftOut the names of the passes whose pictures nothing reads, so nothing draws
 */
public record Plan(List<Step> steps, List<String> leftOut) {

    /**
     * A pass in its place.
     *
     * @param reads  what is there of what it reads
     * @param writes what it draws, the colours first and then the depth
     * @param kept   by a bit for each of {@code writes}, those something drew before it in the frame
     */
    public record Step(Pass pass, List<Read> reads, List<Picture> writes, int kept) {

        /** Whether it draws into the host's target. */
        public boolean last() {
            return writes.isEmpty();
        }

        public boolean hasDepth() {
            return !last() && writes.getLast().format().isDepth();
        }

        public int colours() {
            return last() ? 1 : writes.size() - (hasDepth() ? 1 : 0);
        }
    }

    public Plan {
        steps = List.copyOf(steps);
        leftOut = List.copyOf(leftOut);
    }

    static Plan of(List<Pass> passes) {
        names(passes);
        pictures(passes);
        List<String> leftOut = new ArrayList<>();
        List<Pass> drawn = drawn(passes, leftOut);

        List<Step> steps = new ArrayList<>();
        Set<String> there = new HashSet<>();
        String last = null;
        for (int k = 0; k < drawn.size(); k++) {
            Pass pass = drawn.get(k);
            List<Read> reads = new ArrayList<>();
            for (Read read : pass.reads()) {
                String picture = read.picture().name();
                if (there.contains(picture)) {
                    reads.add(read);
                    continue;
                }
                String later = writer(passes.subList(passes.indexOf(pass) + 1, passes.size()), picture);
                if (later != null) {
                    throw wrong(pass, "reads '" + picture + "', which is not drawn until '" + later + "', after it");
                }
                if (read.needed()) {
                    throw wrong(pass, "reads '" + picture + "', which nothing draws");
                }
            }
            if (pass.writes().isEmpty()) {
                last = pass.name();
            } else if (last != null) {
                throw wrong(pass, "draws " + pass.writes().getFirst().picture() + " after '" + last
                        + "', which draws into the host's target: those are the last");
            }
            List<Picture> writes = new ArrayList<>();
            Picture depth = null;
            int kept = 0;
            for (Write write : pass.writes()) {
                if (write.picture().format().isDepth()) {
                    depth = write.picture();
                } else {
                    writes.add(write.picture());
                }
                if (!write.over() && there.contains(write.picture().name())) {
                    throw wrong(pass, "begins '" + write.picture().name() + "', which '"
                            + writer(drawn.subList(0, k), write.picture().name())
                            + "' has drawn: one that adds to it says so, by Write.over");
                }
            }
            if (depth != null) {
                writes.add(depth);
            }
            for (int w = 0; w < writes.size(); w++) {
                kept |= there.contains(writes.get(w).name()) ? 1 << w : 0;
            }
            writes.forEach(w -> there.add(w.name()));
            steps.add(new Step(pass, List.copyOf(reads), List.copyOf(writes), kept));
        }
        if (last == null) {
            throw new IllegalArgumentException("no pass draws into the host's target, by writing nothing, so nothing is "
                    + "seen of " + passes.stream().map(Pass::name).toList());
        }
        return new Plan(steps, leftOut);
    }

    private static void names(List<Pass> passes) {
        Set<String> names = new HashSet<>();
        for (Pass pass : passes) {
            if (pass.name() == null || pass.name().isBlank()) {
                throw new IllegalArgumentException("a pass has a name: " + pass);
            }
            if (!names.add(pass.name())) {
                throw new IllegalArgumentException("two passes are named '" + pass.name() + "'");
            }
        }
    }

    /** One picture is alike wherever it is named, and one pass's are drawn together and not read meanwhile. */
    private static void pictures(List<Pass> passes) {
        Map<String, Picture> known = new HashMap<>();
        Map<String, String> from = new HashMap<>();
        for (Pass pass : passes) {
            Set<String> own = new HashSet<>();
            Picture first = null;
            int depths = 0;
            for (Write write : pass.writes()) {
                Picture picture = write.picture();
                same(known, from, pass, picture);
                if (!own.add(picture.name())) {
                    throw wrong(pass, "draws '" + picture.name() + "' twice");
                }
                depths += picture.format().isDepth() ? 1 : 0;
                if (first != null && !first.scale().equals(picture.scale())) {
                    throw wrong(pass, "draws " + first + " and " + picture + ", which are not of one size");
                }
                first = first == null ? picture : first;
            }
            if (depths > 1) {
                throw wrong(pass, "draws two depths");
            }
            Set<String> asked = new HashSet<>();
            for (Read read : pass.reads()) {
                same(known, from, pass, read.picture());
                if (own.contains(read.picture().name())) {
                    throw wrong(pass, "reads '" + read.picture().name() + "' while it draws it");
                }
                if (!asked.add(read.picture().name())) {
                    throw wrong(pass, "reads '" + read.picture().name() + "' twice");
                }
            }
        }
    }

    private static void same(Map<String, Picture> known, Map<String, String> from, Pass pass, Picture picture) {
        Picture other = known.putIfAbsent(picture.name(), picture);
        if (other == null) {
            from.put(picture.name(), pass.name());
        } else if (!other.equals(picture)) {
            throw wrong(pass, "has " + picture + ", which is " + other + " to '" + from.get(picture.name()) + "'");
        }
    }

    /** From the last back, those that draw something wanted after them. What a pass draws over is wanted by it. */
    private static List<Pass> drawn(List<Pass> passes, List<String> leftOut) {
        List<Pass> drawn = new ArrayList<>();
        Set<String> wanted = new HashSet<>();
        for (Pass pass : passes.reversed()) {
            if (!pass.writes().isEmpty() && pass.writes().stream().noneMatch(w -> wanted.contains(w.picture().name()))) {
                leftOut.addFirst(pass.name());
                continue;
            }
            drawn.addFirst(pass);
            for (Write write : pass.writes()) {
                if (write.over()) {
                    wanted.add(write.picture().name());
                }
            }
            pass.reads().forEach(r -> wanted.add(r.picture().name()));
        }
        return drawn;
    }

    private static String writer(List<Pass> passes, String picture) {
        for (Pass pass : passes) {
            for (Write write : pass.writes()) {
                if (write.picture().name().equals(picture)) {
                    return pass.name();
                }
            }
        }
        return null;
    }

    private static IllegalArgumentException wrong(Pass pass, String what) {
        return new IllegalArgumentException("the pass '" + pass.name() + "' " + what);
    }
}
