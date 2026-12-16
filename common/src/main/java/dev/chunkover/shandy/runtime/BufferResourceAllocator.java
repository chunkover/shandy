package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Creates and owns one backend-neutral GPU buffer allocation.
 *
 * <p>Native creation is supplied by the backend factory. The registry provides
 * epoch validation, scoped leases, render-thread destruction routing, and
 * deferred destruction while commands still retain a lease.</p>
 */
public final class BufferResourceAllocator {
    private BufferResourceAllocator() {}

    public static <T> Allocation<T> allocate(
            BufferResourceDescriptor descriptor,
            ResourceRegistry<T> registry,
            ResourceFactory<T> factory
    ) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(factory, "factory");
        T value = Objects.requireNonNull(factory.create(descriptor),
                "Buffer resource factory returned null");
        ResourceHandle handle;
        try {
            handle = registry.register(
                    descriptor.id(), ResourceOwner.SHANDY, toRegistryLifetime(descriptor.lifetime()),
                    value, () -> factory.destroy(value));
        } catch (RuntimeException | Error registrationFailure) {
            try {
                factory.destroy(value);
            } catch (RuntimeException | Error cleanupFailure) {
                registrationFailure.addSuppressed(cleanupFailure);
            }
            throw registrationFailure;
        }
        return new Allocation<>(descriptor, registry, handle);
    }

    private static ResourceLifetime toRegistryLifetime(BufferResourceDescriptor.Lifetime lifetime) {
        return switch (lifetime) {
            case TRANSIENT -> ResourceLifetime.TRANSIENT;
            case PERSISTENT -> ResourceLifetime.PERSISTENT;
            case EXPORTED -> ResourceLifetime.EXPORTED;
        };
    }

    @FunctionalInterface
    public interface ResourceFactory<T> {
        T create(BufferResourceDescriptor descriptor);

        default void destroy(T buffer) {}
    }

    public static final class Allocation<T> implements AutoCloseable {
        private final BufferResourceDescriptor descriptor;
        private final ResourceRegistry<T> registry;
        private final ResourceHandle handle;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Allocation(BufferResourceDescriptor descriptor, ResourceRegistry<T> registry,
                           ResourceHandle handle) {
            this.descriptor = descriptor;
            this.registry = registry;
            this.handle = handle;
        }

        public BufferResourceDescriptor descriptor() { return descriptor; }
        public ResourceHandle handle() { return handle; }

        public ResourceLease<T> acquire() {
            if (closed.get()) throw new IllegalStateException("Buffer allocation is closed");
            return registry.acquire(handle);
        }

        @Override public void close() {
            if (closed.compareAndSet(false, true)) registry.unregister(handle);
        }
    }
}
