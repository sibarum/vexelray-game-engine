package dev.vexelray.game.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.random.RandomGenerator;

import sibarum.atchung.Committer;
import sibarum.atchung.State;
import sibarum.kronometer.Dur;

/**
 * The world: its entities as data, stepped, with each finished step published as a {@link Snapshot}.
 *
 * <p>An entity is an id and a set of parts, each a record its {@link Rules} declare. The author sees records; the
 * world keeps entities with the same parts in one table, a packed column per field, which is what a
 * {@link WorldSystem} loops over and what a snapshot shares.
 *
 * <p>A world is a plain object confined to one thread, the world lane's. It names no framework or runtime type, so
 * whichever part holds it (a framework {@code @Component}, a runtime {@code @Daemon}, a test) is a thin adapter
 * (architecture.md, <em>The runtime underneath</em>). What drives its steps from a fixed rate is {@link WorldSteps}.
 *
 * <h2>A step</h2>
 *
 * {@link #step(Dur)} runs, in this order:
 * <ol>
 *   <li><b>Rules.</b> Each behaviour and system runs in the order declared. A behaviour is called for every entity
 *       with its part in id order, and sees what those before it did. One ended earlier in the step is skipped. One
 *       spawned enters its table when all the rules have run, so it waits for the next step.</li>
 *   <li><b>Events.</b> Every event sent and not yet heard, from outside ({@link #post}) or from inside, is heard by
 *       each behaviour of its entity, in the order it was sent, and the events those send are heard after them in the
 *       same step. A step hears at most {@link Rules#maxDeliveries} of them, so a loop of entities answering each
 *       other cannot hold the step for ever; what is left is heard first in the next step and counted
 *       ({@link Snapshot#deferred}).</li>
 *   <li><b>Ends.</b> The slots of entities ended during the step are freed for reuse.</li>
 *   <li><b>Publish.</b> The step's snapshot is committed to {@link #snapshots()}.</li>
 * </ol>
 * Nothing else is ordered by anything but the calls themselves, and random numbers are the world's own, so the same
 * start, posts and steps give the same snapshots on every run.
 *
 * <p>A rule that throws ends the step there, and the world refuses every step after it: its entities are part way
 * through one, and no snapshot could say which.
 */
public final class World {

    private final Rules rules;
    private final List<Slot> slots = new ArrayList<>();
    private final PriorityQueue<Integer> free = new PriorityQueue<>();
    /** By their parts' places in the rules: an order that does not depend on which came first. */
    private final TreeMap<int[], Table> tables = new TreeMap<>(Arrays::compare);
    private final Map<Lasting, EntityId> lasting = new HashMap<>();
    private final ArrayDeque<Save.Sent> events = new ArrayDeque<>();
    private final List<Integer> births = new ArrayList<>();
    private final List<Integer> endedThisStep = new ArrayList<>();
    /** Ended while a system holds its table's arrays, so their rows go when it returns. */
    private final List<Slot> endedInSystem = new ArrayList<>();
    private final State<Snapshot> snapshots;
    private final Committer<Snapshot, Snapshot> publish;

    private long step;
    private Dur time = Dur.ZERO;
    private long random;
    private boolean stepping;
    private boolean runningRules;
    private boolean inSystem;
    private Throwable broken;

    private World(Rules rules, long random, Save save) {
        this.rules = Objects.requireNonNull(rules, "rules");
        this.random = random;
        Snapshot first = save == null ? Snapshot.EMPTY : load(save);
        State.Builder<Snapshot> builder = State.of(first);
        this.publish = builder.mutation("step", (previous, next) -> next);
        this.snapshots = builder.build();
    }

    /** An empty world under {@code rules}, its random numbers seeded with 0. */
    public static World create(Rules rules) {
        return create(rules, 0);
    }

    /** An empty world under {@code rules}. */
    public static World create(Rules rules, long seed) {
        return new World(rules, seed, null);
    }

    /**
     * A world that goes on from {@code save}. Under the rules it was saved with, it steps to the same snapshots. Under
     * newer ones, each part is found by its name and read forward to its version: every field kept and the new ones
     * zero, or as the part's {@link Upgrade} says. This is also how a running world takes a reloaded script's rules.
     *
     * @throws IllegalArgumentException if the save has a part the rules do not, or a newer version of one, or one that
     *                                  cannot be read forward
     */
    public static World restore(Rules rules, Save save) {
        return new World(rules, save.random(), save);
    }

    // ------------------------------------------------------------------ between steps

    /** The rules it runs under. */
    public Rules rules() {
        return rules;
    }

    /**
     * Makes an entity of these parts, each of a different declared type. It can hear events at once and first steps in
     * the next step. Called between steps; an entity spawns another through its {@link Act}.
     */
    public EntityId spawn(Record... parts) {
        requireBetweenSteps("spawn");
        return add(parts);
    }

    /** Gives an entity a part from outside the world, or replaces the one it has: an editor, a loaded region. */
    public void set(EntityId id, Record part) {
        requireBetweenSteps("set");
        put(require(id), part);
    }

    /** Takes a part off an entity from outside the world, if it has it. */
    public void remove(EntityId id, Class<? extends Record> part) {
        requireBetweenSteps("remove");
        take(require(id), rules.type(part));
    }

    /** Sends an event from outside the world (input, a loaded region): heard in the next step, before any sent in it. */
    public void post(EntityId to, Object event) {
        requireBetweenSteps("post");
        events.add(new Save.Sent(to, event));
    }

    /**
     * Ends an entity from outside the world, and everything whose {@link Parent} it is; their slots are free at once.
     * Ending one already ended does nothing.
     */
    public void destroy(EntityId id) {
        requireBetweenSteps("destroy");
        end(id);
        releaseEnded();
    }

    /** Everything needed to go on from here. It shares the world's columns, so it is cheap to make. */
    public Save save() {
        requireBetweenSteps("save");
        Snapshot last = snapshots.value();
        return new Save(new Snapshot(step, time, freeze(), last.delivered(), last.dropped(), last.deferred()), random,
                slots.stream().map(s -> s.generation).toList(), List.copyOf(events));
    }

    // ------------------------------------------------------------------ the step

    /**
     * Runs one step covering {@code dt} of world time, and publishes its snapshot. See the class for the order.
     *
     * @return the snapshot it published
     * @throws IllegalStateException if called from inside a step, or after a rule threw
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
            runRules(dt);
            Snapshot snapshot = hearEvents(dt);
            releaseEnded();
            snapshots.commit(publish, snapshot);
            return snapshot;
        } catch (RuntimeException | Error e) {
            broken = e;
            throw e;
        } finally {
            stepping = false;
        }
    }

    private void runRules(Dur dt) {
        runningRules = true;
        try {
            for (Rules.Rule rule : rules.rules) {
                if (rule.system() != null) {
                    runSystem(rule, dt);
                } else {
                    runBehaviour(rule, dt);
                }
            }
        } finally {
            runningRules = false;
        }
        for (int slot : births) {
            if (slots.get(slot).alive) {
                place(slot);
            }
        }
        births.clear();
    }

    private void runBehaviour(Rules.Rule rule, Dur dt) {
        // Those with the part as this rule's turn comes; what it does may take the part from one or give it to one.
        PartType part = rule.needs()[0];
        int[] due = new int[slots.size()];
        int count = 0;
        for (int i = 0; i < due.length; i++) {
            if (slots.get(i).holds(part)) {
                due[count++] = i;
            }
        }
        for (int i = 0; i < count; i++) {
            if (slots.get(due[i]).holds(part)) {
                call(rule, due[i], dt, null);
            }
        }
    }

    private void runSystem(Rules.Rule rule, Dur dt) {
        for (Table table : tables.values()) {
            if (table.size == 0 || !Arrays.stream(rule.needs()).allMatch(p -> table.find(p) >= 0)) {
                continue;
            }
            Rows rows = new Rows(table, rules);
            Inside inside = new Inside(dt);
            inSystem = true;
            try {
                rule.system().run(rows, inside);
            } finally {
                rows.end();
                inside.valid = false;
                inSystem = false;
            }
            for (Slot ended : endedInSystem) {
                evict(ended);
            }
            endedInSystem.clear();
        }
    }

    private void call(Rules.Rule rule, int slot, Dur dt, Object event) {
        Slot self = slots.get(slot);
        PartType type = rule.needs()[0];
        Acting act = new Acting(self.id(slot), type, dt);
        Record part = self.table.read(self.table.find(type), self.row);
        Record next;
        try {
            next = event == null ? rule.behaviour().step(part, act) : rule.behaviour().hear(part, event, act);
        } finally {
            act.valid = false;
        }
        if (next == null) {
            throw new IllegalStateException("entity " + self.id(slot) + "'s behaviour "
                    + rule.behaviour().getClass().getName() + " returned a null " + type.name() + " from "
                    + (event == null ? "step" : "hear " + event));
        }
        if (next != part && self.holds(type)) {
            put(slot, next);
        }
    }

    private Snapshot hearEvents(Dur dt) {
        int delivered = 0;
        int dropped = 0;
        while (delivered < rules.maxDeliveries() && !events.isEmpty()) {
            Save.Sent sent = events.poll();
            if (!alive(sent.to())) {
                dropped++;
                continue;
            }
            int slot = sent.to().slot();
            for (Rules.Rule rule : rules.rules) {
                if (rule.behaviour() != null && slots.get(slot).holds(rule.needs()[0])) {
                    call(rule, slot, dt, sent.event());
                }
            }
            delivered++;
        }
        return new Snapshot(step, time, freeze(), delivered, dropped, events.size());
    }

    // ------------------------------------------------------------------ reading

    /** Whether {@code id} names an entity that has not ended. */
    public boolean alive(EntityId id) {
        Objects.requireNonNull(id, "id");
        return id.slot() < slots.size() && slots.get(id.slot()).alive
                && slots.get(id.slot()).generation == id.generation();
    }

    /** An entity's part as it is now, if it is alive and has one. */
    public <P extends Record> Optional<P> get(EntityId id, Class<P> part) {
        PartType type = rules.type(part);
        return alive(id) ? Optional.ofNullable(part.cast(read(id.slot(), type))) : Optional.empty();
    }

    /** The entity with this lasting id, if it is in the world. */
    public Optional<EntityId> find(Lasting id) {
        return Optional.ofNullable(lasting.get(Objects.requireNonNull(id, "id")));
    }

    /** The published snapshots: one producer, the world; read from any thread, lock-free (atchung's {@link State}). */
    public State<Snapshot> snapshots() {
        return snapshots;
    }

    /** The newest published snapshot. A restored world's first is what it was restored from. */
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

    // ------------------------------------------------------------------ entities and their parts

    private EntityId add(Record... parts) {
        Record[] sorted = parts.clone();
        for (Record part : sorted) {
            rules.type(Objects.requireNonNull(part, "an entity's part is never null").getClass());
        }
        Arrays.sort(sorted, Comparator.comparingInt(p -> rules.type(p.getClass()).index));
        for (int p = 1; p < sorted.length; p++) {
            if (sorted[p].getClass() == sorted[p - 1].getClass()) {
                throw new IllegalArgumentException("an entity has one part of a kind, not two "
                        + sorted[p].getClass().getName());
            }
        }
        // Everything that can refuse it comes before it takes a slot.
        for (Record part : sorted) {
            if (part instanceof Parent parent) {
                requireParent(parent);
            } else if (part instanceof Lasting id) {
                requireUnused(id);
            }
        }
        int at;
        if (free.isEmpty()) {
            at = slots.size();
            slots.add(new Slot());
        } else {
            at = free.poll();
        }
        Slot slot = slots.get(at);
        slot.alive = true;
        slot.birth = sorted;
        for (Record part : sorted) {
            link(at, part);
        }
        if (runningRules) {
            births.add(at);
        } else {
            place(at);
        }
        return slot.id(at);
    }

    private void place(int at) {
        Slot slot = slots.get(at);
        Record[] parts = slot.birth;
        slot.birth = null;
        slot.table = table(Arrays.stream(parts).map(p -> rules.type(p.getClass())).toArray(PartType[]::new));
        slot.row = slot.table.add(slot.id(at));
        for (int p = 0; p < parts.length; p++) {
            slot.table.write(p, slot.row, parts[p]);
        }
    }

    private Record read(int at, PartType type) {
        Slot slot = slots.get(at);
        if (slot.birth != null) {
            for (Record part : slot.birth) {
                if (part.getClass() == type.type()) {
                    return part;
                }
            }
            return null;
        }
        int p = slot.table.find(type);
        return p < 0 ? null : slot.table.read(p, slot.row);
    }

    private void put(int at, Record part) {
        PartType type = rules.type(Objects.requireNonNull(part, "part").getClass());
        Record old = type == rules.parent || type == rules.lasting ? read(at, type) : null;
        if (part.equals(old)) {
            return;
        }
        if (part instanceof Parent parent) {
            requireParent(parent);
            for (EntityId up = parent.of(); up != null; up = parentOf(up.slot())) {
                if (up.slot() == at) {
                    throw new IllegalArgumentException("entity " + up + " would hang on itself, through "
                            + parent.of());
                }
            }
        } else if (part instanceof Lasting id) {
            if (old != null) {
                throw new IllegalArgumentException("a lasting id is given once and never changes: " + old);
            }
            requireUnused(id);
        }
        Slot slot = slots.get(at);
        if (slot.table.find(type) < 0) {
            PartType[] more = Arrays.copyOf(slot.table.parts, slot.table.parts.length + 1);
            more[more.length - 1] = type;
            Arrays.sort(more, Comparator.comparingInt(p -> p.index));
            move(at, table(more));
        }
        if (old != null) {
            unlink(at, old);
        }
        slot.table.write(slot.table.find(type), slot.row, part);
        link(at, part);
    }

    private void take(int at, PartType type) {
        Slot slot = slots.get(at);
        if (slot.table.find(type) < 0) {
            return;
        }
        if (type == rules.lasting) {
            throw new IllegalArgumentException("a lasting id is given once and stays");
        }
        if (type == rules.parent) {
            unlink(at, read(at, type));
        }
        move(at, table(Arrays.stream(slot.table.parts).filter(p -> p != type).toArray(PartType[]::new)));
    }

    private void end(EntityId id) {
        if (!alive(id)) {
            return;
        }
        ArrayDeque<Integer> ending = new ArrayDeque<>(List.of(id.slot()));
        while (!ending.isEmpty()) {
            int at = ending.poll();
            Slot slot = slots.get(at);
            if (slot.children != null) {
                ending.addAll(slot.children);
            }
            for (PartType type : new PartType[] {rules.parent, rules.lasting}) {
                Record part = read(at, type);
                if (part != null) {
                    unlink(at, part);
                }
            }
            slot.alive = false;
            slot.birth = null;
            endedThisStep.add(at);
            if (slot.table != null) {
                if (inSystem) {
                    endedInSystem.add(slot);
                } else {
                    evict(slot);
                }
            }
        }
    }

    private void releaseEnded() {
        for (int at : endedThisStep) {
            slots.get(at).generation++;
            free.add(at);
        }
        endedThisStep.clear();
    }

    // ------------------------------------------------------------------ parents and lasting ids

    private void requireParent(Parent parent) {
        if (!alive(parent.of())) {
            throw new IllegalArgumentException("a parent must be alive: " + parent.of());
        }
    }

    private void requireUnused(Lasting id) {
        if (lasting.containsKey(id)) {
            throw new IllegalArgumentException("lasting id " + id + " is entity " + lasting.get(id) + "'s");
        }
    }

    private EntityId parentOf(int at) {
        return read(at, rules.parent) instanceof Parent parent ? parent.of() : null;
    }

    private void link(int at, Record part) {
        if (part instanceof Parent parent) {
            Slot of = slots.get(parent.of().slot());
            if (of.children == null) {
                of.children = new TreeSet<>();
            }
            of.children.add(at);
        } else if (part instanceof Lasting id) {
            lasting.put(id, slots.get(at).id(at));
        }
    }

    private void unlink(int at, Record part) {
        if (part instanceof Parent parent) {
            Slot of = slots.get(parent.of().slot());
            of.children.remove(at);
            if (of.children.isEmpty()) {
                of.children = null;
            }
        } else if (part instanceof Lasting id) {
            lasting.remove(id);
        }
    }

    // ------------------------------------------------------------------ tables

    private Table table(PartType[] parts) {
        return tables.computeIfAbsent(Arrays.stream(parts).mapToInt(p -> p.index).toArray(), key -> new Table(parts));
    }

    private void move(int at, Table to) {
        Slot slot = slots.get(at);
        Table from = slot.table;
        int row = to.add(slot.id(at));
        for (int p = 0; p < to.parts.length; p++) {
            int q = from.find(to.parts[p]);
            for (int f = 0; q >= 0 && f < to.cells[p].length; f++) {
                to.cells[p][f].copyRow(from.cells[q][f], slot.row, row);
            }
        }
        evict(slot);
        slot.table = to;
        slot.row = row;
    }

    /** Takes an entity's row out of its table, and tells the one that fills its place. */
    private void evict(Slot slot) {
        Table table = slot.table;
        table.remove(slot.row);
        if (slot.row < table.size) {
            slots.get(table.id(slot.row).slot()).row = slot.row;
        }
        slot.table = null;
    }

    private List<Snapshot.Table> freeze() {
        List<Snapshot.Table> frozen = new ArrayList<>();
        for (Table table : tables.values()) {
            if (table.size > 0) {
                frozen.add(table.freeze());
            }
        }
        return frozen;
    }

    // ------------------------------------------------------------------ restoring

    private Snapshot load(Save save) {
        Snapshot from = save.snapshot();
        step = from.step();
        time = from.time();
        for (int generation : save.generations()) {
            Slot slot = new Slot();
            slot.generation = generation;
            slots.add(slot);
        }
        for (Snapshot.Table table : from.tables()) {
            load(table);
        }
        for (int at = 0; at < slots.size(); at++) {
            if (!slots.get(at).alive) {
                free.add(at);
                continue;
            }
            for (PartType type : new PartType[] {rules.parent, rules.lasting}) {
                Record part = read(at, type);
                if (part != null) {
                    link(at, part);
                }
            }
        }
        events.addAll(save.events());
        return new Snapshot(step, time, freeze(), from.delivered(), from.dropped(), from.deferred());
    }

    private void load(Snapshot.Table from) {
        // The rules may order the parts otherwise than those it was saved under.
        List<PartType> now = new ArrayList<>();
        Map<PartType, Integer> was = new HashMap<>();
        for (int p = 0; p < from.parts().size(); p++) {
            PartType saved = from.parts().get(p);
            PartType type = rules.parts().stream().filter(t -> t.name().equals(saved.name())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("the save has a part these rules do not: " + saved));
            now.add(type);
            was.put(type, p);
        }
        now.sort(Comparator.comparingInt(p -> p.index));
        PartType[] parts = now.toArray(PartType[]::new);
        Store[][] cells = new Store[parts.length][];
        for (int p = 0; p < parts.length; p++) {
            int q = was.get(parts[p]);
            cells[p] = forward(from.parts().get(q), from.columns(q), parts[p], from.size());
        }
        Table table = new Table(parts, new Store(from.ids()), cells, from.size());
        tables.put(now.stream().mapToInt(p -> p.index).toArray(), table);
        for (int row = 0; row < table.size; row++) {
            Slot slot = slots.get(table.id(row).slot());
            slot.alive = true;
            slot.table = table;
            slot.row = row;
        }
    }

    /** A saved part's columns as {@code to} has them. */
    private static Store[] forward(PartType from, List<Column> columns, PartType to, int size) {
        if (from.version() > to.version()) {
            throw new IllegalArgumentException("the save has a newer " + to.name() + " than these rules: v"
                    + from.version() + ", not v" + to.version());
        }
        if (from.version() == to.version()) {
            if (!from.fields().equals(to.fields())) {
                throw new IllegalArgumentException(to.name() + " changed and is still v" + to.version() + ": it was "
                        + from.fields() + " and is " + to.fields());
            }
            return columns.stream().map(Store::new).toArray(Store[]::new);
        }
        if (to.upgrade == null) {
            for (PartType.Field old : from.fields()) {
                if (to.fields().stream().anyMatch(f -> f.path().equals(old.path()) && !f.equals(old))) {
                    throw new IllegalArgumentException(to.name() + "'s " + old.path() + " was a " + old.type()
                            + " in v" + from.version() + " and is not now: the part needs an Upgrade");
                }
            }
        }
        Store[] cells = to.fields().stream().map(f -> new Store(f.kind())).toArray(Store[]::new);
        for (int row = 0; row < size; row++) {
            Map<String, Object> fields = new HashMap<>();
            for (int f = 0; f < columns.size(); f++) {
                fields.put(from.fields().get(f).path(), columns.get(f).valueAt(row));
            }
            if (to.upgrade != null) {
                fields = new HashMap<>(to.upgrade.upgrade(from.version(), fields));
            }
            Object[] values = new Object[cells.length];
            for (int f = 0; f < values.length; f++) {
                PartType.Field field = to.fields().get(f);
                Object value = fields.remove(field.path());
                values[f] = value != null ? value : zero(field);
                if (values[f] == null) {
                    throw new IllegalArgumentException(to.name() + " v" + from.version() + " has no " + field.path()
                            + ", and a " + field.type() + " has no zero: the part needs an Upgrade");
                }
            }
            if (!fields.isEmpty()) {
                Set<String> lost = new HashSet<>(fields.keySet());
                throw new IllegalArgumentException(to.name() + " v" + to.version() + " has no " + lost + ", which v"
                        + from.version() + " had: the part needs an Upgrade");
            }
            // Through the record, so what its constructor refuses is refused here, and a list is copied.
            Record part;
            try {
                part = to.layout.read(f -> values[f]);
            } catch (ClassCastException e) {
                throw new IllegalArgumentException(to.name() + " v" + from.version() + " does not read as v"
                        + to.version() + ": a field changed its type, and the part needs an Upgrade", e);
            }
            to.layout.write(part, cells, row);
        }
        return cells;
    }

    private static Object zero(PartType.Field field) {
        if (field.kind() != Kind.VALUE) {
            return field.kind().zero();
        }
        return field.type().equals(String.class.getName()) ? ""
                : field.type().startsWith(List.class.getName()) ? List.of() : null;
    }

    // ------------------------------------------------------------------ what a step hands out

    private int require(EntityId id) {
        if (!alive(id)) {
            throw new IllegalArgumentException("no entity " + id);
        }
        return id.slot();
    }

    private void requireBetweenSteps(String what) {
        if (broken != null) {
            throw new IllegalStateException("the world stopped at step " + step + ", where a rule threw: " + broken,
                    broken);
        }
        if (stepping) {
            throw new IllegalStateException("cannot " + what + " from inside a step; it is done through its Step or Act");
        }
    }

    /** SplitMix64: one long of state, which is what a save holds. */
    private long nextRandom() {
        random += 0x9E3779B97F4A7C15L;
        long z = random;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static final class Slot {
        int generation;
        boolean alive;
        /** Its table and row; null while it waits to enter one, and once it has ended. */
        Table table;
        int row;
        /** What it was spawned with, until it enters its table. */
        Record[] birth;
        /** The slots of the entities hung on it, or null for none. */
        TreeSet<Integer> children;

        EntityId id(int at) {
            return new EntityId(at, generation);
        }

        boolean holds(PartType part) {
            return alive && table != null && table.find(part) >= 0;
        }
    }

    /** The {@link Step} one call is handed, and only that call. */
    private class Inside implements Step {
        private final Dur dt;
        boolean valid = true;

        Inside(Dur dt) {
            this.dt = dt;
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
        public boolean alive(EntityId id) {
            check();
            return World.this.alive(id);
        }

        @Override
        public <P extends Record> Optional<P> get(EntityId id, Class<P> part) {
            check();
            return World.this.get(id, part);
        }

        @Override
        public Optional<EntityId> find(Lasting id) {
            check();
            return World.this.find(id);
        }

        @Override
        public void send(EntityId to, Object event) {
            check();
            events.add(new Save.Sent(to, event));
        }

        @Override
        public EntityId spawn(Record... parts) {
            check();
            return add(parts);
        }

        @Override
        public void destroy(EntityId id) {
            check();
            end(id);
        }

        final void check() {
            if (!valid) {
                throw new IllegalStateException("a Step or Act is valid only during the call it was handed to");
            }
        }
    }

    /** The {@link Act} one behaviour call is handed. */
    private final class Acting extends Inside implements Act {
        private final EntityId self;
        private final PartType own;

        Acting(EntityId self, PartType own, Dur dt) {
            super(dt);
            this.self = self;
            this.own = own;
        }

        @Override
        public EntityId self() {
            check();
            return self;
        }

        @Override
        public void set(Record part) {
            check();
            if (rules.type(part.getClass()) == own) {
                throw new IllegalArgumentException("a behaviour changes its own part, " + own.name()
                        + ", by returning it");
            }
            if (World.this.alive(self)) {
                put(self.slot(), part);
            }
        }

        @Override
        public void remove(Class<? extends Record> part) {
            check();
            if (World.this.alive(self)) {
                take(self.slot(), rules.type(part));
            }
        }

        @Override
        public RandomGenerator random() {
            check();
            return () -> {
                check();
                return nextRandom();
            };
        }
    }
}
