package dev.vexelray.game.render;

import dev.supirvast.vulkan.VulkanDevice;
import dev.vexelray.engine.RenderTechnique;
import dev.vexelray.engine.embedded.SampledTechniqueHost;
import dev.supirvast.vulkan.VulkanInstance;
import dev.vexelray.vulkan.present.SampledColorTarget;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Techniques drawn into a target nobody presents, and read back. */
public final class Pictures {

    private Pictures() {
    }

    /** A picture's bytes, RGBA by rows from the top, as a target holds them. */
    public record Picture(int width, int height, byte[] rgba) {

        /** A channel of a pixel as linear light. */
        public double linear(int x, int y, int channel) {
            double c = (rgba[(y * width + x) * 4 + channel] & 0xFF) / 255.0;
            return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
    }

    /** Draws a frame of {@code techniques}, over black, sharing a depth buffer. Skipped where there is no Vulkan. */
    public static Picture draw(int width, int height, RenderTechnique... techniques) {
        Picture[] drawn = new Picture[1];
        onADevice(device -> {
            try (SampledColorTarget target = new SampledColorTarget(device, width, height, true);
                 SampledTechniqueHost host = new SampledTechniqueHost(target, List.of(techniques))) {
                host.render(0, 0, 0, 1);
                drawn[0] = new Picture(width, height, target.read());
            }
        });
        return drawn[0];
    }

    /** Does something with a device. Skipped where there is no Vulkan. */
    static void onADevice(Consumer<VulkanDevice> body) {
        VulkanInstance instance;
        try {
            instance = new VulkanInstance("vexelray-game-render test", List.of());
        } catch (RuntimeException | LinkageError e) {
            assumeTrue(false, "no Vulkan: " + e.getMessage());
            throw e;
        }
        try (instance) {
            Optional<VulkanInstance.DeviceSelection> selection = instance.selectGraphicsDevice();
            assumeTrue(selection.isPresent(), "no device with a graphics queue");
            try (VulkanDevice device = new VulkanDevice(instance.handle(), selection.orElseThrow(),
                    new VulkanDevice.Request(false, null, 1))) {
                body.accept(device);
            }
        }
    }
}
