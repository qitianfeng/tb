package com.tb.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.app.config.AppConfig;
import com.tb.common.id.SnowflakeIdGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConfigTest {
    private final AppConfig config = new AppConfig();

    @Test
    void jacksonSerializesInstantAsShanghaiIsoOffset() throws Exception {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        config.jacksonCustomizer().customize(builder);
        ObjectMapper mapper = builder.build();
        Instant instant = Instant.parse("2026-12-27T12:00:00Z");
        String json = mapper.writeValueAsString(instant);
        assertEquals("\"2026-12-27T20:00:00+08:00\"", json);
        assertEquals(instant, mapper.readValue("\"2026-12-27T20:00:00+08:00\"", Instant.class));
        assertEquals(instant, mapper.readValue("\"2026-12-27T12:00:00Z\"", Instant.class));
        assertNull(mapper.readValue("\" \"", Instant.class));
    }

    @Test
    void snowflakeBeanValidatesWorkerId() {
        SnowflakeIdGenerator gen = config.snowflakeIdGenerator(5);
        assertTrue(gen.nextId() > 0);
        assertThrows(IllegalArgumentException.class, () -> config.snowflakeIdGenerator(1024));
        assertThrows(IllegalArgumentException.class, () -> config.snowflakeIdGenerator(-1));
    }

    private static class TestCorsRegistry extends CorsRegistry {
        java.util.Map<String, org.springframework.web.cors.CorsConfiguration> configs() {
            return getCorsConfigurations();
        }
    }

    @Test
    void corsConfigurationUsesTrimmedOrigins() {
        TestCorsRegistry registry = new TestCorsRegistry();
        config.corsConfigurer("http://a.test, http://b.test ").addCorsMappings(registry);
        org.springframework.web.cors.CorsConfiguration cors = registry.configs().get("/**");
        assertNotNull(cors);
        assertEquals(java.util.List.of("http://a.test", "http://b.test"), cors.getAllowedOrigins());
        assertTrue(cors.getExposedHeaders().contains("X-Trace-Id"));
        assertEquals(3600L, cors.getMaxAge());
    }
}
