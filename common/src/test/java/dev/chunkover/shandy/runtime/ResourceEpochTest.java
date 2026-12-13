package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResourceEpochTest {
    @Test
    void tokenRemainsCurrentUntilInvalidation() {
        ResourceEpoch epoch = new ResourceEpoch();
        ResourceEpochToken token = epoch.currentToken();

        assertTrue(epoch.isCurrent(token));
        epoch.requireCurrent(token);
    }

    @Test
    void invalidationMakesEarlierTokensStale() {
        ResourceEpoch epoch = new ResourceEpoch();
        ResourceEpochToken oldToken = epoch.currentToken();

        ResourceEpochToken newToken = epoch.invalidate();

        assertFalse(epoch.isCurrent(oldToken));
        assertTrue(epoch.isCurrent(newToken));
        assertEquals(oldToken.generation() + 1, newToken.generation());
        assertThrows(IllegalStateException.class, () -> epoch.requireCurrent(oldToken));
    }

    @Test
    void rejectsNullToken() {
        ResourceEpoch epoch = new ResourceEpoch();

        assertFalse(epoch.isCurrent(null));
        assertThrows(NullPointerException.class, () -> epoch.requireCurrent(null));
    }

    @Test
    void tokensCannotUseNegativeGenerations() {
        assertThrows(IllegalArgumentException.class, () -> new ResourceEpochToken(-1));
    }
}
