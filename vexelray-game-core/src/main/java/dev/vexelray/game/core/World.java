package dev.vexelray.game.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;

import sibarum.atchung.Committer;
import sibarum.atchung.State;
import sibarum.kronometer.Dur;

/**
 * The world: its entities as data, stepped, with each finished step published as a {@link Snapshot}.
 *
 * <p>A world is a plain object confined to one thread, the world lane's. It names no framework or runtime type, so
 * whichever part holds it (a framework {@code @Component}, a runtime {@code @Daemon}, a test) is a thin adapter
 * (architecture.md, <em>The runtime underneath</em>). What drives its steps from a fixed rate is {@link WorldSteps}.
 *
 * <h2>A step</h2>
 *
 * {@link #step(Dur)} runs, in this order:
 * <ol>
 *   <li><b>Steps.</b> Every entity alive when the step began has its {@link Behaviour#step} called once, in id order.
 *       One ended by an earlier entity in the same step is skipped. One spawned during the step waits for the
 *       next.</li>
 *   <li><b>Events.</b> Every event sent and not yet heard, from outside ({@link #post}) or by an entity, is heard by
 *       its entity in the order it was sent, and the events those send are heard after them in the same step. A step
 *       hears at most {@link #maxDeliveries} of them, so a loop of entities answering each other cannot hold the step
 *       for ever; what is left is heard first in the next step and counted ({@link Snapshot#deferred}).</li>
 *   <li><b>Ends.</b> The slots of entities ended during the step are freed for reuse.</li>
 *   <li><b>Publish.</b> The step's snapshot is committed to {@link #snapshots()}.</li>
 * </ol>
 * Nothing else is ordered by anything but the calls themselves, so the same spawns, posts and steps give the same
 * snapshots on every run.
 *
 * <p>A behaviour that throws ends the step there, and the world refuses every step after it: its entities are part
 * way through one, and no snapshot could say which.
 */
public final class World {

    /** Events a step hears by default before leaving the rest for the next one. */
    public static final int DEFAULT_MAX_DELIVERIES = 65_536;

    private final int maxDeliveries;
    private final List<Slot> slots = new ArrayList<>();
    private final PriorityQueue<Integer> free = new PriorityQueue<>();
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final List<Live<?>> endedThisStep = new ArrayList<>();
    private final State<Snapshot> snapshots;
    private final Committer<Snapshot, Snapshot> publish;

    private long step;
    private Dur time = Dur.ZERO;
    private boolean stepping;
    private RuntimeException broken;

    private World(int maxDeliveries) {
        if (maxDeliveries < 1) {
            throw new IllegalArgumentException("a step must hear at least one event, not " + maxDeliveries);
        }
        this.maxDeliveries = maxDeliveries;
        State.Builder<Snapshot> builder = State.of(Snapshot.EMPTY);
        this.publish = builder.mutation("step", (previous, next) -> next);
        this.snapshots = builder.build();
    }

    /** An empty world that hears up to {@link #DEFAULT_MAX_DELIVERIES} events a step. */
    public static World create() {
        return new World(DEFAULT_MAX_DELIVERIES);
    }

    /** An empty world that hears up to {@code maxDeliveries} events a step. */
    public static World create(int maxDeliveries) {
        return new World(maxDeliveries);
    }

    // ------------------------------------------------------------------ between steps

    /**
     * Makes an entity. It can hear events at once and first steps in the next step. Called between steps; an entity
     * spawns another through its {@link Act}.
     */
    public <S> EntityId spawn(Behaviour<S> behaviour, S state) {
        requireBetweenSteps("spawn");
        return add(behaviour, state);
    }

    /** Sends an event from outside the world (input, a loaded region): heard in the next step, before any sent in it. */
    public void post(EntityId to, Object event) {
        requireBetweenSteps("post");
        enqueue(to, event);
    }

    /** Ends an entity from outside the world; its slot is free at once. Ending one already ended does nothing. */
    public void destroy(EntityId id) {
        requireBetweenSteps("destroy");
        Live<?> live = live(id);
        if (live != null) {
            live.ended = true;
            release(live);
        }
    }

    /** Whether {@code id} names an entity that has not ended. */
    public boolean alive(EntityId id) {
        return live(id) != null;
    }

    // ------------------------------------------------------------------ the step

    /**
     * Runs one step covering {@code dt} of world time, and publishes its snapshot. See the class for the order.
     *
     * @return the snapshot it published
     * @throws IllegalStateException if called from inside a step, or after a behaviour threw
     */
    public Snapshot step(Dur dt) {
        Objects.requireNonNull(dt, "dt");
        if (dt.isNegative()) {
            throw new IllegalArgumentException("a step cannot cover negative time: " + dt);
        }
        requireBetweenSteps("step");
        stepping = true;
        try {
            step++;
            time = time.plus(dt);
            runSteps(dt);
            Snapshot snapshot = hearEvents(dt);
            for (Live<?> ended : endedThisStep) {
                release(ended);
            }
            endedThisStep.clear();
            snapshots.commit(publish, snapshot);
            return snapshot;
        } catch (RuntimeException e) {
            broken = e;
            throw e;
        } finally {
            stepping = false;
        }
    }

    private void runSteps(Dur dt) {
        // The entities alive as the step began, in id order: those spawned while it runs wait for the next.
        List<Live<?>> due = new ArrayList<>();
        for (Slot slot : slots) {
            if (slot.live != null && !slot.live.ended) {
                due.add(slot.live);
            }
        }
        for (Live<?> live : due) {
            if (!live.ended) {
                live.run(this, dt, null, true);
            }
        }
    }

    private Snapshot hearEvents(Dur dt) {
        int delivered = 0;
        int dropped = 0;
        while (delivered < maxDeliveries && !events.isEmpty()) {
            Event event = events.poll();
            Live<?> live = live(event.to());
            if (live == null) {
                dropped++;
                continue;
            }
            live.run(this, dt, event.event(), false);
            delivered++;
        }
        List<Snapshot.Entity> entities = new ArrayList<>();
        for (Slot slot : slots) {
            Live<?> live = slot.live;
            if (live != null && !live.ended) {
                entities.add(new Snapshot.Entity(live.id, live.state));
            }
        }
        return new Snapshot(step, time, entities, delivered, dropped, events.size());
    }

    // ------------------------------------------------------------------ reading

    /** The published snapshots: one producer, the world; read from any thread, lock-free (atchung's {@link State}). */
    public State<Snapshot> snapshots() {
        return snapshots;
    }

    /** The newest published snapshot. */
    public Snapshot snapshot() {
        return snapshots.value();
    }

    /** Steps run so far. */
    public long steps() {
        return step;
    }

    /** The world's time: the sum of every step's {@code dt}. */
    public Dur time() {
        return time;
    }

    /** Events sent and not yet heard. */
    public int pendingEvents() {
        return events.size();
    }

    /** The most events one step hears. */
    public int maxDeliveries() {
        return maxDeliveries;
    }

    // ------------------------------------------------------------------ the table

    private <S> EntityId add(Behaviour<S> behaviour, S state) {
        Objects.requireNonNull(behaviour, "behaviour");
        Objects.requireNonNull(state, "an entity's state is never null; give it a value that says empty");
        Slot slot;
        int index;
        if (free.isEmpty()) {
            index = slots.size();
            slot = new Slot();
            slots.add(slot);
        } else {
            index = free.poll();
            slot = slots.get(index);
        }
        Live<S> live = new Live<>(new EntityId(index, slot.generation), behaviour, state);
        slot.live = live;
        return live.id;
    }

    private Live<?> live(EntityId id) {
        Objects.requireNonNull(id, "id");
        if (id.slot() >= slots.size()) {
            return null;
        }
        Live<?> live = slots.get(id.slot()).live;
        return live != null && !live.ended && live.id.equals(id) ? live : null;
    }

    private void release(Live<?> live) {
        Slot slot = slots.get(live.id.slot());
        if (slot.live == live) {
            slot.live = null;
            slot.generation++;
            free.add(live.id.slot());
        }
    }

    private void enqueue(EntityId to, Object event) {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(event, "event");
        events.add(new Event(to, event));
    }

    private void requireBetweenSteps(String what) {
        if (broken != null) {
            throw new IllegalStateException("the world stopped at step " + step + ", where a behaviour threw: "
                    + broken, broken);
        }
        if (stepping) {
            throw new IllegalStateException("cannot " + what + " from inside a step; an entity does it through its Act");
        }
    }

    private static final class Slot {
        int generation;
        Live<?> live;
    }

    private record Event(EntityId to, Object event) { }

    /** One entity: its id, its behaviour and its state. */
    private static final class Live<S> {
        final EntityId id;
        final Behaviour<S> behaviour;
        S state;
        boolean ended;

        Live(EntityId id, Behaviour<S> behaviour, S state) {
            this.id = id;
            this.behaviour = behaviour;
            this.state = state;
        }

        void run(World world, Dur dt, Object event, boolean step) {
            Acting act = world.new Acting(this, dt);
            try {
                S next = step ? behaviour.step(state, act) : behaviour.hear(state, event, act);
                if (next == null) {
                    throw new IllegalStateException("entity " + id + "'s behaviour " + behaviour.getClass().getName()
                            + " returned a null state from " + (step ? "step" : "hear " + event));
                }
                state = next;
            } finally {
                act.valid = false;
            }
        }
    }

    /** The {@link Act} one behaviour call is handed, and only that call. */
    private final class Acting implements Act {
        private final Live<?> self;
        private final Dur dt;
        boolean valid = true;

        Acting(Live<?> self, Dur dt) {
            this.self = self;
            this.dt = dt;
        }

        @Override
        public EntityId self() {
            check();
            return self.id;
        }

        @Override
        public long step() {
            check();
            return step;
        }

        @Override
        public Dur time() {
            check();
            return time;
        }

        @Override
        public Dur dt() {
            check();
            return dt;
        }

        @Override
        public void send(EntityId to, Object event) {
            check();
            enqueue(to, event);
        }

        @Override
        public <S> EntityId spawn(Behaviour<S> behaviour, S state) {
            check();
            return add(behaviour, state);
        }

        @Override
        public void destroy(EntityId id) {
            check();
            Live<?> live = live(id);
            if (live != null) {
                live.ended = true;
                endedThisStep.add(live);
            }
        }

        private void check() {
            if (!valid) {
                throw new IllegalStateException("an Act is valid only during the behaviour call it was handed to"
                        + " (entity " + self.id + ")");
            }
        }
    }
}
