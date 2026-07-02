package kz.roadmonitor;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Проверяет, что контекст Spring поднимается и JPA-маппинги (H2, PostgreSQL-режим) корректны. */
@SpringBootTest
@ActiveProfiles("test")
class RoadMonitorApplicationTests {

    @Test
    void contextLoads() {
    }
}
