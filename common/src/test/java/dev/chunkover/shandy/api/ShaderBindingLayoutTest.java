package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShaderBindingLayoutTest {
    private static final Set<ShaderStage> BOTH = Set.of(ShaderStage.VERTEX, ShaderStage.FRAGMENT);

    @Test
    void sortsBindingsAndPreservesTypedContracts() {
        var layout = new ShaderBindingLayout(List.of(
                ShaderBindingLayout.Binding.sampler("linear_sampler", 0, 2, BOTH),
                ShaderBindingLayout.Binding.storageBuffer("particles", 1, 0, 64,
                        ShaderBindingLayout.Access.READ_WRITE, Set.of(ShaderStage.FRAGMENT)),
                ShaderBindingLayout.Binding.uniformBuffer("frame", 0, 0, 256, BOTH),
                ShaderBindingLayout.Binding.sampledTexture("scene", 0, 1,
                        Set.of(RenderResourceDescriptor.Format.RGBA16F), BOTH)));

        assertEquals(List.of("frame", "scene", "linear_sampler", "particles"),
                layout.bindings().stream().map(ShaderBindingLayout.Binding::name).toList());
        assertEquals(ShaderBindingLayout.Kind.STORAGE_BUFFER, layout.bindings().get(3).kind());
        assertEquals(ShaderBindingLayout.Access.READ_WRITE, layout.bindings().get(3).access());
    }

    @Test
    void rejectsDuplicateBindingLocationAndName() {
        var first = ShaderBindingLayout.Binding.sampler("first", 0, 0, BOTH);
        var sameSlot = ShaderBindingLayout.Binding.sampler("second", 0, 0, BOTH);
        assertThrows(IllegalArgumentException.class,
                () -> new ShaderBindingLayout(List.of(first, sameSlot)));

        var sameName = ShaderBindingLayout.Binding.sampler("first", 0, 1, BOTH);
        assertThrows(IllegalArgumentException.class,
                () -> new ShaderBindingLayout(List.of(first, sameName)));
    }

    @Test
    void validatesBufferSizeTextureFormatsAndAccess() {
        assertThrows(IllegalArgumentException.class, () -> new ShaderBindingLayout.Binding(
                "buffer", 0, 0, ShaderBindingLayout.Kind.STORAGE_BUFFER,
                ShaderBindingLayout.Access.READ_WRITE, BOTH, 0, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new ShaderBindingLayout.Binding(
                "texture", 0, 0, ShaderBindingLayout.Kind.SAMPLED_TEXTURE,
                ShaderBindingLayout.Access.READ_ONLY, BOTH, 0, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new ShaderBindingLayout.Binding(
                "sampler", 0, 0, ShaderBindingLayout.Kind.SAMPLER,
                ShaderBindingLayout.Access.READ_ONLY, BOTH, 0, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new ShaderBindingLayout.Binding(
                "invisible", 0, 0, ShaderBindingLayout.Kind.SAMPLER,
                ShaderBindingLayout.Access.NONE, Set.of(), 0, Set.of()));
    }

    @Test
    void exposesImmutableSortedBindings() {
        var layout = new ShaderBindingLayout(List.of(
                ShaderBindingLayout.Binding.sampler("sampler", 0, 0, BOTH)));
        assertThrows(UnsupportedOperationException.class, () -> layout.bindings().clear());
        assertEquals(ShaderBindingLayout.empty(), new ShaderBindingLayout(List.of()));
    }
}
