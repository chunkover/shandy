package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ResourceRegistryTest {
    @Test
    void registersAndAcquiresCurrentResource() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        ResourceHandle handle = registry.register(
                "minecraft:main_color", ResourceOwner.MINECRAFT,
                ResourceLifetime.IMPORTED, "framebuffer", null);

        try (ResourceLease<String> lease = registry.acquire(handle)) {
            assertEquals("framebuffer", lease.value());
            assertEquals(1, registry.registeredCount());
        }
        registry.close();
    }

    @Test
    void neverDestroysBorrowedMinecraftResources() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        AtomicInteger calls = new AtomicInteger();
        registry.register("minecraft:depth", ResourceOwner.MINECRAFT,
                ResourceLifetime.IMPORTED, "depth", null);

        registry.close();
        assertEquals(0, calls.get());
    }

    @Test
    void destroysOwnedResourceWhenInvalidatedWithoutLeases() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        AtomicInteger calls = new AtomicInteger();
        registry.register("shandy:temporary", ResourceOwner.SHANDY,
                ResourceLifetime.TRANSIENT, "texture", calls::incrementAndGet);

        registry.invalidate();
        assertEquals(1, calls.get());
        assertEquals(0, registry.registeredCount());
    }

    @Test
    void defersDestructionUntilOutstandingLeaseCloses() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        AtomicInteger calls = new AtomicInteger();
        ResourceHandle handle = registry.register("shandy:persistent",
                ResourceOwner.SHANDY, ResourceLifetime.PERSISTENT,
                "texture", calls::incrementAndGet);
        ResourceLease<String> lease = registry.acquire(handle);

        registry.invalidate();
        assertEquals(0, calls.get());
        assertEquals("texture", lease.value());
        assertThrows(IllegalStateException.class, () -> registry.acquire(handle));

        lease.close();
        assertEquals(1, calls.get());
        lease.close();
        assertEquals(1, calls.get());
    }

    @Test
    void rejectsStaleHandlesAfterInvalidation() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        ResourceHandle handle = registry.register("minecraft:color",
                ResourceOwner.MINECRAFT, ResourceLifetime.IMPORTED, "target", null);

        registry.invalidate();

        assertThrows(IllegalStateException.class, () -> registry.acquire(handle));
        registry.close();
    }

    @Test
    void closeInvalidatesHandlesAndIsIdempotent() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();
        AtomicInteger calls = new AtomicInteger();
        ResourceHandle handle = registry.register("shandy:history",
                ResourceOwner.SHANDY, ResourceLifetime.HISTORY,
                "history", calls::incrementAndGet);

        registry.close();
        registry.close();

        assertEquals(1, calls.get());
        assertTrue(registry.isClosed());
        assertThrows(IllegalStateException.class, () -> registry.acquire(handle));
        assertThrows(IllegalStateException.class, () -> registry.register(
                "another", ResourceOwner.MINECRAFT, ResourceLifetime.IMPORTED, "value", null));
    }

    @Test
    void validatesOwnershipAndRegistrationArguments() {
        ResourceRegistry<String> registry = new ResourceRegistry<>();

        assertThrows(IllegalArgumentException.class, () -> registry.register(
                "shandy:missing-destroyer", ResourceOwner.SHANDY,
                ResourceLifetime.TRANSIENT, "value", null));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                "minecraft:has-destroyer", ResourceOwner.MINECRAFT,
                ResourceLifetime.IMPORTED, "value", () -> { }));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                " ", ResourceOwner.MINECRAFT, ResourceLifetime.IMPORTED, "value", null));
        registry.close();
    }
}
