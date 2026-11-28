package com.pcdd.sonovel.web.task;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.io.FileUtil;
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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 桌面端下载任务队列管理器（支持持久化、重启恢复、断点续传、暂停/继续与多书并发）
 */
public final class DownloadTaskManager {

    private static final DownloadTaskManager INSTANCE = new DownloadTaskManager();
    private static final Set<String> ALLOWED_FORMATS = Set.of("epub", "txt", "html", "pdf");
    private static final Set<String> ALLOWED_LANGUAGES = Set.of("", "zh-cn", "zh-tw", "zh-hant");

    private final ExecutorService workerPool = Executors.newVirtualThreadPerTaskExecutor();
    private final Object slotLock = new Object();
    private final Object persistLock = new Object();
    private int activeRunningCount = 0;

    private final Map<String, TaskHolder> tasks = new ConcurrentHashMap<>();
    private final List<String> taskOrder = Collections.synchronizedList(new ArrayList<>());
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final AtomicLong lastPersistAt = new AtomicLong(0L);
    private volatile Path persistencePath = defaultPersistencePath();

    private DownloadTaskManager() {
        loadAndRestore();
        Runtime.getRuntime().addShutdownHook(new Thread(this::onJvmShutdown, "sonovel-task-persist-hook"));
    }

    public static DownloadTaskManager getInstance() {
        return INSTANCE;
    }

    private static Path defaultPersistencePath() {
        return AppConfigLoader.resolveAppHomeDir().resolve("tasks.json");
    }

    /**
     * 供单元测试指定临时持久化文件
     */
    public synchronized void reconfigurePersistenceForTest(Path path, boolean restore) {
        this.persistencePath = path;
        this.tasks.clear();
        synchronized (this.taskOrder) {
            this.taskOrder.clear();
        }
        this.shuttingDown.set(false);
        if (restore) {
            loadAndRestore();
        }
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
        private String speedMode; // rule | balanced | turbo
        private Integer overrideRuleCrawl;
        private Integer minInterval;
        private Integer maxInterval;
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
        private String speedMode;
        private int effectiveConcurrency;
        private String status;   // QUEUED | RUNNING | PAUSED | DONE | FAILED | CANCELLED
        private String stage;    // queued | toc | downloading | merging | paused | done | error | cancelled
        private long index;
        private long total;
        private long downloadedBytes;
        private long estimatedTotalBytes;
        private long outputSizeBytes;
        private double chaptersPerSecond;
        private long etaSeconds;
        private String message;
        private String outputFile;
        private String outputPath;
        private Double elapsedSeconds;
        private long createdAt;
        private long updatedAt;
    }

    @Data
    public static class PersistedTask {
        private TaskSnapshot snapshot;
        private DownloadRequest request;
    }

    @Data
    public static class PersistedState {
        private List<PersistedTask> tasks;
    }

    private static class TaskHolder {
        final TaskSnapshot snapshot;
        final DownloadRequest request;
        final AtomicBoolean paused = new AtomicBoolean(false);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        volatile long downloadStartedAt = 0L;

        TaskHolder(TaskSnapshot snapshot, DownloadRequest request) {
            this.snapshot = snapshot;
            this.request = request;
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
        snap.setSpeedMode(StrUtil.blankToDefault(req.getSpeedMode(), "rule"));
        snap.setStatus("QUEUED");
        snap.setStage("queued");
        snap.setIndex(0);
        snap.setTotal(0);
        snap.setEtaSeconds(-1);
        snap.setMessage("等待队列调度...");
        snap.setCreatedAt(now);
        snap.setUpdatedAt(now);

        TaskHolder holder = new TaskHolder(snap, BeanUtil.copyProperties(req, DownloadRequest.class));
        tasks.put(snap.getTaskId(), holder);
        synchronized (taskOrder) {
            taskOrder.add(0, snap.getTaskId());
        }
        persistNow();
        broadcast(snap);

        workerPool.submit(() -> runWithConcurrencySlot(holder));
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

    public TaskSnapshot pause(String taskId) {
        TaskHolder holder = tasks.get(taskId);
        if (holder == null) {
            throw new IllegalArgumentException("任务不存在: " + taskId);
        }
        holder.paused.set(true);
        synchronized (slotLock) {
            slotLock.notifyAll();
        }
        synchronized (holder.snapshot) {
            String status = holder.snapshot.getStatus();
            if ("QUEUED".equals(status)) {
                holder.snapshot.setStatus("PAUSED");
                holder.snapshot.setStage("paused");
                holder.snapshot.setEtaSeconds(-1);
                holder.snapshot.setChaptersPerSecond(0);
                holder.snapshot.setMessage("已暂停（可随时继续下载）");
                holder.snapshot.setUpdatedAt(System.currentTimeMillis());
                persistNow();
                broadcast(holder.snapshot);
            } else if ("RUNNING".equals(status)) {
                holder.snapshot.setMessage("正在暂停并保留已下章节...");
                holder.snapshot.setUpdatedAt(System.currentTimeMillis());
                broadcast(holder.snapshot);
            }
            return copySnapshot(holder.snapshot);
        }
    }

    public TaskSnapshot resume(String taskId) {
        TaskHolder holder = tasks.get(taskId);
        if (holder == null) {
            throw new IllegalArgumentException("任务不存在: " + taskId);
        }
        synchronized (holder.snapshot) {
            String status = holder.snapshot.getStatus();
            if ("RUNNING".equals(status) || "QUEUED".equals(status)) {
                return copySnapshot(holder.snapshot);
            }
            holder.paused.set(false);
            holder.cancelled.set(false);
            holder.downloadStartedAt = 0L;
            holder.snapshot.setStatus("QUEUED");
            holder.snapshot.setStage("queued");
            holder.snapshot.setEtaSeconds(-1);
            holder.snapshot.setChaptersPerSecond(0);
            holder.snapshot.setMessage("已重新加入队列，准备断点续传...");
            holder.snapshot.setUpdatedAt(System.currentTimeMillis());
            persistNow();
            broadcast(holder.snapshot);
        }
        workerPool.submit(() -> runWithConcurrencySlot(holder));
        return copySnapshot(holder.snapshot);
    }

    public TaskSnapshot cancel(String taskId) {
        TaskHolder holder = tasks.get(taskId);
        if (holder == null) {
            throw new IllegalArgumentException("任务不存在: " + taskId);
        }
        holder.cancelled.set(true);
        synchronized (slotLock) {
            slotLock.notifyAll();
        }
        synchronized (holder.snapshot) {
            String status = holder.snapshot.getStatus();
            if ("QUEUED".equals(status) || "PAUSED".equals(status) || "FAILED".equals(status)) {
                cleanupCacheDirIfNeeded(holder.snapshot);
                holder.snapshot.setStatus("CANCELLED");
                holder.snapshot.setStage("cancelled");
                holder.snapshot.setEtaSeconds(-1);
                holder.snapshot.setChaptersPerSecond(0);
                holder.snapshot.setMessage("任务已取消");
                holder.snapshot.setUpdatedAt(System.currentTimeMillis());
                persistNow();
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
        if (removed > 0) {
            persistNow();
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

    private void runWithConcurrencySlot(TaskHolder holder) {
        synchronized (slotLock) {
            while (!holder.cancelled.get() && !holder.paused.get() && !shuttingDown.get()) {
                int maxBooks = Optional.ofNullable(AppConfigLoader.APP_CONFIG.getMaxConcurrentBooks()).orElse(2);
                maxBooks = Math.max(1, Math.min(4, maxBooks));
                if (activeRunningCount < maxBooks) {
                    activeRunningCount++;
                    break;
                }
                try {
                    slotLock.wait(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        if (shuttingDown.get()) {
            return;
        }

        try {
            executeTask(holder);
        } finally {
            synchronized (slotLock) {
                if (activeRunningCount > 0) {
                    activeRunningCount--;
                }
                slotLock.notifyAll();
            }
        }
    }

    private void executeTask(TaskHolder holder) {
        TaskSnapshot snap = holder.snapshot;
        if (holder.cancelled.get()) {
            synchronized (snap) {
                cleanupCacheDirIfNeeded(snap);
                snap.setStatus("CANCELLED");
                snap.setStage("cancelled");
                snap.setMessage("任务已取消");
                snap.setUpdatedAt(System.currentTimeMillis());
                persistNow();
                broadcast(snap);
            }
            return;
        }
        if (holder.paused.get()) {
            if (!shuttingDown.get()) {
                synchronized (snap) {
                    snap.setStatus("PAUSED");
                    snap.setStage("paused");
                    snap.setMessage("已暂停");
                    snap.setUpdatedAt(System.currentTimeMillis());
                    persistNow();
                    broadcast(snap);
                }
            }
            return;
        }

        synchronized (snap) {
            snap.setStatus("RUNNING");
            snap.setStage("toc");
            snap.setMessage(snap.getIndex() > 0 ? "正在检查已下载章节并续传..." : "准备解析目录...");
            snap.setUpdatedAt(System.currentTimeMillis());
            persistNow();
            broadcast(snap);
        }

        try {
            AppConfig cfg = buildTaskConfig(holder.request, snap);
            Crawler crawler = new Crawler(cfg);
            Crawler.CrawlOutcome outcome = crawler.crawlWithProgress(
                    snap.getUrl(),
                    snap.getTaskId(),
                    holder.paused,
                    holder.cancelled,
                    (stage, index, total, downloadedBytes, effectiveConcurrency, message) -> {
                        synchronized (snap) {
                            long now = System.currentTimeMillis();
                            snap.setStage(stage);
                            snap.setIndex(index);
                            snap.setTotal(total);
                            snap.setDownloadedBytes(downloadedBytes);
                            if (effectiveConcurrency > 0) {
                                snap.setEffectiveConcurrency(effectiveConcurrency);
                            }
                            if ("downloading".equals(stage) && holder.downloadStartedAt == 0L) {
                                holder.downloadStartedAt = now;
                            }
                            updateSpeedAndEstimate(snap, holder.downloadStartedAt, now);
                            if (StrUtil.isNotBlank(message)) {
                                snap.setMessage(message);
                            }
                            snap.setUpdatedAt(now);
                            persistThrottled(now);
                            broadcast(snap);
                        }
                    });

            synchronized (snap) {
                snap.setStatus("DONE");
                snap.setStage("done");
                snap.setIndex(outcome.getChapterCount());
                snap.setTotal(outcome.getChapterCount());
                snap.setDownloadedBytes(outcome.getDownloadedBytes());
                snap.setEffectiveConcurrency(outcome.getEffectiveConcurrency());
                snap.setOutputSizeBytes(outcome.getOutputSizeBytes());
                snap.setEstimatedTotalBytes(outcome.getOutputSizeBytes());
                snap.setEtaSeconds(0);
                if (outcome.getTotalTimeSeconds() > 0) {
                    snap.setChaptersPerSecond(NumberUtil.round(outcome.getChapterCount() / outcome.getTotalTimeSeconds(), 2).doubleValue());
                }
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
                persistNow();
                broadcast(snap);
            }
        } catch (Crawler.PausedException e) {
            if (!shuttingDown.get()) {
                synchronized (snap) {
                    snap.setStatus("PAUSED");
                    snap.setStage("paused");
                    snap.setEtaSeconds(-1);
                    snap.setChaptersPerSecond(0);
                    snap.setMessage("已暂停（已保留章节缓存）");
                    snap.setUpdatedAt(System.currentTimeMillis());
                    persistNow();
                    broadcast(snap);
                }
            }
        } catch (CancellationException e) {
            synchronized (snap) {
                snap.setStatus("CANCELLED");
                snap.setStage("cancelled");
                snap.setEtaSeconds(-1);
                snap.setChaptersPerSecond(0);
                snap.setMessage("任务已取消");
                snap.setUpdatedAt(System.currentTimeMillis());
                persistNow();
                broadcast(snap);
            }
        } catch (Throwable t) {
            synchronized (snap) {
                snap.setStatus("FAILED");
                snap.setStage("error");
                snap.setEtaSeconds(-1);
                snap.setChaptersPerSecond(0);
                snap.setMessage(StrUtil.emptyToDefault(t.getMessage(), t.getClass().getSimpleName()));
                snap.setUpdatedAt(System.currentTimeMillis());
                persistNow();
                broadcast(snap);
            }
        }
    }

    private void cleanupCacheDirIfNeeded(TaskSnapshot snap) {
        if (snap == null || StrUtil.isBlank(snap.getBookName())) return;
        AppConfig cfg = AppConfigLoader.APP_CONFIG;
        if (cfg.getPreserveChapterCache() != null && cfg.getPreserveChapterCache() == 1) return;
        String dirName = Crawler.resolveBookCacheDirName(
                snap.getBookName(),
                StrUtil.nullToEmpty(snap.getAuthor()),
                StrUtil.blankToDefault(snap.getFormat(), "epub"),
                snap.getTaskId(),
                0
        );
        File dir = new File(cfg.getDownloadPath(), dirName);
        if (dir.exists()) {
            FileUtil.del(dir);
        }
    }

    private void loadAndRestore() {
        Path path = persistencePath;
        if (path == null || !Files.exists(path)) {
            return;
        }
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            if (StrUtil.isBlank(raw)) {
                return;
            }
            PersistedState state = JSONUtil.toBean(raw, PersistedState.class);
            if (state == null || state.getTasks() == null) {
                return;
            }

            List<TaskHolder> toResume = new ArrayList<>();
            for (PersistedTask item : state.getTasks()) {
                if (item == null || item.getSnapshot() == null || StrUtil.isBlank(item.getSnapshot().getTaskId())) {
                    continue;
                }
                TaskSnapshot snap = item.getSnapshot();
                DownloadRequest req = item.getRequest() != null ? item.getRequest() : requestFromSnapshot(snap);
                boolean interrupted = "RUNNING".equals(snap.getStatus()) || "QUEUED".equals(snap.getStatus());
                if (interrupted) {
                    snap.setStatus("QUEUED");
                    snap.setStage("queued");
                    snap.setEtaSeconds(-1);
                    snap.setChaptersPerSecond(0);
                    snap.setMessage("上次未完成，启动后自动续传...");
                }
                TaskHolder holder = new TaskHolder(snap, req);
                tasks.put(snap.getTaskId(), holder);
                synchronized (taskOrder) {
                    taskOrder.add(snap.getTaskId());
                }
                if (interrupted) {
                    toResume.add(holder);
                }
            }

            // 按提交顺序逆序恢复（taskOrder 头部是最新任务，提交队列按创建时间升序）
            for (int i = toResume.size() - 1; i >= 0; i--) {
                TaskHolder holder = toResume.get(i);
                workerPool.submit(() -> runWithConcurrencySlot(holder));
            }
        } catch (Exception ignored) {
        }
    }

    private DownloadRequest requestFromSnapshot(TaskSnapshot snap) {
        DownloadRequest req = new DownloadRequest();
        req.setUrl(snap.getUrl());
        req.setSourceId(snap.getSourceId());
        req.setSourceName(snap.getSourceName());
        req.setBookName(snap.getBookName());
        req.setAuthor(snap.getAuthor());
        req.setFormat(snap.getFormat());
        req.setLanguage(snap.getLanguage());
        req.setConcurrency(snap.getConcurrency());
        req.setSpeedMode(snap.getSpeedMode());
        return req;
    }

    private void onJvmShutdown() {
        shuttingDown.set(true);
        for (TaskHolder holder : tasks.values()) {
            if ("RUNNING".equals(holder.snapshot.getStatus()) || "QUEUED".equals(holder.snapshot.getStatus())) {
                holder.paused.set(true);
            }
        }
        synchronized (slotLock) {
            slotLock.notifyAll();
        }
        persistNow();
    }

    private void persistThrottled(long now) {
        long prev = lastPersistAt.get();
        if (now - prev >= 1500 && lastPersistAt.compareAndSet(prev, now)) {
            persistNow();
        }
    }

    public void persistNow() {
        Path target = persistencePath;
        if (target == null) return;
        synchronized (persistLock) {
            try {
                Path parent = target.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                List<String> ids;
                synchronized (taskOrder) {
                    ids = new ArrayList<>(taskOrder);
                }
                List<PersistedTask> list = new ArrayList<>();
                for (String id : ids) {
                    TaskHolder holder = tasks.get(id);
                    if (holder != null) {
                        PersistedTask pt = new PersistedTask();
                        synchronized (holder.snapshot) {
                            pt.setSnapshot(copySnapshot(holder.snapshot));
                        }
                        pt.setRequest(BeanUtil.copyProperties(holder.request, DownloadRequest.class));
                        list.add(pt);
                    }
                }
                PersistedState state = new PersistedState();
                state.setTasks(list);

                Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
                Files.writeString(tmp, JSONUtil.toJsonStr(state), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private AppConfig buildTaskConfig(DownloadRequest req, TaskSnapshot snap) {
        AppConfig cfg = BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
        cfg.setSourceId(snap.getSourceId());
        cfg.setExtName(snap.getFormat());
        if (StrUtil.isNotBlank(snap.getLanguage())) {
            cfg.setLanguage(snap.getLanguage());
        }
        cfg.setWebEnabled(1);
        cfg.setEnableProgressbar(0);

        String mode = StrUtil.blankToDefault(req.getSpeedMode(), "rule").toLowerCase();
        if ("balanced".equals(mode)) {
            cfg.setOverrideRuleCrawl(1);
            cfg.setConcurrency(req.getConcurrency() != null ? req.getConcurrency() : 12);
            cfg.setMinInterval(req.getMinInterval() != null ? req.getMinInterval() : 80);
            cfg.setMaxInterval(req.getMaxInterval() != null ? req.getMaxInterval() : 180);
        } else if ("turbo".equals(mode)) {
            cfg.setOverrideRuleCrawl(1);
            cfg.setConcurrency(req.getConcurrency() != null ? req.getConcurrency() : 32);
            cfg.setMinInterval(req.getMinInterval() != null ? req.getMinInterval() : 20);
            cfg.setMaxInterval(req.getMaxInterval() != null ? req.getMaxInterval() : 80);
        } else {
            if (req.getOverrideRuleCrawl() != null) {
                cfg.setOverrideRuleCrawl(req.getOverrideRuleCrawl() == 1 ? 1 : 0);
            }
            if (req.getConcurrency() != null) {
                cfg.setConcurrency(req.getConcurrency());
                cfg.setOverrideRuleCrawl(1);
            }
            if (req.getMinInterval() != null) {
                cfg.setMinInterval(req.getMinInterval());
            }
            if (req.getMaxInterval() != null) {
                cfg.setMaxInterval(req.getMaxInterval());
            }
        }
        return cfg;
    }

    public static void updateSpeedAndEstimate(TaskSnapshot snap, long downloadStartedAt, long now) {
        if (snap.getIndex() <= 0 || snap.getTotal() <= 0) {
            snap.setChaptersPerSecond(0);
            snap.setEtaSeconds(-1);
            snap.setEstimatedTotalBytes(0);
            return;
        }
        if (downloadStartedAt > 0 && now > downloadStartedAt) {
            double elapsedSec = Math.max(0.2, (now - downloadStartedAt) / 1000.0);
            double rate = snap.getIndex() / elapsedSec;
            snap.setChaptersPerSecond(NumberUtil.round(rate, 2).doubleValue());
            long remainingChapters = Math.max(0, snap.getTotal() - snap.getIndex());
            snap.setEtaSeconds(rate > 0 ? Math.round(remainingChapters / rate) : -1);
        }
        if (snap.getDownloadedBytes() > 0) {
            double avgPerChapter = (double) snap.getDownloadedBytes() / snap.getIndex();
            double factor = switch (StrUtil.nullToEmpty(snap.getFormat()).toLowerCase()) {
                case "epub" -> 0.42;
                case "html" -> 0.45;
                case "pdf" -> 1.35;
                default -> 1.0;
            };
            snap.setEstimatedTotalBytes(Math.round(avgPerChapter * snap.getTotal() * factor));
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
