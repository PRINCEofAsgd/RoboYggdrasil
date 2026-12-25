package org.roboyggdrasil.core;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Objects;

public final class Job {
    public static final int VERSION = 1;

    private Job() {}

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = Import.class, name = "import"),
            @JsonSubTypes.Type(value = Check.class, name = "check"),
            @JsonSubTypes.Type(value = Compare.class, name = "compare")
    })
    public sealed interface Request permits Import, Check, Compare {
        int formatVersion();
    }

    public record Compare(int formatVersion, String previous, String current) implements Request {
        public Compare {
            validate(formatVersion, previous, current);
        }
    }

    public record Import(int formatVersion, String sourceDirectory, String outputManifest) implements Request {
        public Import {
            validate(formatVersion, sourceDirectory, outputManifest);
        }
    }

    /** 原轨迹编号范围为 [fromEpisode, toEpisode)。 */
    public record Check(int formatVersion, String manifest, long fromEpisode, long toEpisode,
                        String ruleVersion, ObjectNode parameters, String reportDirectory) implements Request {
        public Check {
            validate(formatVersion, manifest, ruleVersion, reportDirectory);
            if (fromEpisode < 0 || fromEpisode >= toEpisode || parameters == null) {
                throw new IllegalArgumentException("需要有效的轨迹范围和规则参数对象");
            }
            parameters = parameters.deepCopy();
        }

        @Override
        public ObjectNode parameters() {
            return parameters.deepCopy();
        }
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "status")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = Imported.class, name = "imported"),
            @JsonSubTypes.Type(value = Checked.class, name = "checked"),
            @JsonSubTypes.Type(value = Failure.class, name = "failed"),
            @JsonSubTypes.Type(value = Compared.class, name = "compared")
    })
    public sealed interface Result permits Imported, Checked, Failure, Compared {
        int formatVersion();
    }

    public record Compared(int formatVersion, ObjectNode differences) implements Result {
        public Compared {
            validate(formatVersion);
            Objects.requireNonNull(differences);
        }
    }

    public record Imported(int formatVersion, String manifest) implements Result {
        public Imported {
            validate(formatVersion, manifest);
        }
    }

    public record Checked(int formatVersion, String reportDirectory, long findingCount) implements Result {
        public Checked {
            validate(formatVersion, reportDirectory);
            if (findingCount < 0) {
                throw new IllegalArgumentException("异常数不能为负");
            }
        }
    }

    public enum ErrorCode {
        INVALID_REQUEST, UNSUPPORTED_FORMAT, INPUT_UNREADABLE, OUTPUT_CONFLICT, OUTPUT_INVALID, OUTPUT_IO
    }

    public record Failure(int formatVersion, ErrorCode code, String message) implements Result {
        public Failure {
            validate(formatVersion, message);
            Objects.requireNonNull(code);
        }
    }

    private static void validate(int version, String... fields) {
        if (version != VERSION) {
            throw new IllegalArgumentException("不支持的作业版本");
        }
        for (String field : fields) {
            if (field == null || field.isBlank() || field.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("作业文本字段缺失或无效");
            }
        }
    }
}
