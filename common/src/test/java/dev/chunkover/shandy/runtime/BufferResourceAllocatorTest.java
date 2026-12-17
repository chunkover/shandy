package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BufferResourceAllocatorTest {
    private static BufferResourceDescriptor descriptor() {
        return new BufferResourceDescriptor("test:storage_buffer", 4096, 256,
                Set.of(BufferResourceDescriptor.Usage.STORAGE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.TRANSIENT);
    }

    @Test
    void allocatesBufferAndDefersDestructionUntilLeaseCloses() {
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var allocation = BufferResourceAllocator.allocate(descriptor(), registry,
                new BufferResourceAllocator.ResourceFactory<String>() {
                    @Override public String create(BufferResourceDescriptor value) {
                        assertEquals(4096, value.byteSize());
                        return "gpu-buffer";
                    }
                    @Override public void destroy(String value) { destroyed.add(value); }
                });

        var lease = allocation.acquire();
        allocation.close();
        assertTrue(destroyed.isEmpty());
        assertEquals("gpu-buffer", lease.value());
        lease.close();
        assertEquals(List.of("gpu-buffer"), destroyed);
        assertThrows(IllegalStateException.class, allocation::acquire);
        registry.close();
    }

    @Test
    void destroysCreatedBufferWhenRegistryRegistrationFails() {
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var existing = registry.register("test:storage_buffer", ResourceOwner.SHANDY,
                ResourceLifetime.TRANSIENT, "existing", () -> destroyed.add("existing"));
        assertThrows(IllegalArgumentException.class, () -> BufferResourceAllocator.allocate(
                descriptor(), registry, new BufferResourceAllocator.ResourceFactory<String>() {
                    @Override public String create(BufferResourceDescriptor value) { return "rollback"; }
                    @Override public void destroy(String value) { destroyed.add(value); }
                }));
        assertEquals(List.of("rollback"), destroyed);
        registry.unregister(existing);
        assertEquals(List.of("rollback", "existing"), destroyed);
        registry.close();
    }

    @Test
    void acceptsMappedWriteAsAnExplicitBufferUsage() {
        var mapped = new BufferResourceDescriptor("test:mapped", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE, BufferResourceDescriptor.Usage.MAP_WRITE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        assertTrue(mapped.usages().contains(BufferResourceDescriptor.Usage.MAP_WRITE));
    }

    @Test
    void validatesSizeAlignmentAndUsage() {
        assertThrows(IllegalArgumentException.class, () -> new BufferResourceDescriptor(
                "test:bad_size", 0, 64, Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.TRANSIENT));
        assertThrows(IllegalArgumentException.class, () -> new BufferResourceDescriptor(
                "test:bad_alignment", 1024, 96, Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.TRANSIENT));
        assertThrows(IllegalArgumentException.class, () -> new BufferResourceDescriptor(
                "test:no_usage", 1024, 64, Set.of(), BufferResourceDescriptor.Lifetime.TRANSIENT));
    }
}
