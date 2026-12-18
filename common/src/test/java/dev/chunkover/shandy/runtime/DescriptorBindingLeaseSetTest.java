package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DescriptorBindingLeaseSetTest {
    @Test
    void replacingBindingReleasesOnlyItsPreviousLease() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        List<String> closed = new ArrayList<>();
        AutoCloseable first = () -> closed.add("first");
        AutoCloseable second = () -> closed.add("second");
        AutoCloseable otherBinding = () -> closed.add("other");

        assertNull(leases.replace(2, first));
        assertNull(leases.replace(5, otherBinding));
        assertNull(leases.replace(2, second));

        assertEquals(List.of("first"), closed);
        assertNull(leases.clear(5));
        assertEquals(List.of("first", "other"), closed);
        assertNull(leases.closeAll());
        assertEquals(List.of("first", "other", "second"), closed);
    }

    @Test
    void replacingWithSameLeaseDoesNotCloseIt() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        int[] closeCount = {0};
        AutoCloseable lease = () -> closeCount[0]++;

        assertNull(leases.replace(0, lease));
        assertNull(leases.replace(0, lease));
        assertEquals(0, closeCount[0]);
        assertNull(leases.closeAll());
        assertEquals(1, closeCount[0]);
    }

    @Test
    void failedPreviousLeaseCleanupDoesNotLoseReplacement() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        IllegalStateException cleanupFailure = new IllegalStateException("old lease");
        int[] replacementCloseCount = {0};

        assertNull(leases.replace(4, () -> { throw cleanupFailure; }));
        assertSame(cleanupFailure, leases.replace(4, () -> replacementCloseCount[0]++));

        assertEquals(0, replacementCloseCount[0]);
        assertNull(leases.closeAll());
        assertEquals(1, replacementCloseCount[0]);
    }

    @Test
    void clearingBindingRemovesLeaseEvenWhenCleanupFails() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        IllegalStateException cleanupFailure = new IllegalStateException("lease");
        assertNull(leases.replace(3, () -> { throw cleanupFailure; }));

        assertSame(cleanupFailure, leases.clear(3));
        assertNull(leases.closeAll());
    }

    @Test
    void closeAllRunsInReverseOrderAndAggregatesFailures() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        List<String> closed = new ArrayList<>();
        IllegalStateException firstFailure = new IllegalStateException("first");
        IllegalArgumentException secondFailure = new IllegalArgumentException("second");

        leases.replace(0, () -> { closed.add("first"); throw firstFailure; });
        leases.replace(1, () -> { closed.add("second"); throw secondFailure; });
        leases.replace(2, () -> closed.add("third"));

        Throwable failure = leases.closeAll();

        assertSame(secondFailure, failure);
        assertArrayEquals(new Throwable[]{firstFailure}, failure.getSuppressed());
        assertEquals(List.of("third", "second", "first"), closed);
        assertNull(leases.closeAll());
    }

    @Test
    void closeAllContinuesWhenMultipleLeasesThrowTheSameFailureInstance() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        IllegalStateException sharedFailure = new IllegalStateException("shared cleanup failure");
        List<String> closed = new ArrayList<>();

        leases.replace(0, () -> { closed.add("first"); throw sharedFailure; });
        leases.replace(1, () -> { closed.add("second"); throw sharedFailure; });
        leases.replace(2, () -> closed.add("third"));

        Throwable failure = assertDoesNotThrow(leases::closeAll);

        assertSame(sharedFailure, failure);
        assertEquals(0, failure.getSuppressed().length);
        assertEquals(List.of("third", "second", "first"), closed);
        assertNull(leases.closeAll());
    }

    @Test
    void closeAllPreservesLeasesRegisteredReentrantlyDuringCleanup() {
        DescriptorBindingLeaseSet leases = new DescriptorBindingLeaseSet();
        List<String> closed = new ArrayList<>();
        AutoCloseable reentrantLease = () -> closed.add("reentrant");

        leases.replace(0, () -> {
            closed.add("original");
            leases.replace(1, reentrantLease);
        });

        assertNull(leases.closeAll());
        assertEquals(List.of("original"), closed);

        assertNull(leases.closeAll());
        assertEquals(List.of("original", "reentrant"), closed);
    }

}
