package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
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

    static boolean hasActiveBatch() {
        return ACTIVE_BATCH.get() != null;
    }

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

        CommandEncoder commandEncoder(GpuDevice requestedDevice) {
            return encoderFor(requestedDevice);
        }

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
    static void recordBufferWrite(GpuDevice device, GpuBuffer target, long offset, java.nio.ByteBuffer data) {
        Batch batch = ACTIVE_BATCH.get();
        boolean ownsEncoder = batch == null;
        CommandEncoder encoder = ownsEncoder ? device.createCommandEncoder() : batch.encoderFor(device);
        encoder.writeToBuffer(target.slice(offset, data.remaining()), data);
        if (ownsEncoder) encoder.submit();
    }

    static void recordBufferCopy(GpuDevice device, GpuBuffer source, long sourceOffset,
                                 GpuBuffer destination, long destinationOffset, long length) {
        Batch batch = ACTIVE_BATCH.get();
        boolean ownsEncoder = batch == null;
        CommandEncoder encoder = ownsEncoder ? device.createCommandEncoder() : batch.encoderFor(device);
        encoder.copyToBuffer(source.slice(sourceOffset, length),
                destination.slice(destinationOffset, length));
        if (ownsEncoder) encoder.submit();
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

    static RenderPassLayout layout(RenderResourceDescriptor.Format colorFormat, boolean withDepth) {
        if (!withDepth) return layout(colorFormat);
        return RenderPassLayout.simple(
                "Shandy Fullscreen " + colorFormat + " + D32_FLOAT",
                graphGpuFormat(colorFormat), 1, GpuFormat.D32_FLOAT);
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
        RenderGraphExecutor.BoundResource<Object> input = null;
        RenderGraphExecutor.BoundResource<Object> colorLoadInput = null;
        RenderGraphExecutor.BoundResource<Object> depthLoadInput = null;
        for (var entry : context.inputs().entrySet()) {
            var candidate = entry.getValue();
            var inputSlot = context.pass().inputs().stream()
                    .filter(slot -> slot.name().equals(entry.getKey()))
                    .findFirst().orElseThrow();
            if (inputSlot.access() == dev.chunkover.shandy.api.VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD) {
                if (candidate.descriptor().format() == RenderResourceDescriptor.Format.DEPTH32F) {
                    if (depthLoadInput != null) {
                        throw new UnsupportedOperationException("Native graph passes accept one depth LOAD input");
                    }
                    depthLoadInput = candidate;
                } else {
                    if (colorLoadInput != null) {
                        throw new UnsupportedOperationException("Native graph passes accept one color LOAD input");
                    }
                    colorLoadInput = candidate;
                }
            } else {
                if (candidate.descriptor().format() == RenderResourceDescriptor.Format.DEPTH32F || input != null) {
                    throw new UnsupportedOperationException(
                            "Native graph passes accept exactly one sampled color input");
                }
                input = candidate;
            }
        }
        if (input == null || !input.descriptor().usages().contains(RenderResourceDescriptor.Usage.SAMPLED)) {
            throw new UnsupportedOperationException("Native graph requires one sampled color input");
        }

        RenderGraphExecutor.BoundResource<Object> colorOutput = null;
        RenderGraphExecutor.BoundResource<Object> depthOutput = null;
        dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps colorOps = null;
        dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps depthOps = null;
        for (var entry : context.outputs().entrySet()) {
            var output = entry.getValue();
            var outputSlot = context.pass().outputs().stream()
                    .filter(slot -> slot.name().equals(entry.getKey()))
                    .findFirst().orElseThrow();
            if (output.descriptor().format() == RenderResourceDescriptor.Format.DEPTH32F) {
                if (depthOutput != null) {
                    throw new UnsupportedOperationException("A graph pass may bind at most one depth attachment");
                }
                depthOutput = output;
                depthOps = outputSlot.attachmentOps();
            } else {
                if (colorOutput != null) {
                    throw new UnsupportedOperationException("Native graph passes currently support one color attachment");
                }
                colorOutput = output;
                colorOps = outputSlot.attachmentOps();
            }
        }
        if (colorOutput == null) {
            throw new UnsupportedOperationException("Native graph passes currently require one color attachment");
        }

        var inputDescriptor = input.descriptor();
        var colorDescriptor = colorOutput.descriptor();
        validateGraphAttachment(inputDescriptor, colorDescriptor, "color");
        if (depthOutput != null) {
            validateGraphAttachment(inputDescriptor, depthOutput.descriptor(), "depth");
            if (!depthOutput.descriptor().usages().contains(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)) {
                throw new IllegalArgumentException("Depth output requires DEPTH_ATTACHMENT usage");
            }
            if (depthOps.load() == dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentLoadOp.LOAD) {
                var previousVersion = new dev.chunkover.shandy.api.VersionedRenderGraph.ResourceVersion(
                        depthOutput.version().resourceId(), depthOutput.version().version() - 1);
                boolean declaredPrevious = context.pass().inputs().stream()
                        .anyMatch(slot -> slot.resource().equals(previousVersion)
                                && slot.access() == dev.chunkover.shandy.api.VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD
                                && slot.type().formats().contains(RenderResourceDescriptor.Format.DEPTH32F));
                if (!declaredPrevious || depthLoadInput == null
                        || !depthLoadInput.version().equals(previousVersion)) {
                    throw new UnsupportedOperationException(
                            "Depth LOAD requires the previous depth version as a dedicated graph input");
                }
            } else if (depthLoadInput != null) {
                throw new IllegalArgumentException("A depth input is only valid when the depth output uses LOAD");
            }
        } else if (depthLoadInput != null) {
            throw new IllegalArgumentException("A depth input requires a depth attachment output");
        }
        if (colorOps.load() == dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentLoadOp.LOAD) {
            var previousColorVersion = new dev.chunkover.shandy.api.VersionedRenderGraph.ResourceVersion(
                    colorOutput.version().resourceId(), colorOutput.version().version() - 1);
            boolean declaredPrevious = context.pass().inputs().stream()
                    .anyMatch(slot -> slot.resource().equals(previousColorVersion)
                            && slot.access() == dev.chunkover.shandy.api.VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD
                            && slot.type().formats().contains(colorDescriptor.format()));
            if (!declaredPrevious || colorLoadInput == null
                    || !colorLoadInput.version().equals(previousColorVersion)) {
                throw new UnsupportedOperationException(
                        "Color LOAD requires the previous color version as a dedicated ATTACHMENT_LOAD input");
            }
        } else if (colorLoadInput != null) {
            throw new IllegalArgumentException("A color attachment-load input requires a color output using LOAD");
        }
        if (!colorDescriptor.usages().contains(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT)) {
            throw new IllegalArgumentException("Color output requires COLOR_ATTACHMENT usage");
        }

        GpuTextureView inputView = graphView(input.value());
        GpuTextureView colorView = graphView(colorOutput.value());
        GpuTextureView depthView = depthOutput == null ? null : graphView(depthOutput.value());
        GpuTextureView colorPreviousView = colorLoadInput == null ? null : graphView(colorLoadInput.value());
        GpuTextureView depthPreviousView = depthLoadInput == null ? null : graphView(depthLoadInput.value());
        if (inputView == colorView || inputView == depthView || (depthView != null && colorView == depthView)) {
            throw new IllegalArgumentException("Graph pass sampled color and attachment views must be distinct");
        }
        if (colorPreviousView != null && colorPreviousView != colorView) {
            throw new UnsupportedOperationException(
                    "Color LOAD requires the previous and next SSA versions to resolve to the same native view");
        }
        if (depthPreviousView != null && depthPreviousView != depthView) {
            throw new UnsupportedOperationException(
                    "Depth LOAD currently requires the previous and next SSA versions to resolve to the same native view");
        }

        RenderPassLayout graphLayout = depthOutput == null
                ? layout(colorDescriptor.format())
                : layout(colorDescriptor.format(), true);
        if (inputDescriptor.samples() != 1 || colorDescriptor.samples() != 1
                || (depthOutput != null && depthOutput.descriptor().samples() != 1)) {
            throw new UnsupportedOperationException("Native graph passes currently require single-sample attachments");
        }
        recordGraph(device, pipeline, inputView, colorView, depthView, sampler,
                colorDescriptor.width(), colorDescriptor.height(), graphLayout, colorOps, depthOps);
    }

    private static void validateGraphAttachment(
            RenderResourceDescriptor input,
            RenderResourceDescriptor attachment,
            String role
    ) {
        if (!input.dimensionsResolved() || !attachment.dimensionsResolved()
                || input.width() != attachment.width() || input.height() != attachment.height()) {
            throw new IllegalArgumentException("Native graph " + role + " attachment dimensions must match input");
        }
    }

    private static void recordGraph(
            GpuDevice device,
            CompiledRenderPipeline pipeline,
            GpuTextureView input,
            GpuTextureView color,
            GpuTextureView depth,
            GpuSampler sampler,
            int width,
            int height,
            RenderPassLayout layout,
            dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps colorOps,
            dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps depthOps
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(sampler, "sampler");
        Batch batch = ACTIVE_BATCH.get();
        boolean ownsEncoder = batch == null;
        CommandEncoder encoder = ownsEncoder ? device.createCommandEncoder() : batch.encoderFor(device);
        var descriptor = RenderPassDescriptor.builder(() -> "Shandy graph pass", layout);
        descriptor.withAttachment(attachment(color, colorOps, true));
        if (depth != null) descriptor.withAttachment(attachment(depth, depthOps, false));
        try (RenderPass pass = encoder.createRenderPass(
                descriptor.build(new RenderPass.RenderArea(0, 0, width, height)))) {
            pass.setPipeline(pipeline);
            pass.setUniform("InSampler", input, sampler);
            pass.setViewport(0, 0, width, height);
            pass.draw(3, 1, 0, 0);
        }
        if (ownsEncoder) encoder.submit();
    }

    private static RenderPassDescriptor.Attachment attachment(
            GpuTextureView view,
            dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentOps ops,
            boolean color
    ) {
        boolean load = ops.load() != dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentLoadOp.DONT_CARE;
        boolean store = ops.store() == dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentStoreOp.STORE;
        RenderPassDescriptor.Attachment.ClearValue clear = null;
        if (ops.load() == dev.chunkover.shandy.api.VersionedRenderGraph.AttachmentLoadOp.CLEAR) {
            var value = ops.clearValue();
            clear = new RenderPassDescriptor.Attachment.ClearValue(
                    color ? new Vector4f(value.red(), value.green(), value.blue(), value.alpha()) : new Vector4f(),
                    value.depth(), (byte) value.stencil());
        }
        return new RenderPassDescriptor.Attachment(view, load, store, clear);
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
