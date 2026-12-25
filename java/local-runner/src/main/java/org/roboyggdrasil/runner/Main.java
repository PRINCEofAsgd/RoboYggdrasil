package org.roboyggdrasil.runner;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.roboyggdrasil.connect.LeRobotImporter;
import org.roboyggdrasil.core.*;
import org.roboyggdrasil.quality.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.roboyggdrasil.core.Job.ErrorCode.*;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        try {
            if (args.length >= 2 && args[0].equals("inspect") && args.length <= 3) {
                Studio.start(Path.of(args[1]), args.length == 3 ? Path.of(args[2]) : null);
                return;
            }
            if (args.length != 1 && args.length != 3) throw new JobException(INVALID_REQUEST,
                    "用法：请求文件 [数据源 修订] 或 inspect 报告目录 [基线目录]", null);
            var request = JsonCodec.readRequest(Files.readString(Path.of(args[0])));
            if ((request instanceof Job.Import) != (args.length == 3)) {
                throw new JobException(INVALID_REQUEST, "仅导入作业需要另传数据源及不可变修订", null);
            }
            Job.Result result = switch (request) {
                case Job.Import job -> LeRobotImporter.run(job, args[1], args[2]);
                case Job.Check job -> Quality.run(job, MediaProbe.ffprobe());
                case Job.Compare job -> new Job.Compared(1, new JsonMapper().valueToTree(Comparison.compare(
                        Report.open(Path.of(job.previous())), Report.open(Path.of(job.current())))));
            };
            System.out.println(JsonCodec.write(result));
        } catch (Exception e) {
            var failure = e instanceof JobException job ? job.result() : new Job.Failure(1,
                    e instanceof IOException ? INPUT_UNREADABLE : INVALID_REQUEST, "无法读取请求或执行本地作业");
            System.err.println(failure.code() + " " + failure.message());
            if (Boolean.getBoolean("roboyggdrasil.debug")) e.printStackTrace(System.err);
            try {
                System.out.println(JsonCodec.write(failure));
            } catch (IOException ignored) {
                System.err.println("无法写入错误结果");
            }
            System.exit(2);
        }
    }
}
