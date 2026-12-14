package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShaderProgramRegistrationPoolTest {
    @Test
    void sharesOneRegistrationUntilLastLeaseIsReleased() {
        ShaderProgramRegistrationPool pool = new ShaderProgramRegistrationPool();
        ShaderResourceId id = new ShaderResourceId("demo", "post/shared");
        AtomicInteger registrations = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ShaderProgramRegistrationPool.Registrar registrar = (program, profile, parameterized) -> {
            registrations.incrementAndGet();
            return closes::incrementAndGet;
        };

        var first = pool.acquire(id, RenderPassProfile.FULLSCREEN_COLOR, false, registrar);
        var second = pool.acquire(id, RenderPassProfile.FULLSCREEN_COLOR, false, registrar);

        assertEquals(1, registrations.get());
        assertEquals(1, pool.registrationCount());
        first.close();
        first.close();
        assertEquals(0, closes.get());
        assertEquals(1, pool.registrationCount());

        second.close();
        assertEquals(1, closes.get());
        assertEquals(0, pool.registrationCount());
        pool.close();
    }

    @Test
    void rejectsConflictingMetadataWithoutCreatingAnotherRegistration() {
        ShaderProgramRegistrationPool pool = new ShaderProgramRegistrationPool();
        ShaderResourceId id = new ShaderResourceId("demo", "post/conflict");
        AtomicInteger registrations = new AtomicInteger();
        var first = pool.acquire(id, RenderPassProfile.FULLSCREEN_COLOR, false,
                (program, profile, parameterized) -> {
                    registrations.incrementAndGet();
                    return () -> {};
                });

        assertThrows(IllegalArgumentException.class, () -> pool.acquire(
                id, RenderPassProfile.COLOR_ONLY, false,
                (program, profile, parameterized) -> {
                    registrations.incrementAndGet();
                    return () -> {};
                }));
        assertEquals(1, registrations.get());
        first.close();
        pool.close();
    }

    @Test
    void rollsBackReferenceWhenRegistrationFailsAndAllowsRetry() {
        ShaderProgramRegistrationPool pool = new ShaderProgramRegistrationPool();
        ShaderResourceId id = new ShaderResourceId("demo", "post/retry");
        AtomicInteger registrations = new AtomicInteger();

        assertThrows(IllegalStateException.class, () -> pool.acquire(
                id, RenderPassProfile.FULLSCREEN_COLOR, false,
                (program, profile, parameterized) -> {
                    registrations.incrementAndGet();
                    throw new IllegalStateException("registration failed");
                }));
        assertEquals(0, pool.registrationCount());

        var lease = pool.acquire(id, RenderPassProfile.FULLSCREEN_COLOR, false,
                (program, profile, parameterized) -> {
                    registrations.incrementAndGet();
                    return () -> {};
                });
        assertEquals(2, registrations.get());
        lease.close();
        pool.close();
    }

    @Test
    void closeRetiresEveryRegistrationAndRejectsFurtherAcquisition() {
        ShaderProgramRegistrationPool pool = new ShaderProgramRegistrationPool();
        AtomicInteger closes = new AtomicInteger();
        pool.acquire(new ShaderResourceId("demo", "post/a"), RenderPassProfile.FULLSCREEN_COLOR,
                false, (id, profile, parameterized) -> closes::incrementAndGet);
        pool.acquire(new ShaderResourceId("demo", "post/b"), RenderPassProfile.COLOR_ONLY,
                false, (id, profile, parameterized) -> closes::incrementAndGet);

        pool.close();
        pool.close();

        assertEquals(2, closes.get());
        assertThrows(IllegalStateException.class, pool::registrationCount);
    }
}
