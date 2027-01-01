package com.tb.app.config;

import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.tb.app.security.AdminRoleInterceptor;
import com.tb.common.id.SnowflakeIdGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Configuration
public class AppConfig {
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
            .withZone(ZoneId.of("Asia/Shanghai"));

    @Bean
    public SnowflakeIdGenerator snowflakeIdGenerator(@Value("${tb.snowflake.worker-id:0}") long workerId) {
        return new SnowflakeIdGenerator(workerId);
    }

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule();
            module.addSerializer(Instant.class, new JsonSerializer<>() {
                @Override
                public void serialize(Instant value, com.fasterxml.jackson.core.JsonGenerator gen,
                                      SerializerProvider serializers) throws IOException {
                    gen.writeString(ISO.format(value));
                }
            });
            module.addDeserializer(Instant.class, new JsonDeserializer<>() {
                @Override
                public Instant deserialize(com.fasterxml.jackson.core.JsonParser p, DeserializationContext ctxt) throws IOException {
                    String text = p.getValueAsString();
                    if (text == null || text.isBlank()) return null;
                    try {
                        return java.time.OffsetDateTime.parse(text).toInstant();
                    } catch (Exception e) {
                        return Instant.parse(text);
                    }
                }
            });
            builder.modulesToInstall(module);
        };
    }

    @Bean
    public WebMvcConfigurer corsConfigurer(@Value("${tb.cors.origins:http://localhost:5173,http://localhost:5174,http://localhost:5175}") String origins) {
        String[] allowed = origins.split(",");
        for (int i = 0; i < allowed.length; i++) allowed[i] = allowed[i].trim();
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/**")
                        .allowedOrigins(allowed)
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                        .allowedHeaders("*")
                        .exposedHeaders("X-Trace-Id")
                        .allowCredentials(false)
                        .maxAge(3600);
            }

            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new AdminRoleInterceptor()).addPathPatterns("/api/admin/**");
            }
        };
    }
}
