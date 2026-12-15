package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import net.minecraft.client.renderer.RenderPassLayouts;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Vector4f;
import dev.chunkover.shandy.api.EffectParameterBlock;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Records a full-screen triangle pass using Minecraft 26.4 RenderPearl.
 *
 * <p>The pipeline must have been compiled against {@link #layout()}'s first
 * subpass and declare a sampled texture uniform named {@code InSampler}.
 * Input and output must be distinct views. Both views and the sampler are
 * borrowed for this call; ownership remains with the caller.</p>
 */
final class MinecraftFullscreenPass {
    private static final ThreadLocal<Batch> ACTIVE_BATCH = new ThreadLocal<>();

    static Batch beginBatch() {
        if (ACTIVE_BATCH.get() != null) {
            throw new IllegalStateException("A fullscreen command batch is already active on this thread");
        }
        Batch batch = new Batch();
        ACTIVE_BATCH.set(batch);
        return batch;
    }

    static final class Batch implements AutoCloseable {
        private GpuDevice device;
        private CommandEncoder encoder;
        private boolean submitted;
        private boolean closed;

        private Batch() {}

        private CommandEncoder encoderFor(GpuDevice requestedDevice) {
            if (closed) throw new IllegalStateException("Fullscreen command batch is closed");
            if (device == null) {
                device = Objects.requireNonNull(requestedDevice, "device");
                encoder = device.createCommandEncoder();
            } else if (device != requestedDevice) {
                throw new IllegalStateException("Fullscreen command batch belongs to a different GPU device");
            }
            return encoder;
        }

        void submit() {
            if (closed) throw new IllegalStateException("Fullscreen command batch is closed");
            if (submitted) throw new IllegalStateException("Fullscreen command batch was already submitted");
            if (encoder == null) throw new IllegalStateException("Fullscreen command batch recorded no commands");
            encoder.submit();
            submitted = true;
        }

        @Override
        public void close() {
            if (closed) return;
            if (ACTIVE_BATCH.get() != this) {
                throw new IllegalStateException("Fullscreen command batch scope is not active");
            }
            closed = true;
            ACTIVE_BATCH.remove();
        }
    }
    private static final RenderPassLayout LAYOUT =
            RenderPassLayout.simple("Shandy Fullscreen Color", GpuFormat.RGBA8_UNORM, 1);

    private MinecraftFullscreenPass() {
    }

    static RenderPassLayout layout() {
        return LAYOUT;
    }

    static GpuSampler createSampler(GpuDevice device) {
        Objects.requireNonNull(device, "device");
        return device.createSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR,
                FilterMode.LINEAR,
                1,
                OptionalDouble.empty()
        );
    }

    static void execute(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView output,
            GpuSampler sampler,
            int width,
            int height
    ) {
        execute(device, pipeline, input, output, sampler, width, height, LAYOUT, null);
    }

    /**
     * Composites a sampled fullscreen image into Minecraft's standard color-only
     * target layout. The supplied pipeline must be compiled against
     * {@code RenderPassLayouts.COLOR_ONLY}.
     */
    static void executeComposite(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView output,
            GpuSampler sampler,
            int width,
            int height
    ) {
        execute(
                device, pipeline, input, output, sampler, width, height,
                RenderPassLayouts.COLOR_ONLY,
                null
        );
    }

    static void execute(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView output,
            GpuSampler sampler,
            int width,
            int height,
            EffectParameterBlock parameters
    ) {
        execute(device, pipeline, input, output, sampler, width, height, LAYOUT, parameters);
    }

    private static void execute(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView output,
            GpuSampler sampler,
            int width,
            int height,
            RenderPassLayout layout,
            EffectParameterBlock parameters
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(sampler, "sampler");
        Objects.requireNonNull(layout, "layout");
        if (input == output) {
            throw new IllegalArgumentException("Fullscreen pass input and output views must be distinct");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Fullscreen pass dimensions must be positive");
        }

        Batch batch = ACTIVE_BATCH.get();
        boolean ownsEncoder = batch == null;
        CommandEncoder encoder = ownsEncoder ? device.createCommandEncoder() : batch.encoderFor(device);
        GpuBufferSlice parameterSlice = null;
        if (parameters != null && !parameters.isEmpty()) {
            parameterSlice = encoder.transientMemory().uploadGpu(
                    parameters.data(),
                    Math.max(1, device.getDeviceInfo().limits().minUniformOffsetAlignment()),
                    GpuBuffer.USAGE_UNIFORM);
        }
        try (RenderPass pass = encoder.createRenderPass(
                () -> "Shandy fullscreen effect",
                layout,
                output,
                Optional.of(new Vector4f(0.0f, 0.0f, 0.0f, 0.0f))
        )) {
            pass.setPipeline(pipeline);
            pass.setUniform("InSampler", input, sampler);
            if (parameterSlice != null) {
                pass.setUniform("EffectParameters", parameterSlice);
            }
            pass.setViewport(0, 0, width, height);
            pass.draw(3, 1, 0, 0);
        }
        if (ownsEncoder) encoder.submit();
    }
}
