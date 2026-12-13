package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceHandleTest {
    @Test
    void describesImportedMinecraftResourceWithoutExposingGpuObject() {
        ResourceHandle handle = new ResourceHandle(
                UUID.randomUUID(), "minecraft:main_color",
                ResourceOwner.MINECRAFT,
                ResourceLifetime.IMPORTED,
                new ResourceEpochToken(3)
        );

        assertEquals("minecraft:main_color", handle.id());
        assertEquals(ResourceOwner.MINECRAFT, handle.owner());
        assertEquals(ResourceLifetime.IMPORTED, handle.lifetime());
        assertEquals(new ResourceEpochToken(3), handle.epoch());
    }

    @Test
    void describesShandyOwnedPersistentResource() {
        ResourceHandle handle = new ResourceHandle(
                UUID.randomUUID(), "shandy:blur_ping",
                ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT,
                new ResourceEpochToken(0)
        );

        assertEquals(ResourceOwner.SHANDY, handle.owner());
        assertEquals(ResourceLifetime.PERSISTENT, handle.lifetime());
    }

    @Test
    void rejectsInvalidHandleFields() {
        ResourceEpochToken epoch = new ResourceEpochToken(0);

        assertThrows(NullPointerException.class,
                () -> new ResourceHandle(UUID.randomUUID(), null, ResourceOwner.SHANDY, ResourceLifetime.TRANSIENT, epoch));
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceHandle(UUID.randomUUID(), " ", ResourceOwner.SHANDY, ResourceLifetime.TRANSIENT, epoch));
        assertThrows(NullPointerException.class,
                () -> new ResourceHandle(UUID.randomUUID(), "id", null, ResourceLifetime.TRANSIENT, epoch));
        assertThrows(NullPointerException.class,
                () -> new ResourceHandle(UUID.randomUUID(), "id", ResourceOwner.SHANDY, null, epoch));
        assertThrows(NullPointerException.class,
                () -> new ResourceHandle(UUID.randomUUID(), "id", ResourceOwner.SHANDY, ResourceLifetime.TRANSIENT, null));
    }
}
