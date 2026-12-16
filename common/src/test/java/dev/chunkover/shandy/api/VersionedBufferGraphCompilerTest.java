package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class VersionedBufferGraphCompilerTest {
    private static BufferResourceDescriptor descriptor(String id, BufferResourceDescriptor.Lifetime lifetime,
            BufferResourceDescriptor.Usage... usages) {
        return new BufferResourceDescriptor(id, 1024, 16, Set.of(usages), lifetime);
    }

    @Test
    void ordersBufferPassesByVersionDependencies() {
        var input = descriptor("test:input", BufferResourceDescriptor.Lifetime.PERSISTENT,
                BufferResourceDescriptor.Usage.COPY_SOURCE);
        var scratch = descriptor("test:scratch", BufferResourceDescriptor.Lifetime.TRANSIENT,
                BufferResourceDescriptor.Usage.COPY_DESTINATION, BufferResourceDescriptor.Usage.COPY_SOURCE);
        var output = descriptor("test:output", BufferResourceDescriptor.Lifetime.EXPORTED,
                BufferResourceDescriptor.Usage.COPY_DESTINATION);
        var first = new VersionedBufferGraph.Pass("test:first", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:input", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("target",
                        new VersionedBufferGraph.BufferVersion("test:scratch", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var second = new VersionedBufferGraph.Pass("test:second", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:scratch", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("target",
                        new VersionedBufferGraph.BufferVersion("test:output", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(output, scratch, input), List.of(second, first)));
        assertEquals(List.of("test:first", "test:second"),
                compiled.orderedPasses().stream().map(VersionedBufferGraph.Pass::id).toList());
    }

    @Test
    void rejectsMissingProducerAndWrongUsage() {
        var transientDescriptor = descriptor("test:transient", BufferResourceDescriptor.Lifetime.TRANSIENT,
                BufferResourceDescriptor.Usage.UNIFORM);
        var pass = new VersionedBufferGraph.Pass("test:read", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("uniform",
                        new VersionedBufferGraph.BufferVersion("test:transient", 1),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(transientDescriptor), List.of(pass))));
    }

    @Test
    void requiresPreviousVersionForUpdate() {
        var resource = descriptor("test:data", BufferResourceDescriptor.Lifetime.PERSISTENT,
                BufferResourceDescriptor.Usage.COPY_SOURCE, BufferResourceDescriptor.Usage.COPY_DESTINATION);
        var pass = new VersionedBufferGraph.Pass("test:update", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("current",
                        new VersionedBufferGraph.BufferVersion("test:data", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("next",
                        new VersionedBufferGraph.BufferVersion("test:data", 2),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        assertThrows(IllegalArgumentException.class, () -> VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(resource), List.of(pass))));
    }


    @Test
    void rejectsTransferRegionsOutsideEitherBuffer() {
        var source = descriptor("test:source", BufferResourceDescriptor.Lifetime.PERSISTENT,
                BufferResourceDescriptor.Usage.COPY_SOURCE);
        var destination = descriptor("test:destination", BufferResourceDescriptor.Lifetime.PERSISTENT,
                BufferResourceDescriptor.Usage.COPY_DESTINATION);
        var sourceOverflow = new VersionedBufferGraph.Pass("test:source_overflow",
                VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:source", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("destination",
                        new VersionedBufferGraph.BufferVersion("test:destination", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)),
                java.util.Optional.of(new VersionedBufferGraph.TransferRegion(1020, 0, 8)));
        assertThrows(IllegalArgumentException.class, () -> VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(source, destination), List.of(sourceOverflow))));

        var destinationOverflow = new VersionedBufferGraph.Pass("test:destination_overflow",
                VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:source", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("destination",
                        new VersionedBufferGraph.BufferVersion("test:destination", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)),
                java.util.Optional.of(new VersionedBufferGraph.TransferRegion(0, 1020, 8)));
        assertThrows(IllegalArgumentException.class, () -> VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(source, destination), List.of(destinationOverflow))));
    }

    @Test
    void rejectsGraphicsStorageReadsAndInvalidTransferSlots() {
        var storage = descriptor("test:storage", BufferResourceDescriptor.Lifetime.PERSISTENT,
                BufferResourceDescriptor.Usage.STORAGE);
        assertThrows(IllegalArgumentException.class, () -> new VersionedBufferGraph.Pass(
                "test:graphics", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:storage", 0),
                        VersionedBufferGraph.ReadAccess.STORAGE)), List.of()));
    }
}
