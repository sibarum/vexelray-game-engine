package dev.vexelray.game.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a world is made of and what happens in it: the parts it knows, and its behaviours and systems in the order
 * they run. Loaded, not compiled in: a scene's or a script's records and behaviours are declared here when they are
 * loaded, and a running world takes new rules by being saved and restored under them ({@link World#restore}).
 *
 * <pre>{@code
 * Rules rules = Rules.builder()
 *         .part("position", Position.class)
 *         .part("velocity", Velocity.class)
 *         .part("door", Door.class)
 *         .behaviour(Door.class, new Doors())
 *         .system(Rules.with(Position.class, Velocity.class), (rows, step) -> { ... })
 *         .build();
 * }</pre>
 *
 * {@link Parent} and {@link Lasting} are always known.
 */
public final class Rules {

    /** Events a step hears by default before leaving the rest for the next one. */
    public static final int DEFAULT_MAX_DELIVERIES = 65_536;

    /** No parts but the engine's own, and nothing happens. */
    public static final Rules EMPTY = builder().build();

    /** One thing that runs in a step: a behaviour or a system, over the entities with all of {@code needs}. */
    record Rule(PartType[] needs, Behaviour<Record> behaviour, WorldSystem system) { }

    final PartType parent;
    final PartType lasting;
    final List<Rule> rules;
    private final int maxDeliveries;
    private final List<PartType> parts;
    private final Map<Class<?>, PartType> byClass;

    private Rules(Builder b) {
        this.maxDeliveries = b.maxDeliveries;
        this.parts = List.copyOf(b.parts);
        this.byClass = Map.copyOf(b.byClass);
        this.rules = List.copyOf(b.rules);
        this.parent = type(Parent.class);
        this.lasting = type(Lasting.class);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The parts an entity must have, for {@link Builder#system}. */
    @SafeVarargs
    public static List<Class<? extends Record>> with(Class<? extends Record>... parts) {
        return List.of(parts);
    }

    /** Every part known, the engine's own first, then in the order declared. */
    public List<PartType> parts() {
        return parts;
    }

    /** The most events one step hears. */
    public int maxDeliveries() {
        return maxDeliveries;
    }

    PartType type(Class<?> part) {
        return known(byClass, part);
    }

    private static PartType known(Map<Class<?>, PartType> byClass, Class<?> part) {
        PartType type = byClass.get(Objects.requireNonNull(part, "part"));
        if (type == null) {
            throw new IllegalArgumentException("no part is declared as " + part.getName()
                    + "; a world's parts are declared to its Rules");
        }
        return type;
    }

    /** Declares a world's rules, in order. A part is declared before what runs over it. */
    public static final class Builder {
        private final List<PartType> parts = new ArrayList<>();
        private final Map<Class<?>, PartType> byClass = new HashMap<>();
        private final List<Rule> rules = new ArrayList<>();
        private int maxDeliveries = DEFAULT_MAX_DELIVERIES;

        private Builder() {
            part("core.parent", Parent.class);
            part("core.lasting", Lasting.class);
        }

        /** Declares a part at version 1. {@code name} is what saves call it, so it outlives the record's own name. */
        public Builder part(String name, Class<? extends Record> type) {
            return part(name, type, 1, null);
        }

        /** Declares a part whose older versions differ from it only by the fields added since. */
        public Builder part(String name, Class<? extends Record> type, int version) {
            return part(name, type, version, null);
        }

        /** Declares a part, and how one from an older save is read. */
        public Builder part(String name, Class<? extends Record> type, int version, Upgrade upgrade) {
            Objects.requireNonNull(type, "type");
            if (byClass.containsKey(type) || parts.stream().anyMatch(p -> p.name().equals(name))) {
                throw new IllegalArgumentException("a part is declared once, by name and by record: " + name + ", "
                        + type.getName());
            }
            PartType part = new PartType(name, version, type, upgrade, parts.size());
            parts.add(part);
            byClass.put(type, part);
            return this;
        }

        /** Runs {@code behaviour} for every entity that has {@code part}, after everything declared before it. */
        @SuppressWarnings("unchecked")  // only ever handed the part it was declared with
        public <P extends Record> Builder behaviour(Class<P> part, Behaviour<P> behaviour) {
            rules.add(new Rule(new PartType[] {known(byClass, part)},
                    (Behaviour<Record>) Objects.requireNonNull(behaviour, "behaviour"), null));
            return this;
        }

        /** Runs {@code system} over every entity that has all of {@code parts}, after everything declared before it. */
        public Builder system(List<Class<? extends Record>> parts, WorldSystem system) {
            if (parts.isEmpty()) {
                throw new IllegalArgumentException("a system runs over the entities with some part; name one");
            }
            rules.add(new Rule(parts.stream().map(p -> known(byClass, p)).toArray(PartType[]::new), null,
                    Objects.requireNonNull(system, "system")));
            return this;
        }

        /** How many events a step hears before the rest wait for the next. */
        public Builder maxDeliveries(int most) {
            if (most < 1) {
                throw new IllegalArgumentException("a step must hear at least one event, not " + most);
            }
            this.maxDeliveries = most;
            return this;
        }

        public Rules build() {
            return new Rules(this);
        }
    }
}
