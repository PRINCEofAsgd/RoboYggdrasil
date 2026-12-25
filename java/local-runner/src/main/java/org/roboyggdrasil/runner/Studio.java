package org.roboyggdrasil.runner;

import org.roboyggdrasil.connect.LeRobotDataset;
import org.roboyggdrasil.core.JsonCodec;
import org.roboyggdrasil.core.Job;
import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.quality.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

@SpringBootConfiguration
@EnableAutoConfiguration
@Import(Studio.Api.class)
public class Studio {
    record Session(Report report, Comparison comparison, LeRobotDataset data, Previews previews) {}

    static void start(Path root, Path previous) throws IOException {
        var report = Report.open(root);
        var diff = previous == null ? null : Comparison.compare(Report.open(previous), report);
        var dataset = LeRobotDataset.open(Path.of(report.run().manifest()));
        var meta = dataset.manifest().metadata();
        if (!report.run().source().equals(meta.path("source").asText())
                || !report.run().revision().equals(meta.path("revision").asText())) {
            throw new JobException(Job.ErrorCode.INPUT_UNREADABLE, "清单与报告来源不一致", null);
        }
        if (Studio.class.getResource("/static/index.html") == null) {
            throw new JobException(Job.ErrorCode.INPUT_UNREADABLE, "请先构建 Studio 前端再打包 JAR", null);
        }
        var session = new Session(report, diff, dataset, new Previews(dataset, root));
        var app = new SpringApplication(Studio.class);
        app.setBannerMode(Banner.Mode.OFF);
        app.setLogStartupInfo(false);
        app.addInitializers(ctx -> ctx.getBeanFactory().registerSingleton("studioSession", session));
        var ctx = (ServletWebServerApplicationContext) app.run("--server.address=127.0.0.1", "--server.port=0",
                "--spring.config.location=optional:classpath:/studio.properties", "--logging.level.root=OFF",
                "--spring.web.resources.static-locations=classpath:/static/", "--server.error.include-message=never");
        System.out.println(JsonCodec.write(Map.of("url", "http://127.0.0.1:" + ctx.getWebServer().getPort() + "/")));
        System.out.flush();
    }

    @Bean
    OncePerRequestFilter localOnly() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws IOException, ServletException {
                String origin = request.getHeader("Origin");
                String host = "127.0.0.1:" + request.getLocalPort();
                if (!host.equals(request.getHeader("Host")) || (origin != null && !origin.equals("http://" + host))
                        || !Set.of("GET", "HEAD").contains(request.getMethod())) {
                    response.sendError(403);
                    return;
                }
                response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("Content-Security-Policy", "default-src 'self'; media-src 'self' blob:; "
                        + "style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'");
                chain.doFilter(request, response);
            }
        };
    }

    @RestController
    @RequestMapping("/api")
    static class Api {
        private final Session session;
        private final Set<Long> ids = new TreeSet<>();

        Api(Session session) {
            this.session = session;
            session.report.coverage().forEach(c -> ids.add(c.episode()));
        }

        @GetMapping("/report")
        Map<String, Object> report() {
            var report = session.report;
            return Map.of("run", report.run(), "coverage", report.coverage(), "summary", report.summary(),
                    "episodes", ids, "hasComparison", session.comparison != null);
        }

        @GetMapping("/comparison")
        Comparison comparison() {
            if (session.comparison == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            return session.comparison;
        }

        @GetMapping("/findings")
        Map<String, Object> findings(@RequestParam(value="episode", required=false) Long episode,
                @RequestParam(value="rule", required=false) String rule,
                @RequestParam(value="severity", required=false) String severity,
                @RequestParam(value="page", defaultValue="1") int page,
                @RequestParam(value="size", defaultValue="20") int size) {
            if (page < 1 || size < 1 || size > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (episode != null) episode(episode);
            var items = session.report.findings().stream()
                    .filter(f -> episode == null || episode == f.episode())
                    .filter(f -> rule == null || rule.equals(f.rule()))
                    .filter(f -> severity == null || severity.equals(f.severity())).toList();
            return Map.of("total", items.size(), "items", items.stream().skip((page - 1L) * size).limit(size).toList());
        }

        private LeRobotDataset.Episode episode(long id) {
            var ep = session.data.episodes().get(id);
            if (ep == null || !ids.contains(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            return ep;
        }

        @GetMapping("/episodes/{id}")
        Map<String, Object> rows(@PathVariable("id") long id) {
            var ep = episode(id);
            var result = new LinkedHashMap<String, Object>();
            result.put("episode", ep);
            try {
                result.put("rows", org.roboyggdrasil.connect.Samples.read(session.data, id).rows());
            } catch (IOException e) {
                result.put("rows", List.of());
                result.put("error", "源行不可读或区间冲突");
            }
            return result;
        }

        @GetMapping("/episodes/{id}/media/{camera}")
        ResponseEntity<?> media(@PathVariable("id") long id, @PathVariable("camera") String camera,
                                @RequestParam(value="atUs", required=false) Long atUs) {
            var clip = episode(id).cameras().get(camera);
            if (clip == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            if (clip.media().isEmpty() || (atUs != null && !clip.media().get().contains(atUs))) {
                return ResponseEntity.status(416).body(Map.of("error", "片段边界缺失或位置越界"));
            }
            try {
                var path = session.previews.get(clip);
                return ResponseEntity.ok().contentType(MediaType.valueOf("video/mp4"))
                        .header("X-Source-Start-Us", clip.startUs().toString())
                        .header("X-Source-End-Us", clip.endUs().toString())
                        .body(new FileSystemResource(path));
            } catch (IOException e) {
                return ResponseEntity.unprocessableEntity().body(Map.of("error", e instanceof Previews.Failure
                        ? e.getMessage() : "无法生成预览，请检查 FFmpeg 和可写缓存"));
            }
        }
    }
}
