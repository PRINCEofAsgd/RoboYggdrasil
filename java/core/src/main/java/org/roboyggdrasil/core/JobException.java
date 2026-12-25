package org.roboyggdrasil.core;

import java.io.IOException;

/** 对外返回稳定的错误码与说明，原始异常只用于本地诊断。 */
public final class JobException extends IOException {
    private final Job.ErrorCode code;

    public JobException(Job.ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Job.Failure result() {
        return new Job.Failure(Job.VERSION, code, getMessage());
    }
}
