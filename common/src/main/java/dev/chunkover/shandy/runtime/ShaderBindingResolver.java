package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Resolves a declared shader binding layout against one already-bound graph pass.
 *
 * <p>This is the common validation and binding-resolution layer. Native
 * bind-group creation remains the responsibility of the loader backend.</p>
 */
public final class ShaderBindingResolver {
    private ShaderBindingResolver() {}

    public static ResolvedBindings resolve(
            ShaderBindingLayout layout,
            UnifiedRenderGraphExecutor.PassContext context,
            Map<String, ?> samplers) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(samplers, "samplers");

        var pass = context.pass();
        Set<ShaderStage> allowedStages;
        if (pass.texturePass().isPresent()
                && pass.texturePass().get().kind() == VersionedRenderGraph.PassKind.COMPUTE
                || pass.bufferPass().isPresent()
                && pass.bufferPass().get().kind() == VersionedBufferGraph.PassKind.COMPUTE) {
            allowedStages = Set.of(ShaderStage.COMPUTE);
        } else if (pass.texturePass().isPresent()
                && pass.texturePass().get().kind() == VersionedRenderGraph.PassKind.GRAPHICS
                || pass.bufferPass().isPresent()
                && pass.bufferPass().get().kind() == VersionedBufferGraph.PassKind.GRAPHICS) {
            allowedStages = Set.of(ShaderStage.VERTEX, ShaderStage.FRAGMENT);
        } else {
            if (!layout.bindings().isEmpty()) {
                throw new IllegalArgumentException("Transfer passes cannot declare shader bindings");
            }
            allowedStages = Set.of();
        }

        Map<String, Object> suppliedSamplers = new LinkedHashMap<>();
        samplers.forEach((name, value) -> {
            Objects.requireNonNull(name, "sampler name");
            if (value == null) throw new IllegalArgumentException("Sampler value cannot be null: " + name);
            suppliedSamplers.put(name, value);
        });

        List<ResolvedBinding> resolved = new ArrayList<>();
        for (ShaderBindingLayout.Binding binding : layout.bindings()) {
            if (!allowedStages.containsAll(binding.visibility())) {
                throw new IllegalArgumentException("Binding visibility is incompatible with pass kind: "
                        + binding.name());
            }
            switch (binding.kind()) {
                case UNIFORM_BUFFER -> resolved.add(resolveBufferInput(binding, context,
                        VersionedBufferGraph.ReadAccess.UNIFORM, BufferResourceDescriptor.Usage.UNIFORM));
                case STORAGE_BUFFER -> resolveStorageBuffer(binding, context, resolved);
                case SAMPLED_TEXTURE -> resolved.add(resolveTextureInput(binding, context,
                        VersionedRenderGraph.InputAccess.SAMPLED, RenderResourceDescriptor.Usage.SAMPLED));
                case STORAGE_TEXTURE -> resolveStorageTexture(binding, context, resolved);
                case SAMPLER -> {
                    Object sampler = suppliedSamplers.remove(binding.name());
                    if (sampler == null) {
                        throw new IllegalArgumentException("Missing sampler binding: " + binding.name());
                    }
                    resolved.add(new ResolvedBinding(binding, Direction.SAMPLER, sampler));
                }
            }
        }
        if (!suppliedSamplers.isEmpty()) {
            throw new IllegalArgumentException("Sampler values supplied for undeclared bindings: "
                    + suppliedSamplers.keySet());
        }
        return new ResolvedBindings(resolved);
    }

    private static void resolveStorageBuffer(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, List<ResolvedBinding> output) {
        switch (binding.access()) {
            case READ_ONLY -> output.add(resolveBufferInput(binding, context,
                    VersionedBufferGraph.ReadAccess.STORAGE, BufferResourceDescriptor.Usage.STORAGE));
            case WRITE_ONLY -> output.add(resolveBufferOutput(binding, context,
                    VersionedBufferGraph.WriteAccess.STORAGE, BufferResourceDescriptor.Usage.STORAGE));
            case READ_WRITE -> {
                output.add(resolveBufferInput(binding, context,
                        VersionedBufferGraph.ReadAccess.STORAGE, BufferResourceDescriptor.Usage.STORAGE));
                output.add(resolveBufferOutput(binding, context,
                        VersionedBufferGraph.WriteAccess.STORAGE, BufferResourceDescriptor.Usage.STORAGE));
            }
            case NONE -> throw new IllegalArgumentException("Storage buffer requires an access mode");
        }
    }

    private static void resolveStorageTexture(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, List<ResolvedBinding> output) {
        switch (binding.access()) {
            case READ_ONLY -> output.add(resolveTextureInput(binding, context,
                    VersionedRenderGraph.InputAccess.STORAGE_READ, RenderResourceDescriptor.Usage.STORAGE));
            case WRITE_ONLY -> output.add(resolveTextureOutput(binding, context,
                    RenderResourceDescriptor.Usage.STORAGE));
            case READ_WRITE -> {
                output.add(resolveTextureInput(binding, context,
                        VersionedRenderGraph.InputAccess.STORAGE_READ, RenderResourceDescriptor.Usage.STORAGE));
                output.add(resolveTextureOutput(binding, context, RenderResourceDescriptor.Usage.STORAGE));
            }
            case NONE -> throw new IllegalArgumentException("Storage texture requires an access mode");
        }
    }

    private static ResolvedBinding resolveBufferInput(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, VersionedBufferGraph.ReadAccess expectedAccess,
            BufferResourceDescriptor.Usage expectedUsage) {
        var slot = context.pass().bufferPass().orElseThrow(() ->
                missing(binding, "buffer input")).inputs().stream()
                .filter(candidate -> candidate.name().equals(binding.name())).findFirst()
                .orElseThrow(() -> missing(binding, "buffer input"));
        if (slot.access() != expectedAccess) throw mismatch(binding, "buffer input access");
        var bound = context.bufferInput(binding.name());
        requireBufferDescriptor(binding, bound.descriptor(), expectedUsage);
        return new ResolvedBinding(binding, Direction.INPUT, bound);
    }

    private static ResolvedBinding resolveBufferOutput(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, VersionedBufferGraph.WriteAccess expectedAccess,
            BufferResourceDescriptor.Usage expectedUsage) {
        var slot = context.pass().bufferPass().orElseThrow(() ->
                missing(binding, "buffer output")).outputs().stream()
                .filter(candidate -> candidate.name().equals(binding.name())).findFirst()
                .orElseThrow(() -> missing(binding, "buffer output"));
        if (slot.access() != expectedAccess) throw mismatch(binding, "buffer output access");
        var bound = context.bufferOutput(binding.name());
        requireBufferDescriptor(binding, bound.descriptor(), expectedUsage);
        return new ResolvedBinding(binding, Direction.OUTPUT, bound);
    }

    private static void requireBufferDescriptor(ShaderBindingLayout.Binding binding,
            BufferResourceDescriptor descriptor, BufferResourceDescriptor.Usage usage) {
        if (!descriptor.usages().contains(usage)) throw mismatch(binding, "buffer usage " + usage);
        if (descriptor.byteSize() < binding.minBindingSize()) throw mismatch(binding, "minimum buffer binding size");
    }

    private static ResolvedBinding resolveTextureInput(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, VersionedRenderGraph.InputAccess expectedAccess,
            RenderResourceDescriptor.Usage expectedUsage) {
        var slot = context.pass().texturePass().orElseThrow(() ->
                missing(binding, "texture input")).inputs().stream()
                .filter(candidate -> candidate.name().equals(binding.name())).findFirst()
                .orElseThrow(() -> missing(binding, "texture input"));
        if (slot.access() != expectedAccess) throw mismatch(binding, "texture input access");
        var bound = context.textureInput(binding.name());
        requireTextureDescriptor(binding, bound.descriptor(), expectedUsage);
        return new ResolvedBinding(binding, Direction.INPUT, bound);
    }

    private static ResolvedBinding resolveTextureOutput(ShaderBindingLayout.Binding binding,
            UnifiedRenderGraphExecutor.PassContext context, RenderResourceDescriptor.Usage expectedUsage) {
        var pass = context.pass().texturePass().orElseThrow(() ->
                missing(binding, "texture output"));
        var slot = pass.outputs().stream().filter(candidate -> candidate.name().equals(binding.name()))
                .findFirst().orElseThrow(() -> missing(binding, "texture output"));
        if (pass.kind() != VersionedRenderGraph.PassKind.COMPUTE
                || slot.attachmentOps().load() != VersionedRenderGraph.AttachmentLoadOp.DONT_CARE) {
            throw mismatch(binding, "storage texture output must be a compute storage write");
        }
        var bound = context.textureOutput(binding.name());
        requireTextureDescriptor(binding, bound.descriptor(), expectedUsage);
        return new ResolvedBinding(binding, Direction.OUTPUT, bound);
    }

    private static void requireTextureDescriptor(ShaderBindingLayout.Binding binding,
            RenderResourceDescriptor descriptor, RenderResourceDescriptor.Usage usage) {
        if (!descriptor.usages().contains(usage)) throw mismatch(binding, "texture usage " + usage);
        if (!binding.textureFormats().contains(descriptor.format())) throw mismatch(binding, "texture format");
    }

    private static IllegalArgumentException missing(ShaderBindingLayout.Binding binding, String direction) {
        return new IllegalArgumentException("Missing " + direction + " graph slot for shader binding: "
                + binding.name());
    }

    private static IllegalArgumentException mismatch(ShaderBindingLayout.Binding binding, String property) {
        return new IllegalArgumentException("Graph slot is incompatible with shader binding "
                + binding.name() + ": " + property);
    }

    public enum Direction { INPUT, OUTPUT, SAMPLER }

    public record ResolvedBinding(ShaderBindingLayout.Binding declaration, Direction direction, Object resource) {
        public ResolvedBinding {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(resource, "resource");
        }
    }

    public record ResolvedBindings(List<ResolvedBinding> bindings) {
        public ResolvedBindings {
            bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        }
        public ResolvedBinding require(String name, Direction direction) {
            return bindings.stream().filter(binding -> binding.declaration().name().equals(name)
                    && binding.direction() == direction).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "No resolved shader binding " + name + " (" + direction + ")"));
        }
    }
}
