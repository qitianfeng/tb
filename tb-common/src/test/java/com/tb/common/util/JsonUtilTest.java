package com.tb.common.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonUtilTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void toJsonEscapesSpecialCharactersIntoValidJson() throws Exception {
        String value = "a\\b\nc\"d\t";
        String json = JsonUtil.toJson(Map.of("reason", value));
        JsonNode node = MAPPER.readTree(json);
        assertEquals(value, node.path("reason").asText());
    }

    @Test
    void reasonDetailHandlesNullAndSpecialReason() throws Exception {
        assertEquals("", MAPPER.readTree(JsonUtil.reasonDetail(null)).path("reason").asText());
        String value = "a\\b\nc\"d\t";
        assertEquals(value, MAPPER.readTree(JsonUtil.reasonDetail(value)).path("reason").asText());
    }

    @Test
    void toJsonFallsBackToEmptyObjectWhenSerializationFails() {
        Map<String, Object> selfReferencing = new HashMap<>();
        selfReferencing.put("self", selfReferencing);
        assertEquals("{}", JsonUtil.toJson(selfReferencing));
    }
}
