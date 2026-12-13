package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import java.util.Objects;

/**
 * Owns a resizable RGBA8 render target for Shandy fullscreen passes.
 *
 * <p>Every method that creates, replaces, exposes, or destroys GPU resources
 * must be called on Minecraft's render thread. Resize is transactional:
 * replacement resources are fully allocated before the old target is retired.
 * The returned texture and view are borrowed and must not be closed by callers.</p>
 */
final class MinecraftFullscreenTarget implements AutoCloseable {
    private GpuTexture texture;
    private GpuTextureView view;
    private int width;
    private int height;

    MinecraftFullscreenTarget(GpuDevice device, int width, int height) {
        resize(device, width, height);
    }

    void resize(GpuDevice device, int requestedWidth, int requestedHeight) {
        Objects.requireNonNull(device, "device");
        if (requestedWidth <= 0 || requestedHeight <= 0) {
            throw new IllegalArgumentException("Fullscreen target dimensions must be positive");
        }
        if (texture != null && width == requestedWidth && height == requestedHeight) {
            return;
        }

        GpuTexture replacementTexture = device.createTexture(
                "Shandy Fullscreen Intermediate",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                requestedWidth,
                requestedHeight,
                1,
                1
        );
        GpuTextureView replacementView;
        try {
            replacementView = device.createTextureView(replacementTexture);
        } catch (RuntimeException | Error failure) {
            try {
                replacementTexture.close();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }

        GpuTexture previousTexture = texture;
        GpuTextureView previousView = view;
        texture = replacementTexture;
        view = replacementView;
        width = requestedWidth;
        height = requestedHeight;
        closePair(previousTexture, previousView);
    }

    GpuTexture texture() {
        ensureOpen();
        return texture;
    }

    GpuTextureView view() {
        ensureOpen();
        return view;
    }

    int width() {
        ensureOpen();
        return width;
    }

    int height() {
        ensureOpen();
        return height;
    }

    boolean isAllocated() {
        return texture != null;
    }

    @Override
    public void close() {
        GpuTexture previousTexture = texture;
        GpuTextureView previousView = view;
        texture = null;
        view = null;
        width = 0;
        height = 0;
        closePair(previousTexture, previousView);
    }

    private void ensureOpen() {
        if (texture == null || view == null) {
            throw new IllegalStateException("Fullscreen target is closed");
        }
    }

    private static void closePair(GpuTexture texture, GpuTextureView view) {
        Throwable failure = null;
        if (view != null) {
            try {
                view.close();
            } catch (RuntimeException | Error closeFailure) {
                failure = closeFailure;
            }
        }
        if (texture != null) {
            try {
                texture.close();
            } catch (RuntimeException | Error closeFailure) {
                if (failure == null) {
                    failure = closeFailure;
                } else {
                    failure.addSuppressed(closeFailure);
                }
            }
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
    }
}
