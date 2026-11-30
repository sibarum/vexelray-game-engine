package dev.vexelray.game.core;

/**
 * Names one entity for as long as it lives. A slot is reused once its entity is destroyed, and its generation goes up
 * when it is, so an id kept past its entity's end names nothing rather than the slot's next tenant.
 *
 * <p>Ids order by slot, then generation. The world steps its entities in that order, which is what makes a step
 * reproducible: the same spawns and the same events give the same ids and the same snapshots.
 *
 * @param slot       the entity's place in the world's table, from 0
 * @param generation how many entities held the slot before this one
 */
public record EntityId(int slot, int generation) implements Comparable<EntityId> {

    public EntityId {
        if (slot < 0 || generation < 0) {
            throw new IllegalArgumentException("an entity id is never negative: " + slot + "/" + generation);
        }
    }

    @Override
    public int compareTo(EntityId other) {
        int bySlot = Integer.compare(slot, other.slot);
        return bySlot != 0 ? bySlot : Integer.compare(generation, other.generation);
    }

    @Override
    public String toString() {
        return "#" + slot + "." + generation;
    }
}
