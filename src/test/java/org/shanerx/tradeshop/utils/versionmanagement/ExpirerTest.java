package org.shanerx.tradeshop.utils.versionmanagement;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The DEV-build expiry decision, without a server: what stage a build is in, and what a build
 * date that cannot be read does.
 */
class ExpirerTest {

    private static final LocalDateTime BUILT = LocalDateTime.of(2026, 8, 11, 3, 30, 0);

    @Test
    void aNewBuildIsFresh() {
        assertEquals(Expirer.Stage.FRESH, Expirer.stageOf(BUILT, BUILT.plusDays(1)));
    }

    @Test
    void aBuildPastHalfItsLifeWarnsButKeepsRunning() {
        assertEquals(Expirer.Stage.WARNING, Expirer.stageOf(BUILT, BUILT.plusDays(Expirer.WARN_AFTER_DAYS).plusMinutes(1)));
        assertEquals(Expirer.Stage.WARNING, Expirer.stageOf(BUILT, BUILT.plusDays(Expirer.EXPIRE_AFTER_DAYS)));
    }

    @Test
    void aBuildPastItsLifeIsExpired() {
        assertEquals(Expirer.Stage.EXPIRED, Expirer.stageOf(BUILT, BUILT.plusDays(Expirer.EXPIRE_AFTER_DAYS).plusMinutes(1)));
    }

    @Test
    void theMavenTimestampFormatParses() {
        assertEquals(BUILT, Expirer.parseBuildTime("2026-08-11T03.30.00"));
    }

    @Test
    void anUnreadableBuildDateIsIgnoredRatherThanThrown() {
        assertNull(Expirer.parseBuildTime(null));
        assertNull(Expirer.parseBuildTime(""));
        assertNull(Expirer.parseBuildTime("${timeStamp}"));
        assertNull(Expirer.parseBuildTime("not a date"));
    }
}
