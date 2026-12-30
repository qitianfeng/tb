package com.tb.common.id;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowflakeIdGeneratorTest {
    @Test
    void generatesUniqueIncreasingIds() {
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(1);
        Set<Long> ids = new HashSet<>();
        long prev = -1;
        for (int i = 0; i < 1000; i++) {
            long id = gen.nextId();
            assertTrue(ids.add(id));
            assertTrue(id > prev);
            prev = id;
        }
        assertEquals(1000, ids.size());
    }

    @Test
    void rejectsInvalidWorkerId() {
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdGenerator(-1));
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdGenerator(1024));
    }
}
