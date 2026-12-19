package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class ComputePipelineRuntimeTest {
    private static ComputePipelineDescriptor descriptor() {
        return new ComputePipelineDescriptor(ShaderResourceId.parse("example:compute/main"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));
    }

    private static ShaderSourceMap sources(String body) {
        return ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "#version 450\nlayout(local_size_x=8, local_size_y=4, local_size_z=2) in;\n" + body)
                .build();
    }

    @Test
    void compilesPublishesAndRetiresPipelinesAfterOutstandingDispatchLease() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run,
                (ignored, source) -> CompletableFuture.completedFuture(Optional.of(new TestPipeline())));

        var reload = runtime.reload(descriptor()).join();
        assertTrue(reload.published());
        assertEquals(1, runtime.generation());

        var lease = runtime.acquire();
        var replacement = runtime.reload(descriptor()).join();
        assertTrue(replacement.published());
        assertFalse(lease.value().closed);
        lease.close();
        try (var active = runtime.acquire()) {
            assertNotNull(active.value());
        }

        runtime.close();
        repository.close();
    }

    @Test
    void invalidSourceDoesNotInvokeCompilerOrReplaceCurrentPipeline() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var first = new TestPipeline();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run,
                (ignored, source) -> {
                    calls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.of(first));
                });
        assertTrue(runtime.reload(descriptor()).join().published());

        repository.publish(ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "#version 450\nlayout(local_size_x=1, local_size_y=1, local_size_z=1) in;\nvoid main() {}")
                .build());
        var rejected = runtime.reload(descriptor()).join();
        assertFalse(rejected.published());
        assertEquals(ComputeShaderValidator.Code.WORKGROUP_SIZE_MISMATCH,
                rejected.validationDiagnostic().orElseThrow().code());
        assertEquals(1, calls.get());
        assertFalse(first.closed);

        runtime.close();
        repository.close();
    }

    @Test
    void keepsSourceSnapshotLeasedUntilCompilationCompletes() {
        var repository = new ShaderSourceRepository();
        var oldDisposed = new java.util.concurrent.atomic.AtomicInteger();
        repository.publish(sources("void main() {}"), oldDisposed::incrementAndGet);
        var compilation = new CompletableFuture<Optional<TestPipeline>>();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, (ignored, source) -> compilation);

        var reload = runtime.reload(descriptor());
        repository.publish(sources("void main() { uint x = 1u; }"));
        assertEquals(0, oldDisposed.get());

        compilation.complete(Optional.of(new TestPipeline()));
        assertTrue(reload.join().published());
        assertEquals(1, oldDisposed.get());

        runtime.close();
        repository.close();
    }


    @Test
    void retainsPipelineUntilGpuCompletionAndClosesRecordingBatchAfterSubmit() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        var batchClosed = new java.util.concurrent.atomic.AtomicBoolean();
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() { batchClosed.set(true); }
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var execution = runtime.beginExecution();
        var gpuCompletion = execution.submit();

        assertTrue(batchClosed.get(), "recording batch should close after submission");
        assertFalse(pipeline.closed, "pipeline must remain alive while GPU work is in flight");
        assertFalse(gpuCompletion.toCompletableFuture().isDone());

        runtime.close(); // Retire cache ownership while the submitted dispatch still holds its lease.
        assertFalse(pipeline.closed, "cache retirement must not destroy an in-flight pipeline");
        completion.complete(null);
        gpuCompletion.toCompletableFuture().join();
        assertTrue(pipeline.closed, "pipeline should retire after GPU completion");

        repository.close();
    }

    @Test
    void drainWaitsForPendingCompilationAndCandidateRetirement() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var compilation = new CompletableFuture<Optional<TestPipeline>>();
        var pendingDisposals = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var dispatcher = new DrainableDisposalDispatcher(pendingDisposals::add);
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, dispatcher, (ignored, source) -> compilation);

        var reload = runtime.reload(descriptor());
        runtime.close();
        var drained = dispatcher.beginShutdown();
        assertFalse(drained.toCompletableFuture().isDone(),
                "shutdown must account for an outstanding asynchronous compilation");

        compilation.complete(Optional.of(pipeline));
        assertFalse(drained.toCompletableFuture().isDone(),
                "candidate disposal must be included in the shutdown drain");
        assertEquals(1, pendingDisposals.size());
        assertFalse(pipeline.closed, "unpublished pipeline candidate remains alive until its disposal task runs");
        pendingDisposals.remove().run();
        assertTrue(pipeline.closed, "unpublished pipeline candidate is retired by its queued disposal task");
        assertFalse(reload.join().published());
        drained.toCompletableFuture().join();
        repository.close();
    }

    @Test
    void drainsComputeWorkAndNestedPipelineDisposalBeforeShutdownCompletes() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        var pendingDisposals = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var dispatcher = new DrainableDisposalDispatcher(pendingDisposals::add);
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() {}
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, dispatcher, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var gpuCompletion = runtime.beginExecution().submit();
        runtime.close();
        var drained = dispatcher.beginShutdown();
        assertFalse(drained.toCompletableFuture().isDone(),
                "shutdown must wait for submitted GPU work");
        assertThrows(IllegalStateException.class, dispatcher::acquireWork);

        completion.complete(null);
        assertEquals(1, pendingDisposals.size(),
                "GPU completion must enqueue render-thread cleanup");
        assertFalse(drained.toCompletableFuture().isDone());

        pendingDisposals.remove().run();
        gpuCompletion.toCompletableFuture().join();
        assertFalse(pipeline.closed,
                "native pipeline destruction is a separately queued disposal task");
        assertEquals(1, pendingDisposals.size());
        assertFalse(drained.toCompletableFuture().isDone(),
                "nested pipeline disposal must also be included in the drain");

        pendingDisposals.remove().run();
        assertTrue(pipeline.closed);
        drained.toCompletableFuture().join();
        assertEquals(0, dispatcher.activeWorkCount());
        assertEquals(0, dispatcher.pendingTaskCount());
        repository.close();
    }

    @Test
    void sharedPipelineSurvivesUntilEveryConcurrentDispatchCompletes() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var firstCompletion = new CompletableFuture<Void>();
        var secondCompletion = new CompletableFuture<Void>();
        var batches = new java.util.concurrent.atomic.AtomicInteger();
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                var index = batches.getAndIncrement();
                var completion = index == 0 ? firstCompletion : secondCompletion;
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() {}
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var firstDispatch = runtime.beginExecution().submit();
        var secondDispatch = runtime.beginExecution().submit();
        runtime.close();
        assertFalse(pipeline.closed, "both in-flight dispatches retain the shared pipeline");

        firstCompletion.complete(null);
        firstDispatch.toCompletableFuture().join();
        assertFalse(pipeline.closed,
                "one completed dispatch must not release the pipeline still used by another dispatch");
        assertFalse(secondDispatch.toCompletableFuture().isDone());

        secondCompletion.complete(null);
        secondDispatch.toCompletableFuture().join();
        assertTrue(pipeline.closed, "pipeline retires after the final dispatch completes");
        repository.close();
    }

    @Test
    void marshalsGpuCompletionCleanupThroughDisposalDispatcher() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        var pendingDisposals = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() {}
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, pendingDisposals::add, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var gpuCompletion = runtime.beginExecution().submit();
        runtime.close();
        assertFalse(pipeline.closed, "in-flight pipeline must survive cache retirement");

        completion.complete(null);
        assertFalse(pipeline.closed,
                "GPU completion callback must not directly dispose render-thread resources");
        assertFalse(gpuCompletion.toCompletableFuture().isDone(),
                "completion stage must include render-thread cleanup");
        assertEquals(1, pendingDisposals.size());

        pendingDisposals.remove().run();
        gpuCompletion.toCompletableFuture().join();
        assertFalse(pipeline.closed,
                "pipeline destruction is separately queued by the cache disposal dispatcher");
        assertEquals(1, pendingDisposals.size(),
                "releasing the final pipeline lease should enqueue native pipeline disposal");
        pendingDisposals.remove().run();
        assertTrue(pipeline.closed, "pipeline retires after its disposal task executes");

        repository.close();
    }

    @Test
    void doesNotReleaseRenderThreadResourcesWhenCompletionDispatchIsRejected() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        var dispatchFailure = new IllegalStateException("render-thread dispatcher is shutting down");
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() {}
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, task -> { throw dispatchFailure; }, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var gpuCompletion = runtime.beginExecution().submit();
        runtime.close();
        assertFalse(pipeline.closed, "in-flight pipeline must survive cache retirement");

        completion.complete(null);
        var reported = assertThrows(java.util.concurrent.CompletionException.class,
                () -> gpuCompletion.toCompletableFuture().join());
        assertSame(dispatchFailure, reported.getCause());
        assertFalse(pipeline.closed,
                "resources must not be closed on the arbitrary GPU completion thread after dispatch rejection");

        repository.close();
    }

    @Test
    void releasesPipelineWhenGpuCompletionFails() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() {}
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var gpuCompletion = runtime.beginExecution().submit();
        assertFalse(pipeline.closed);
        runtime.close();
        assertFalse(pipeline.closed, "cache retirement must wait for failed in-flight work to settle");

        completion.completeExceptionally(new IllegalStateException("GPU execution failed"));
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> gpuCompletion.toCompletableFuture().join());
        assertTrue(pipeline.closed, "pipeline lease must be released on failed GPU completion");

        repository.close();
    }

    @Test
    void defersPipelineRetirementWhenRecordingBatchCloseFailsAfterSubmission() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var pipeline = new TestPipeline();
        var completion = new CompletableFuture<Void>();
        var closeFailure = new IllegalStateException("recording batch cleanup failed");
        ComputeExecutionBackend<TestPipeline> backend = new ComputeExecutionBackend<>() {
            @Override public dev.chunkover.shandy.api.ComputeLimits limits() {
                return dev.chunkover.shandy.api.ComputeLimits.conservativeDefaults();
            }
            @Override public CompletableFuture<Optional<TestPipeline>> compile(
                    ComputePipelineDescriptor ignored, ShaderProgramPreprocessor.StageSource source) {
                return CompletableFuture.completedFuture(Optional.of(pipeline));
            }
            @Override public Batch<TestPipeline> beginBatch() {
                return new Batch<>() {
                    @Override public void dispatch(TestPipeline ignored,
                            dev.chunkover.shandy.api.ComputeDispatch dispatch,
                            ShaderBindingResolver.ResolvedBindings bindings) {}
                    @Override public void memoryBarrier(Set<Barrier> barriers) {}
                    @Override public java.util.concurrent.CompletionStage<Void> submit() {
                        return completion;
                    }
                    @Override public void close() { throw closeFailure; }
                };
            }
        };
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);

        assertTrue(runtime.reload(descriptor()).join().published());
        var gpuCompletion = runtime.beginExecution().submit();
        assertFalse(gpuCompletion.toCompletableFuture().isDone(),
                "batch cleanup failure must not release resources before GPU completion");
        runtime.close();
        assertFalse(pipeline.closed, "in-flight pipeline must survive cache retirement");

        completion.complete(null);
        var reported = assertThrows(java.util.concurrent.CompletionException.class,
                () -> gpuCompletion.toCompletableFuture().join());
        assertSame(closeFailure, reported.getCause());
        assertTrue(pipeline.closed, "pipeline lease must be released after GPU completion");

        repository.close();
    }

    @Test
    void disposesCompiledCandidateWhenSourceSnapshotCleanupFails() {
        var repository = new ShaderSourceRepository();
        var cleanupFailure = new IllegalStateException("source snapshot cleanup failed");
        repository.publish(sources("void main() {}"), () -> { throw cleanupFailure; });
        var pipeline = new TestPipeline();
        var compilation = new CompletableFuture<Optional<TestPipeline>>();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, (ignored, source) -> compilation);

        var reload = runtime.reload(descriptor());
        repository.publish(sources("void main() { uint x = 1u; }"));
        compilation.complete(Optional.of(pipeline));

        var reported = assertThrows(java.util.concurrent.CompletionException.class, reload::join);
        assertSame(cleanupFailure, reported.getCause());
        assertTrue(pipeline.closed,
                "a compiled candidate must be disposed when its source lease cannot be released");

        runtime.close();
        repository.close();
    }

    @Test
    void shutdownAsyncStopsAdmissionAndWaitsForCompilationCandidateDisposal() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var candidate = new TestPipeline();
        var compilation = new CompletableFuture<Optional<TestPipeline>>();
        var pendingDisposals = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var dispatcher = new DrainableDisposalDispatcher(pendingDisposals::add);
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, dispatcher, (ignored, source) -> compilation);

        var reload = runtime.reload(descriptor());
        var shutdown = runtime.shutdownAsync();
        assertFalse(shutdown.toCompletableFuture().isDone(),
                "shutdown must wait for work admitted before shutdown");
        assertThrows(IllegalStateException.class, () -> runtime.reload(descriptor()),
                "closed runtimes must reject new reloads");

        compilation.complete(Optional.of(candidate));
        assertFalse(shutdown.toCompletableFuture().isDone(),
                "shutdown must wait for disposal of an unpublished compile candidate");
        assertEquals(1, pendingDisposals.size());
        assertFalse(candidate.closed);

        pendingDisposals.remove().run();
        assertFalse(reload.join().published());
        assertTrue(candidate.closed);
        shutdown.toCompletableFuture().join();
        assertEquals(0, dispatcher.activeWorkCount());
        assertEquals(0, dispatcher.pendingTaskCount());

        repository.close();
    }

    private static final class TestPipeline implements AutoCloseable {
        private boolean closed;
        @Override public void close() { closed = true; }
    }
}
