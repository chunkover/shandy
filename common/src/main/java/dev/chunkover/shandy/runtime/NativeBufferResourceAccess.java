package dev.chunkover.shandy.runtime;

/**
 * Optional native-handle view of a backend-neutral GPU buffer.
 *
 * <p>Loader-side pass recorders may cast the opaque handle to the native
 * graphics API buffer type. The common runtime never interprets the handle.</p>
 */
public interface NativeBufferResourceAccess extends BufferResourceAccess {
    Object nativeBuffer();
}
