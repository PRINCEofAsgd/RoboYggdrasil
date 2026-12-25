package org.roboyggdrasil.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;

import static org.roboyggdrasil.core.Job.ErrorCode.*;

public final class JsonCodec {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(LogicalType.Textual, config -> {
                for (var shape : new CoercionInputShape[]{CoercionInputShape.Boolean,
                        CoercionInputShape.Float, CoercionInputShape.Integer}) {
                    config.setCoercion(shape, CoercionAction.Fail);
                }
            }).build();

    private JsonCodec() {}

    public static String write(Object value) throws JsonProcessingException {
        return JSON.writeValueAsString(value);
    }

    public static SourceManifest readManifest(String json) throws JsonProcessingException {
        var root = JSON.readTree(json);
        if (!(root instanceof com.fasterxml.jackson.databind.node.ObjectNode manifest)) {
            throw new IllegalArgumentException("清单必须为对象");
        }
        // M1.1 清单只包含源目录和文件列表，作业协议仍按原规则严格校验。
        if (!manifest.has("metadata")) {
            manifest.putObject("metadata");
        }
        return JSON.treeToValue(manifest, SourceManifest.class);
    }

    public static Job.Request readRequest(String json) throws JobException {
        return readJob(json, Job.Request.class);
    }

    public static Job.Result readResult(String json) throws JobException {
        return readJob(json, Job.Result.class);
    }

    private static <T> T readJob(String json, Class<T> type) throws JobException {
        try {
            var root = JSON.readTree(json);
            var version = root.path("formatVersion");
            if (!version.isIntegralNumber()) {
                throw new IllegalArgumentException("格式版本必须为整数");
            }
            if (!version.canConvertToInt() || version.intValue() != Job.VERSION) {
                throw new JobException(UNSUPPORTED_FORMAT, "不支持的作业格式版本", null);
            }
            return JSON.treeToValue(root, type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new JobException(INVALID_REQUEST, "作业 JSON 或字段无效", e);
        }
    }
}
