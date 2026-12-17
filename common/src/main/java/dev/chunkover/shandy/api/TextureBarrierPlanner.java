package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Derives backend-neutral image memory dependencies and layout transitions
 * from a compiled SSA texture graph.
 *
 * <p>Version-zero resources are externally seeded; their initial layout and
 * access state are importer-owned and are deliberately not guessed here.</p>
 */
public final class TextureBarrierPlanner {
    private TextureBarrierPlanner() {}

    public static Plan plan(VersionedRenderGraphCompiler.CompiledGraph graph) {
        Objects.requireNonNull(graph, "graph");
        Map<VersionedRenderGraph.ResourceVersion, Producer> producers = new LinkedHashMap<>();
        Map<String, RenderResourceDescriptor> descriptors = new LinkedHashMap<>();
        graph.resources().forEach(resource -> descriptors.put(resource.id(), resource));
        for (var pass : graph.orderedPasses()) {
            for (var output : pass.outputs()) {
                producers.put(output.resource(), new Producer(pass, output,
                        descriptors.get(output.resource().resourceId())));
            }
        }

        Map<VersionedRenderGraph.ResourceVersion, Layout> currentLayouts = new LinkedHashMap<>();
        List<Barrier> barriers = new ArrayList<>();
        for (var entry : producers.entrySet()) {
            Producer producer = entry.getValue();
            if (producer.pass().kind() == VersionedRenderGraph.PassKind.COMPUTE) {
                // Storage images are not implicitly transitioned by a render pass.
                // Establish GENERAL before the first compute shader access.
                barriers.add(new Barrier(entry.getKey(), "shandy:initial", producer.pass().id(),
                        List.of(PipelineStage.TOP_OF_PIPE), 0, Layout.UNDEFINED,
                        List.of(PipelineStage.COMPUTE_SHADER), Access.SHADER_WRITE.bit(), Layout.GENERAL));
                currentLayouts.put(entry.getKey(), Layout.GENERAL);
            } else {
                currentLayouts.put(entry.getKey(),
                        sourceState(producer.pass(), producer.output(), producer.descriptor()).layout());
            }
        }
        for (var consumer : graph.orderedPasses()) {
            for (var input : consumer.inputs()) {
                Producer producer = producers.get(input.resource());
                if (producer == null) continue;
                if (producer.pass().id().equals(consumer.id())) {
                    throw new IllegalArgumentException("A texture version cannot be consumed by its producer: "
                            + input.resource());
                }
                if (producer.output().attachmentOps().store()
                        == VersionedRenderGraph.AttachmentStoreOp.DISCARD) {
                    throw new IllegalArgumentException("A discarded attachment version cannot be consumed: "
                            + input.resource());
                }
                State source = sourceState(producer.pass(), producer.output(), producer.descriptor());
                State destination = destinationState(consumer, input, producer.descriptor());
                Layout oldLayout = currentLayouts.get(input.resource());
                if (oldLayout == null) {
                    throw new IllegalStateException("Missing tracked layout for produced texture version "
                            + input.resource());
                }
                barriers.add(new Barrier(input.resource(), producer.pass().id(), consumer.id(),
                        source.stages(), source.access(), oldLayout,
                        destination.stages(), destination.access(), destination.layout()));
                currentLayouts.put(input.resource(), destination.layout());
            }
        }
        return new Plan(barriers);
    }

    private static State sourceState(VersionedRenderGraph.Pass pass,
            VersionedRenderGraph.OutputSlot output, RenderResourceDescriptor descriptor) {
        if (pass.kind() == VersionedRenderGraph.PassKind.COMPUTE) {
            return new State(List.of(PipelineStage.COMPUTE_SHADER), Access.SHADER_WRITE.bit(), Layout.GENERAL);
        }
        if (descriptor.format() == RenderResourceDescriptor.Format.DEPTH32F) {
            return new State(List.of(PipelineStage.EARLY_FRAGMENT_TESTS,
                    PipelineStage.LATE_FRAGMENT_TESTS),
                    Access.DEPTH_STENCIL_ATTACHMENT_WRITE.bit(), Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        }
        return new State(List.of(PipelineStage.COLOR_ATTACHMENT_OUTPUT),
                Access.COLOR_ATTACHMENT_WRITE.bit(), Layout.COLOR_ATTACHMENT_OPTIMAL);
    }

    private static State destinationState(VersionedRenderGraph.Pass pass,
            VersionedRenderGraph.InputSlot input, RenderResourceDescriptor descriptor) {
        return switch (input.access()) {
            case SAMPLED -> new State(
                    pass.kind() == VersionedRenderGraph.PassKind.COMPUTE
                            ? List.of(PipelineStage.COMPUTE_SHADER)
                            : List.of(PipelineStage.VERTEX_SHADER, PipelineStage.FRAGMENT_SHADER),
                    Access.SHADER_READ.bit(), Layout.SHADER_READ_ONLY_OPTIMAL);
            case STORAGE_READ -> new State(List.of(PipelineStage.COMPUTE_SHADER),
                    Access.SHADER_READ.bit(), Layout.GENERAL);
            case ATTACHMENT_LOAD -> descriptor.format() == RenderResourceDescriptor.Format.DEPTH32F
                    ? new State(List.of(PipelineStage.EARLY_FRAGMENT_TESTS,
                            PipelineStage.LATE_FRAGMENT_TESTS),
                            Access.DEPTH_STENCIL_ATTACHMENT_READ.bit() | Access.DEPTH_STENCIL_ATTACHMENT_WRITE.bit(),
                            Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                    : new State(List.of(PipelineStage.COLOR_ATTACHMENT_OUTPUT),
                            Access.COLOR_ATTACHMENT_READ.bit() | Access.COLOR_ATTACHMENT_WRITE.bit(),
                            Layout.COLOR_ATTACHMENT_OPTIMAL);
        };
    }

    private record Producer(VersionedRenderGraph.Pass pass, VersionedRenderGraph.OutputSlot output,
                            RenderResourceDescriptor descriptor) {}
    private record State(List<PipelineStage> stages, int access, Layout layout) {}

    public enum PipelineStage {
        TOP_OF_PIPE,
        VERTEX_SHADER,
        FRAGMENT_SHADER,
        COMPUTE_SHADER,
        COLOR_ATTACHMENT_OUTPUT,
        EARLY_FRAGMENT_TESTS,
        LATE_FRAGMENT_TESTS
    }

    /** Access flags are Vulkan-independent bit flags; values are intentionally semantic, not Vk constants. */
    public enum Access {
        SHADER_READ(1 << 0),
        SHADER_WRITE(1 << 1),
        COLOR_ATTACHMENT_READ(1 << 2),
        COLOR_ATTACHMENT_WRITE(1 << 3),
        DEPTH_STENCIL_ATTACHMENT_READ(1 << 4),
        DEPTH_STENCIL_ATTACHMENT_WRITE(1 << 5);

        private final int bit;
        Access(int bit) { this.bit = bit; }
        public int bit() { return bit; }
    }

    public enum Layout {
        UNDEFINED,
        GENERAL,
        COLOR_ATTACHMENT_OPTIMAL,
        DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
        SHADER_READ_ONLY_OPTIMAL
    }

    public record Barrier(
            VersionedRenderGraph.ResourceVersion resource,
            String producerPass,
            String consumerPass,
            List<PipelineStage> sourceStages,
            int sourceAccess,
            Layout oldLayout,
            List<PipelineStage> destinationStages,
            int destinationAccess,
            Layout newLayout) {
        public Barrier {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(producerPass, "producerPass");
            Objects.requireNonNull(consumerPass, "consumerPass");
            sourceStages = List.copyOf(Objects.requireNonNull(sourceStages, "sourceStages"));
            destinationStages = List.copyOf(Objects.requireNonNull(destinationStages, "destinationStages"));
            Objects.requireNonNull(oldLayout, "oldLayout");
            Objects.requireNonNull(newLayout, "newLayout");
            if (sourceStages.isEmpty() || destinationStages.isEmpty()) {
                throw new IllegalArgumentException("Image barrier needs source and destination stages");
            }
            boolean initialTransition = oldLayout == Layout.UNDEFINED
                    && sourceAccess == 0
                    && sourceStages.equals(List.of(PipelineStage.TOP_OF_PIPE));
            if ((!initialTransition && sourceAccess == 0) || destinationAccess == 0) {
                throw new IllegalArgumentException("Image barrier needs valid source and destination access masks");
            }
        }

        public boolean changesLayout() { return oldLayout != newLayout; }
    }

    public record Plan(List<Barrier> barriers) {
        public Plan {
            barriers = List.copyOf(Objects.requireNonNull(barriers, "barriers"));
        }

        public List<Barrier> beforePass(String passId) {
            Objects.requireNonNull(passId, "passId");
            return barriers.stream().filter(barrier -> barrier.consumerPass().equals(passId)).toList();
        }
    }
}
