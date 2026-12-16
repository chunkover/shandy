package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.chunkover.shandy.api.RenderPassProfile;
import net.minecraft.client.renderer.RenderPassLayouts;

import java.util.Objects;

/**
 * Maps Shandy's portable render-pass profiles to Minecraft 26.4 render layouts.
 */
public final class NeoForgeRenderPassLayouts {
    private NeoForgeRenderPassLayouts() {
    }

    /**
     * Returns the first subpass for the selected layout.
     *
     * <p>For standard profiles, the caller must ensure that the active render
     * pass has the same attachment formats and topology. FULLSCREEN_COLOR is
     * an explicit Shandy-owned RGBA8 off-screen layout.</p>
     */
    public static RenderPassLayout.Subpass firstSubpass(RenderPassProfile profile) {
        Objects.requireNonNull(profile, "profile");
        RenderPassLayout layout = switch (profile) {
            case COLOR_ONLY -> RenderPassLayouts.COLOR_ONLY;
            case COLOR_DEPTH -> RenderPassLayouts.COLOR_DEPTH;
            case DEPTH_ONLY -> RenderPassLayouts.DEPTH_ONLY;
            case FULLSCREEN_COLOR -> MinecraftFullscreenPass.layout();
            case FULLSCREEN_COLOR_RGBA16F -> MinecraftFullscreenPass.layout(
                    dev.chunkover.shandy.api.RenderResourceDescriptor.Format.RGBA16F);
            case FULLSCREEN_COLOR_DEPTH -> MinecraftFullscreenPass.layout(
                    dev.chunkover.shandy.api.RenderResourceDescriptor.Format.RGBA8, true);
            case FULLSCREEN_COLOR_RGBA16F_DEPTH -> MinecraftFullscreenPass.layout(
                    dev.chunkover.shandy.api.RenderResourceDescriptor.Format.RGBA16F, true);
        };
        return layout.subpass(0);
    }
}
