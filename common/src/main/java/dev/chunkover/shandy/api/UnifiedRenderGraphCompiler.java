package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;

/** Merges typed texture and buffer dependency graphs into one deterministic schedule. */
public final class UnifiedRenderGraphCompiler {
    private UnifiedRenderGraphCompiler() {}

    public static CompiledGraph compile(UnifiedRenderGraph graph) {
        if (graph == null) throw new NullPointerException("graph");
        var textures = VersionedRenderGraphCompiler.compile(graph.textures());
        var buffers = VersionedBufferGraphCompiler.compile(graph.buffers());

        Map<String, VersionedRenderGraph.Pass> texturePasses = new LinkedHashMap<>();
        textures.orderedPasses().forEach(pass -> texturePasses.put(pass.id(), pass));
        Map<String, VersionedBufferGraph.Pass> bufferPasses = new LinkedHashMap<>();
        buffers.orderedPasses().forEach(pass -> bufferPasses.put(pass.id(), pass));

        Set<String> ids = new HashSet<>(texturePasses.keySet());
        ids.addAll(bufferPasses.keySet());
        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        ids.forEach(id -> { outgoing.put(id, new HashSet<>()); indegree.put(id, 0); });

        Map<VersionedRenderGraph.ResourceVersion, String> textureProducers = new HashMap<>();
        for (var pass : texturePasses.values()) {
            for (var output : pass.outputs()) textureProducers.put(output.resource(), pass.id());
        }
        for (var pass : texturePasses.values()) {
            for (var input : pass.inputs()) {
                addDependency(textureProducers.get(input.resource()), pass.id(), outgoing, indegree);
            }
        }

        Map<VersionedBufferGraph.BufferVersion, String> bufferProducers = new HashMap<>();
        for (var pass : bufferPasses.values()) {
            for (var output : pass.outputs()) bufferProducers.put(output.resource(), pass.id());
        }
        for (var pass : bufferPasses.values()) {
            for (var input : pass.inputs()) {
                addDependency(bufferProducers.get(input.resource()), pass.id(), outgoing, indegree);
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.naturalOrder());
        indegree.forEach((id, degree) -> { if (degree == 0) ready.add(id); });
        List<Pass> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            ordered.add(new Pass(id, Optional.ofNullable(texturePasses.get(id)),
                    Optional.ofNullable(bufferPasses.get(id))));
            for (String next : outgoing.get(id)) {
                int degree = indegree.compute(next, (key, value) -> value - 1);
                if (degree == 0) ready.add(next);
            }
        }
        if (ordered.size() != ids.size()) {
            throw new IllegalArgumentException("Unified render graph contains a cross-domain dependency cycle");
        }
        return new CompiledGraph(ordered, textures, buffers);
    }

    private static void addDependency(String producer, String consumer,
            Map<String, Set<String>> outgoing, Map<String, Integer> indegree) {
        if (producer != null && !producer.equals(consumer) && outgoing.get(producer).add(consumer)) {
            indegree.compute(consumer, (key, value) -> value + 1);
        }
    }

    public record Pass(String id,
                       Optional<VersionedRenderGraph.Pass> texturePass,
                       Optional<VersionedBufferGraph.Pass> bufferPass) {
        public Pass {
            if (id == null || texturePass == null || bufferPass == null
                    || (texturePass.isEmpty() && bufferPass.isEmpty())) {
                throw new IllegalArgumentException("Unified pass must contain at least one typed pass");
            }
            if (texturePass.isPresent() && !texturePass.get().id().equals(id)
                    || bufferPass.isPresent() && !bufferPass.get().id().equals(id)) {
                throw new IllegalArgumentException("Unified pass IDs must match their typed pass IDs");
            }
            if (texturePass.isPresent() && bufferPass.isPresent()) {
                var textureKind = texturePass.get().kind();
                var bufferKind = bufferPass.get().kind();
                boolean compatible = switch (textureKind) {
                    case GRAPHICS -> bufferKind == VersionedBufferGraph.PassKind.GRAPHICS;
                    case COMPUTE -> bufferKind == VersionedBufferGraph.PassKind.COMPUTE;
                };
                if (!compatible) {
                    throw new IllegalArgumentException("Mixed pass " + id
                            + " must use matching GRAPHICS or COMPUTE kinds; transfer work needs its own pass");
                }
            }
        }
    }

    public record CompiledGraph(List<Pass> orderedPasses,
                                VersionedRenderGraphCompiler.CompiledGraph textures,
                                VersionedBufferGraphCompiler.CompiledGraph buffers) {
        public CompiledGraph {
            orderedPasses = List.copyOf(orderedPasses);
            if (textures == null || buffers == null) throw new NullPointerException("typed graphs");
        }
    }
}
