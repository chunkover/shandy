package dev.chunkover.shandy.neoforge;

import dev.chunkover.shandy.runtime.DelegatingRenderThreadExecutor;
import dev.chunkover.shandy.runtime.RenderThreadExecutor;
import net.minecraft.client.Minecraft;

import java.util.Objects;

/**
 * NeoForge-side adapter for Minecraft's client event loop.
 *
 * <p>Minecraft 26.4's client loop owns the client/render thread. All actual
 * scheduling is delegated to {@link Minecraft#execute(Runnable)}; Shandy does
 * not create or manage a separate rendering thread.</p>
 */
public final class NeoForgeRenderThreadExecutor implements RenderThreadExecutor {
    private final DelegatingRenderThreadExecutor delegate;

    public NeoForgeRenderThreadExecutor(Minecraft minecraft) {
        Objects.requireNonNull(minecraft, "minecraft");
        this.delegate = new DelegatingRenderThreadExecutor(
                minecraft::isSameThread,
                minecraft::execute
        );
    }

    @Override
    public boolean isRenderThread() {
        return delegate.isRenderThread();
    }

    @Override
    public java.util.concurrent.CompletableFuture<Void> submit(Runnable task) {
        return delegate.submit(task);
    }
}
