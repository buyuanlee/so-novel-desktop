package com.pcdd.sonovel.web.task;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.core.Crawler;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.model.SearchResult;
import com.pcdd.sonovel.parser.SearchParser;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.servlet.DownloadProgressSseServlet;
import lombok.Data;

import java.io.File;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 桌面端下载任务队列管理器
 */
public final class DownloadTaskManager {

    private static final DownloadTaskManager INSTANCE = new DownloadTaskManager();
    private static final Set<String> ALLOWED_FORMATS = Set.of("epub", "txt", "html", "pdf");
    private static final Set<String> ALLOWED_LANGUAGES = Set.of("", "zh-cn", "zh-tw", "zh-hant");

    private final ExecutorService queueExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sonovel-download-queue");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, TaskHolder> tasks = new ConcurrentHashMap<>();
    private final List<String> taskOrder = Collections.synchronizedList(new ArrayList<>());

    private DownloadTaskManager() {
    }

    public static DownloadTaskManager getInstance() {
        return INSTANCE;
    }

    @Data
    public static class DownloadRequest {
        private String url;
        private Integer sourceId;
        private String sourceName;
        private String bookName;
        private String author;
        private String format;
        private String language;
        private Integer concurrency;
    }

    @Data
    public static class BatchResolveRequest {
        private Integer sourceId;
        private List<String> lines;
    }

    @Data
    public static class BatchResolveResult {
        private List<SearchResult> matched;
        private List<String> unmatched;
        private int total;
    }

    @Data
    public static class TaskSnapshot {
        private String taskId;
        private String url;
        private Integer sourceId;
        private String sourceName;
        private String bookName;
        private String author;
        private String format;
        private String language;
        private Integer concurrency;
        private String status;   // QUEUED | RUNNING | DONE | FAILED | CANCELLED
        private String stage;    // queued | toc | downloading | merging | done | error | cancelled
        private long index;
        private long total;
        private String message;
        private String outputFile;
        private String outputPath;
        private Double elapsedSeconds;
        private long createdAt;
        private long updatedAt;
    }

    private static class TaskHolder {
        final TaskSnapshot snapshot;
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        TaskHolder(TaskSnapshot snapshot) {
            this.snapshot = snapshot;
        }
    }

    public TaskSnapshot submit(DownloadRequest req) {
        if (req == null || StrUtil.isBlank(req.getUrl())) {
            throw new IllegalArgumentException("书籍链接 url 不能为空");
        }
        String format = StrUtil.isBlank(req.getFormat())
                ? AppConfigLoader.APP_CONFIG.getExtName()
                : req.getFormat().trim().toLowerCase();
        if (!ALLOWED_FORMATS.contains(format)) {
            throw new IllegalArgumentException("不支持的下载格式: " + format);
        }

        String language = StrUtil.nullToEmpty(req.getLanguage()).trim();
        if (!ALLOWED_LANGUAGES.contains(language.toLowerCase())) {
            throw new IllegalArgumentException("不支持的语言: " + language);
        }

        Integer concurrency = req.getConcurrency();
        if (concurrency != null && (concurrency < 1 || concurrency > 100)) {
            throw new IllegalArgumentException("并发数须在 1~100 之间");
        }

        Rule rule = req.getSourceId() != null && req.getSourceId() > 0
                ? SourceUtils.getRule(req.getSourceId())
                : SourceUtils.getRule(req.getUrl().trim());

        long now = System.currentTimeMillis();
        TaskSnapshot snap = new TaskSnapshot();
        snap.setTaskId(IdUtil.fastSimpleUUID());
        snap.setUrl(req.getUrl().trim());
        snap.setSourceId(rule.getId());
        snap.setSourceName(StrUtil.emptyToDefault(req.getSourceName(), rule.getName()));
        snap.setBookName(StrUtil.emptyToDefault(req.getBookName(), "未命名书籍"));
        snap.setAuthor(StrUtil.nullToEmpty(req.getAuthor()));
        snap.setFormat(format);
        snap.setLanguage(language);
        snap.setConcurrency(concurrency);
        snap.setStatus("QUEUED");
        snap.setStage("queued");
        snap.setIndex(0);
        snap.setTotal(0);
        snap.setMessage("等待队列执行...");
        snap.setCreatedAt(now);
        snap.setUpdatedAt(now);

        TaskHolder holder = new TaskHolder(snap);
        tasks.put(snap.getTaskId(), holder);
        synchronized (taskOrder) {
            taskOrder.add(0, snap.getTaskId());
        }
        broadcast(snap);

        queueExecutor.submit(() -> executeTask(holder));
        return copySnapshot(snap);
    }

    public List<TaskSnapshot> submitAll(List<DownloadRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }
        List<TaskSnapshot> list = new ArrayList<>();
        for (DownloadRequest req : requests) {
            list.add(submit(req));
        }
        return list;
    }

    public List<TaskSnapshot> listTasks() {
        List<String> ids;
        synchronized (taskOrder) {
            ids = new ArrayList<>(taskOrder);
        }
        List<TaskSnapshot> result = new ArrayList<>();
        for (String id : ids) {
            TaskHolder holder = tasks.get(id);
            if (holder != null) {
                synchronized (holder.snapshot) {
                    result.add(copySnapshot(holder.snapshot));
                }
            }
        }
        return result;
    }

    public TaskSnapshot cancel(String taskId) {
        TaskHolder holder = tasks.get(taskId);
        if (holder == null) {
            throw new IllegalArgumentException("任务不存在: " + taskId);
        }
        holder.cancelled.set(true);
        synchronized (holder.snapshot) {
            String status = holder.snapshot.getStatus();
            if ("QUEUED".equals(status)) {
                holder.snapshot.setStatus("CANCELLED");
                holder.snapshot.setStage("cancelled");
                holder.snapshot.setMessage("任务已取消");
                holder.snapshot.setUpdatedAt(System.currentTimeMillis());
                broadcast(holder.snapshot);
            } else if ("RUNNING".equals(status)) {
                holder.snapshot.setMessage("正在取消任务...");
                holder.snapshot.setUpdatedAt(System.currentTimeMillis());
                broadcast(holder.snapshot);
            }
            return copySnapshot(holder.snapshot);
        }
    }

    public int clearFinished() {
        int removed = 0;
        List<String> toRemove = new ArrayList<>();
        for (Map.Entry<String, TaskHolder> entry : tasks.entrySet()) {
            String status = entry.getValue().snapshot.getStatus();
            if ("DONE".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status)) {
                toRemove.add(entry.getKey());
            }
        }
        for (String id : toRemove) {
            tasks.remove(id);
            synchronized (taskOrder) {
                taskOrder.remove(id);
            }
            removed++;
        }
        return removed;
    }

    public BatchResolveResult batchResolve(BatchResolveRequest req) {
        if (req == null || req.getSourceId() == null || req.getSourceId() <= 0) {
            throw new IllegalArgumentException("请先选择有效的书源 ID");
        }
        if (req.getLines() == null || req.getLines().isEmpty()) {
            throw new IllegalArgumentException("请输入至少一条书名信息");
        }

        AppConfig cfg = BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
        cfg.setSourceId(req.getSourceId());
        SearchParser parser = new SearchParser(cfg);

        List<SearchResult> matched = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();
        int validLines = 0;

        for (String rawLine : req.getLines()) {
            String line = StrUtil.trim(rawLine);
            if (StrUtil.isBlank(line) || "#".equals(line)) {
                continue;
            }
            validLines++;
            String[] parts = line.split("\\s+", 2);
            String bookName = parts[0];
            String author = parts.length > 1 ? parts[1].trim() : null;

            List<SearchResult> candidates = parser.parse(bookName);
            Optional<SearchResult> hit = candidates.stream()
                    .filter(sr -> bookName.equals(sr.getBookName())
                            && (StrUtil.isBlank(author) || author.equals(sr.getAuthor())))
                    .findFirst();

            if (hit.isPresent()) {
                matched.add(hit.get());
            } else {
                unmatched.add(line);
            }
        }

        BatchResolveResult res = new BatchResolveResult();
        res.setMatched(matched);
        res.setUnmatched(unmatched);
        res.setTotal(validLines);
        return res;
    }

    private void executeTask(TaskHolder holder) {
        TaskSnapshot snap = holder.snapshot;
        if (holder.cancelled.get()) {
            synchronized (snap) {
                snap.setStatus("CANCELLED");
                snap.setStage("cancelled");
                snap.setMessage("任务已取消");
                snap.setUpdatedAt(System.currentTimeMillis());
                broadcast(snap);
            }
            return;
        }

        synchronized (snap) {
            snap.setStatus("RUNNING");
            snap.setStage("toc");
            snap.setMessage("准备解析目录...");
            snap.setUpdatedAt(System.currentTimeMillis());
            broadcast(snap);
        }

        try {
            AppConfig cfg = BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
            cfg.setSourceId(snap.getSourceId());
            cfg.setExtName(snap.getFormat());
            if (StrUtil.isNotBlank(snap.getLanguage())) {
                cfg.setLanguage(snap.getLanguage());
            }
            if (snap.getConcurrency() != null) {
                cfg.setConcurrency(snap.getConcurrency());
            }
            cfg.setWebEnabled(1);
            cfg.setEnableProgressbar(0);

            Crawler crawler = new Crawler(cfg);
            Crawler.CrawlOutcome outcome = crawler.crawlWithProgress(snap.getUrl(), holder.cancelled,
                    (stage, index, total, message) -> {
                        synchronized (snap) {
                            snap.setStage(stage);
                            snap.setIndex(index);
                            snap.setTotal(total);
                            if (StrUtil.isNotBlank(message)) {
                                snap.setMessage(message);
                            }
                            snap.setUpdatedAt(System.currentTimeMillis());
                            broadcast(snap);
                        }
                    });

            synchronized (snap) {
                snap.setStatus("DONE");
                snap.setStage("done");
                snap.setIndex(outcome.getChapterCount());
                snap.setTotal(outcome.getChapterCount());
                if (StrUtil.isNotBlank(outcome.getBookName())) {
                    snap.setBookName(outcome.getBookName());
                }
                if (StrUtil.isNotBlank(outcome.getAuthor())) {
                    snap.setAuthor(outcome.getAuthor());
                }
                snap.setElapsedSeconds(NumberUtil.round(outcome.getTotalTimeSeconds(), 2).doubleValue());
                snap.setOutputFile(outcome.getOutputFile());
                snap.setOutputPath(new File(cfg.getDownloadPath(), outcome.getOutputFile()).getAbsolutePath());
                snap.setMessage("下载完成（耗时 " + snap.getElapsedSeconds() + "s）");
                snap.setUpdatedAt(System.currentTimeMillis());
                broadcast(snap);
            }
        } catch (CancellationException e) {
            synchronized (snap) {
                snap.setStatus("CANCELLED");
                snap.setStage("cancelled");
                snap.setMessage("任务已取消");
                snap.setUpdatedAt(System.currentTimeMillis());
                broadcast(snap);
            }
        } catch (Throwable t) {
            synchronized (snap) {
                snap.setStatus("FAILED");
                snap.setStage("error");
                snap.setMessage(StrUtil.emptyToDefault(t.getMessage(), t.getClass().getSimpleName()));
                snap.setUpdatedAt(System.currentTimeMillis());
                broadcast(snap);
            }
        }
    }

    private void broadcast(TaskSnapshot snap) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "task-update");
        payload.put("task", copySnapshot(snap));
        payload.put("index", snap.getIndex());
        payload.put("total", snap.getTotal());
        DownloadProgressSseServlet.sendProgress(JSONUtil.toJsonStr(payload));
    }

    private TaskSnapshot copySnapshot(TaskSnapshot src) {
        return BeanUtil.copyProperties(src, TaskSnapshot.class);
    }

}
