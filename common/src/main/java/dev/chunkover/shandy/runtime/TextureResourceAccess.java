package dev.chunkover.shandy.runtime;

/**
 * Backend-neutral access to a texture resource's native view.
 *
 * <p>The returned view is intentionally opaque to common code. Loader-side
 * pass recorders may cast it to their native GPU texture-view type.</p>
 */
public interface TextureResourceAccess {
    int width();
    int height();
    Object view();
}
