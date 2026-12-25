package org.roboyggdrasil.core;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.roboyggdrasil.core.Job.ErrorCode.*;

class JsonCodecTest {
    @Test
    void legacyManifestStillRoundTripsWithoutMetadata() throws IOException {
        String json = """
                {"sourceRoot":"/source","files":[{"path":"rows.parquet","version":"v1"}]}
                """.strip();
        var legacy = JsonCodec.readManifest(json);
        assertTrue(legacy.metadata().isEmpty());
        assertEquals(json, JsonCodec.write(legacy));
        var metadata = new JsonMapper().createObjectNode().put("revision", "a");
        var extended = new SourceManifest(legacy.sourceRoot(), legacy.files(), metadata);
        metadata.put("revision", "b");
        assertEquals("a", JsonCodec.readManifest(JsonCodec.write(extended)).metadata().get("revision").asText());
    }

    private String sample(String name) throws IOException {
        try (var input = getClass().getResourceAsStream("/jobs/" + name + ".json")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "check", "compare", "compared", "imported", "checked", "failed"})
    void roundTrip(String name) throws IOException {
        String json = sample(name);
        Object job = switch (name) {
            case "import", "check", "compare" -> JsonCodec.readRequest(json);
            default -> JsonCodec.readResult(json);
        };
        var mapper = new JsonMapper();
        assertEquals(mapper.readTree(json), mapper.readTree(JsonCodec.write(job)));
    }

    @Test
    void findingsDoNotFailExecution() throws IOException {
        assertEquals(new Job.Checked(1, "runs/check", 2), JsonCodec.readResult(sample("checked")));
        assertEquals(new Job.Failure(1, OUTPUT_CONFLICT, "目标已存在"), JsonCodec.readResult(sample("failed")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{", "{}", "{\"formatVersion\":1,\"type\":\"unknown\"}",
            "{\"formatVersion\":1,\"formatVersion\":1}", "{\"formatVersion\":\"1\"}"})
    void invalidJson(String input) {
        assertEquals(INVALID_REQUEST, assertThrows(JobException.class, () -> JsonCodec.readRequest(input)).result().code());
    }

    @Test
    void validatesVersionAndRequiredFields() throws IOException {
        var input = sample("check");
        var future = input.replace("Version\": 1", "Version\": 2");
        assertEquals(UNSUPPORTED_FORMAT, assertThrows(JobException.class,
                () -> JsonCodec.readRequest(future)).result().code());
        for (var bad : new String[]{input.replace("\"fromEpisode\": 0,", ""), input.replace(": 2,", ": 0,"),
                input.replace("\"v1\"", "123"), input.replace("\"v1\"", "\" \""), input + "{}",
                input.replace(": 2,", ": 2.5,"), input.replace("\"parameters\"", "\"typo\"")}) {
            assertEquals(INVALID_REQUEST, assertThrows(JobException.class,
                    () -> JsonCodec.readRequest(bad)).result().code());
        }
        assertThrows(JobException.class, () -> JsonCodec.readResult(sample("checked").replace(":2}", ":-1}")));
    }
}
