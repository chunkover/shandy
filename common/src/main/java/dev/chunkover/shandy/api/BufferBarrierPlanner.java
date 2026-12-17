package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Derives backend-neutral buffer memory dependencies from the compiled SSA
 * buffer graph. The plan is conservative: it emits a barrier for every
 * produced version consumed by a later pass when the producer writes memory.
 *
 * <p>Version-zero resources are externally seeded, so their producer access
 * state is unknown and must be synchronized by the importer.</p>
 */
public final class BufferBarrierPlanner {
    private BufferBarrierPlanner() {}

    public static Plan plan(VersionedBufferGraphCompiler.CompiledGraph graph) {
        Objects.requireNonNull(graph, "graph");
        Map<VersionedBufferGraph.BufferVersion, Producer> producers = new LinkedHashMap<>();
        for (var pass : graph.orderedPasses()) {
            for (var output : pass.outputs()) {
                producers.put(output.resource(), new Producer(pass, output));
            }
        }

        List<Barrier> barriers = new ArrayList<>();
        for (var consumer : graph.orderedPasses()) {
            for (var input : consumer.inputs()) {
                Producer producer = producers.get(input.resource());
                if (producer == null) continue;
                if (producer.pass().id().equals(consumer.id())) {
                    throw new IllegalArgumentException("A buffer version cannot be consumed by its producer: "
                            + input.resource());
                }
                SourceState source = sourceState(producer.pass(), producer.output());
                DestinationState destination = destinationState(consumer, input);
                if (source == null) continue;
                barriers.add(new Barrier(input.resource(), producer.pass().id(), consumer.id(),
                        source.stage(), source.access(), destination.stages(), destination.access()));
            }
        }
        return new Plan(barriers);
    }

    private static SourceState sourceState(VersionedBufferGraph.Pass pass,
            VersionedBufferGraph.OutputSlot output) {
        return switch (output.access()) {
            case STORAGE -> new SourceState(
                    PipelineStage.COMPUTE_SHADER, Access.SHADER_WRITE);
            case COPY_DESTINATION -> new SourceState(
                    PipelineStage.TRANSFER, Access.TRANSFER_WRITE);
        };
    }

    private static DestinationState destinationState(VersionedBufferGraph.Pass pass,
            VersionedBufferGraph.InputSlot input) {
        return switch (input.access()) {
            case UNIFORM -> new DestinationState(
                    pass.kind() == VersionedBufferGraph.PassKind.COMPUTE
                            ? List.of(PipelineStage.COMPUTE_SHADER)
                            : List.of(PipelineStage.VERTEX_SHADER, PipelineStage.FRAGMENT_SHADER),
                    Access.UNIFORM_READ);
            case STORAGE -> new DestinationState(
                    List.of(PipelineStage.COMPUTE_SHADER), Access.SHADER_READ);
            case VERTEX -> new DestinationState(
                    List.of(PipelineStage.VERTEX_INPUT), Access.VERTEX_ATTRIBUTE_READ);
            case INDEX -> new DestinationState(
                    List.of(PipelineStage.VERTEX_INPUT), Access.INDEX_READ);
            case INDIRECT -> new DestinationState(
                    List.of(PipelineStage.DRAW_INDIRECT), Access.INDIRECT_COMMAND_READ);
            case COPY_SOURCE -> new DestinationState(
                    List.of(PipelineStage.TRANSFER), Access.TRANSFER_READ);
        };
    }

    private record Producer(VersionedBufferGraph.Pass pass, VersionedBufferGraph.OutputSlot output) {}
    private record SourceState(PipelineStage stage, Access access) {}
    private record DestinationState(List<PipelineStage> stages, Access access) {}

    public enum PipelineStage {
        COMPUTE_SHADER,
        VERTEX_SHADER,
        FRAGMENT_SHADER,
        VERTEX_INPUT,
        DRAW_INDIRECT,
        TRANSFER
    }

    public enum Access {
        SHADER_READ,
        SHADER_WRITE,
        UNIFORM_READ,
        VERTEX_ATTRIBUTE_READ,
        INDEX_READ,
        INDIRECT_COMMAND_READ,
        TRANSFER_READ,
        TRANSFER_WRITE
    }

    public record Barrier(
            VersionedBufferGraph.BufferVersion resource,
            String producerPass,
            String consumerPass,
            PipelineStage sourceStage,
            Access sourceAccess,
            List<PipelineStage> destinationStages,
            Access destinationAccess) {
        public Barrier {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(producerPass, "producerPass");
            Objects.requireNonNull(consumerPass, "consumerPass");
            Objects.requireNonNull(sourceStage, "sourceStage");
            Objects.requireNonNull(sourceAccess, "sourceAccess");
            destinationStages = List.copyOf(Objects.requireNonNull(destinationStages, "destinationStages"));
            Objects.requireNonNull(destinationAccess, "destinationAccess");
            if (destinationStages.isEmpty()) throw new IllegalArgumentException("Barrier needs a destination stage");
        }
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
