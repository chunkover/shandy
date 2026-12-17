package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Narrow, typed bridge to RenderPearl's active backend.
 *
 * <p>The target field is private in Minecraft 26.4. Keeping access in one
 * accessor avoids reflection and prevents the rest of Shandy from depending
 * on RenderPearl frontend internals.</p>
 */
@Mixin(FrontendGpuDevice.class)
public interface FrontendGpuDeviceAccessor {
    @Accessor("backend")
    GpuDeviceBackend shandy$getBackend();
}
