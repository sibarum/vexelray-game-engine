package dev.vexelray.game.render.pipeline;

import dev.supirvast.vulkan.VulkanDevice;

/** What a pass is made with. */
public interface PassContext {

    VulkanDevice device();

    /** The render pass its pipelines are built against. */
    long renderPass();

    /** How many colours it draws, as its pipelines' config says ({@code withColours}). */
    int colours();

    /** Whether there is a depth to test and write: its own, or for a pass that writes none, the host's. */
    boolean hasDepth();

    /** The layout of the set {@link PassFrame#pictures} is, for its pipelines; 0 if there is nothing it reads. */
    long pictures();

    /** Whether something draws a picture it reads. */
    boolean has(Picture picture);

    /** The binding of a picture it reads: its place among those that are there, so a missing one leaves no gap. */
    int binding(Picture picture);

    /** What several passes use, made now if this is the first to ask. */
    <L extends Pass.Shared.Live> L shared(Pass.Shared<L> shared);
}
