package dev.vexelray.game.core;

/**
 * Names one entity for as long as it lives. A slot is reused once its entity is destroyed, and its generation goes up
 * when it is, so an id kept past its entity's end names nothing rather than the slot's next tenant. It means something
 * inside one world only, and in what is restored from that world's save; what must be named from outside has a
 * {@link Lasting} part as well.
 *
 * <p>Ids order by slot, then generation. The world runs its behaviours over entities in that order, which is what
 * makes a step reproducible: the same spawns and the same events give the same ids and the same snapshots.
 *
 * @param slot       the entity's place in the world's table, from 0
 * @param generation how many entities held the slot before this one
 */
public record EntityId(int slot, int generation) implements Comparable<EntityId> {

    /** Names nothing, ever: what a part that may refer to an entity holds when it does not. */
    public static final EntityId NONE = new EntityId(Integer.MAX_VALUE, Integer.MAX_VALUE);

    public EntityId {
        if (slot < 0 || generation < 0) {
            throw new IllegalArgumentException("an entity id is never negative: " + slot + "/" + generation);
        }
    }

    long pack() {
        return (long) slot << 32 | generation;
    }

    static EntityId unpack(long packed) {
        return new EntityId((int) (packed >>> 32), (int) packed);
    }

    @Override
    public int compareTo(EntityId other) {
        int bySlot = Integer.compare(slot, other.slot);
        return bySlot != 0 ? bySlot : Integer.compare(generation, other.generation);
    }

    @Override
    public String toString() {
        return equals(NONE) ? "#none" : "#" + slot + "." + generation;
    }
}
