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
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.runtime.RenderGraphExecutor;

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

    static RenderPassLayout layout(RenderResourceDescriptor.Format format) {
        Objects.requireNonNull(format, "format");
        return switch (format) {
            case RGBA8 -> LAYOUT;
            case RGBA16F -> RenderPassLayout.simple(
                    "Shandy Fullscreen RGBA16F", GpuFormat.RGBA16_FLOAT, 1);
            case DEPTH32F -> throw new IllegalArgumentException(
                    "Fullscreen color pipelines cannot target DEPTH32F");
        };
    }

    /**
     * Records one typed graph color pass into the currently active batch.
     *
     * <p>The graph callback must provide a pipeline compiled for the output
     * format's layout. This first native graph path intentionally accepts one
     * sampled color input and one color-attachment output; depth, multiple
     * attachments, and arbitrary shader bindings remain separate capabilities.</p>
     */
    static void executeGraphColorPass(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            RenderGraphExecutor.PassContext<Object> context,
            GpuSampler sampler
    ) {
        Objects.requireNonNull(context, "context");
        if (context.inputs().size() != 1 || context.outputs().size() != 1) {
            throw new UnsupportedOperationException(
                    "Native fullscreen graph passes currently require exactly one input and one output");
        }
        var input = context.inputs().values().iterator().next();
        var output = context.outputs().values().iterator().next();
        RenderResourceDescriptor inputDescriptor = input.descriptor();
        RenderResourceDescriptor outputDescriptor = output.descriptor();
        if (!outputSlotSupportsNativeClearStore(context)) {
            throw new UnsupportedOperationException(
                    "Native fullscreen graph passes currently support CLEAR + STORE attachment operations only");
        }
        if (inputDescriptor.format() == RenderResourceDescriptor.Format.DEPTH32F
                || outputDescriptor.format() == RenderResourceDescriptor.Format.DEPTH32F) {
            throw new UnsupportedOperationException("Native fullscreen graph color passes do not bind depth resources");
        }
        if (!inputDescriptor.usages().contains(RenderResourceDescriptor.Usage.SAMPLED)
                || !outputDescriptor.usages().contains(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT)) {
            throw new IllegalArgumentException("Graph color pass requires SAMPLED input and COLOR_ATTACHMENT output");
        }
        if (!inputDescriptor.dimensionsResolved() || !outputDescriptor.dimensionsResolved()
                || inputDescriptor.width() != outputDescriptor.width()
                || inputDescriptor.height() != outputDescriptor.height()) {
            throw new IllegalArgumentException("Native fullscreen graph pass requires matching resolved dimensions");
        }
        GpuTextureView inputView = graphView(input.value());
        GpuTextureView outputView = graphView(output.value());
        if (inputView == outputView) {
            throw new IllegalArgumentException("Graph pass input and output views must be distinct");
        }
        RenderPassLayout graphLayout = layout(outputDescriptor.format());
        if (outputDescriptor.samples() != 1) {
            throw new UnsupportedOperationException("Native fullscreen graph passes currently require one sample");
        }
        record(device, pipeline, inputView, outputView, sampler,
                outputDescriptor.width(), outputDescriptor.height(), graphLayout);
    }


    private static boolean outputSlotSupportsNativeClearStore(
            RenderGraphExecutor.PassContext<Object> context) {
        var output = context.pass().outputs().getFirst();
        return output.attachmentOps().equals(
                dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps.clearAndStore());
    }

    private static GpuTextureView graphView(Object resource) {
        if (resource instanceof MinecraftTransientTexture transientTexture) {
            return transientTexture.view();
        }
        if (resource instanceof GpuTextureView view) {
            return view;
        }
        throw new IllegalArgumentException("Unsupported native graph texture binding: "
                + resource.getClass().getName());
    }

    private static GpuFormat graphGpuFormat(RenderResourceDescriptor.Format format) {
        return switch (format) {
            case RGBA8 -> GpuFormat.RGBA8_UNORM;
            case RGBA16F -> GpuFormat.RGBA16_FLOAT;
            case DEPTH32F -> throw new IllegalArgumentException("Depth is not a color graph format");
        };
    }

    private static void record(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView output,
            GpuSampler sampler,
            int width,
            int height,
            RenderPassLayout layout
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(sampler, "sampler");
        Batch batch = ACTIVE_BATCH.get();
        boolean ownsEncoder = batch == null;
        CommandEncoder encoder = ownsEncoder ? device.createCommandEncoder() : batch.encoderFor(device);
        try (RenderPass pass = encoder.createRenderPass(
                () -> "Shandy graph color pass",
                layout,
                output,
                Optional.of(new Vector4f(0.0f, 0.0f, 0.0f, 0.0f))
        )) {
            pass.setPipeline(pipeline);
            pass.setUniform("InSampler", input, sampler);
            pass.setViewport(0, 0, width, height);
            pass.draw(3, 1, 0, 0);
        }
        if (ownsEncoder) encoder.submit();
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
