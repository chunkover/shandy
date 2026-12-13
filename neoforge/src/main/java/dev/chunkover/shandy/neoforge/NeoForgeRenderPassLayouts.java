package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.chunkover.shandy.api.RenderPassProfile;
import net.minecraft.client.renderer.RenderPassLayouts;

import java.util.Objects;

/**
 * Maps Shandy's portable standard profiles to Minecraft 26.4 render layouts.
 */
public final class NeoForgeRenderPassLayouts {
    private NeoForgeRenderPassLayouts() {
    }

    /**
     * Returns the first subpass for the selected standard layout.
     *
     * <p>The caller must ensure that the active render pass has the same
     * attachment formats and topology. This method does not inspect or adapt
     * a live target.</p>
     */
    public static RenderPassLayout.Subpass firstSubpass(RenderPassProfile profile) {
        Objects.requireNonNull(profile, "profile");
        RenderPassLayout layout = switch (profile) {
            case COLOR_ONLY -> RenderPassLayouts.COLOR_ONLY;
            case COLOR_DEPTH -> RenderPassLayouts.COLOR_DEPTH;
            case DEPTH_ONLY -> RenderPassLayouts.DEPTH_ONLY;
        };
        return layout.subpass(0);
    }
}
