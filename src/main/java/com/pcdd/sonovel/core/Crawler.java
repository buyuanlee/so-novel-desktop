package com.pcdd.sonovel.core;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.StopWatch;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Console;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.context.BookContext;
import com.pcdd.sonovel.handler.CrawlerPostHandler;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Chapter;
import com.pcdd.sonovel.model.Rule.Book;
import com.pcdd.sonovel.parser.BookParser;
import com.pcdd.sonovel.parser.ChapterParser;
import com.pcdd.sonovel.parser.TocParser;
import com.pcdd.sonovel.utils.FileUtils;
import com.pcdd.sonovel.utils.LogUtils;
import com.pcdd.sonovel.utils.VirtualThreadLimiter;
import com.pcdd.sonovel.web.model.DownloadProgressInfo;
import com.pcdd.sonovel.web.servlet.DownloadProgressSseServlet;
import lombok.Builder;
import lombok.Data;
import lombok.SneakyThrows;
import me.tongfei.progressbar.ProgressBar;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.fusesource.jansi.AnsiRenderer.render;

/**
 * @author pcdd
 * Created at 2021/6/10
 */
public class Crawler {

    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(String stage, long index, long total, long downloadedBytes, int effectiveConcurrency, String message);
    }

    @Data
    @Builder
    public static class CrawlOutcome {
        private double totalTimeSeconds;
        private String bookName;
        private String author;
        private String outputFile;
        private long outputSizeBytes;
        private long downloadedBytes;
        private int effectiveConcurrency;
        private int chapterCount;
    }

    private final AppConfig config;
    private int digitCount;
    private String bookDir;
    private String baseBookDir;

    public Crawler(AppConfig config) {
        this.config = config;
    }

    public double crawl(String bookUrl) {
        TocParser tocParser = new TocParser(config);
        List<Chapter> toc = tocParser.parseAll(bookUrl);
        // 大概率是部分书源的目录页有反爬导致
        if (CollUtil.isEmpty(toc)) {
            Console.error("<== 源站章节目录为空，中止下载");
            return 0;
        }
        Console.log("<== 共计 {} 章", toc.size());
        return crawl(bookUrl, toc);
    }

    public CrawlOutcome crawlWithProgress(String bookUrl, AtomicBoolean cancelled, ProgressListener listener) {
        return crawlWithProgress(bookUrl, null, cancelled, listener);
    }

    public CrawlOutcome crawlWithProgress(String bookUrl, String taskId, AtomicBoolean cancelled, ProgressListener listener) {
        if (cancelled != null && cancelled.get()) {
            throw new CancellationException("任务已取消");
        }
        emitProgress(listener, "toc", 0, 0, 0, 0, "正在解析目录与书籍信息...");
        TocParser tocParser = new TocParser(config);
        List<Chapter> toc = tocParser.parseAll(bookUrl);
        if (CollUtil.isEmpty(toc)) {
            throw new IllegalStateException("源站章节目录为空，中止下载");
        }
        if (cancelled != null && cancelled.get()) {
            throw new CancellationException("任务已取消");
        }
        return crawlInternal(bookUrl, toc, taskId, cancelled, listener);
    }

    /**
     * 爬取小说
     *
     * @param bookUrl 详情页链接
     * @param toc     章节目录
     * @return 总耗时
     */
    @SneakyThrows
    public double crawl(String bookUrl, List<Chapter> toc) {
        return crawlInternal(bookUrl, toc, null, null, null).getTotalTimeSeconds();
    }

    public static String resolveBookCacheDirName(String bookName, String author, String extName, String taskId, int preserveChapterCache) {
        String base = FileUtils.sanitizeFileName(
                "%s (%s) %s".formatted(bookName, author, extName.toUpperCase()));
        if (StrUtil.isBlank(taskId)) {
            return base;
        }
        String suffix = taskId.length() > 6 ? taskId.substring(0, 6) : taskId;
        if (preserveChapterCache == 1 || "html".equalsIgnoreCase(extName)) {
            return base + " [" + suffix + "]";
        }
        return "." + base + "." + suffix;
    }

    @SneakyThrows
    private CrawlOutcome crawlInternal(String bookUrl, List<Chapter> toc, String taskId, AtomicBoolean cancelled, ProgressListener listener) {
        digitCount = String.valueOf(toc.size()).length();
        Book book = new BookParser(config).parse(bookUrl);
        BookContext.set(book);

        try {
            baseBookDir = FileUtils.sanitizeFileName(
                    "%s (%s) %s".formatted(book.getBookName(), book.getAuthor(), config.getExtName().toUpperCase()));
            bookDir = resolveBookCacheDirName(
                    book.getBookName(),
                    book.getAuthor(),
                    config.getExtName(),
                    taskId,
                    config.getPreserveChapterCache() != null ? config.getPreserveChapterCache() : 0
            );
            File dir = FileUtil.mkdir(new File(config.getDownloadPath() + File.separator + bookDir));
            if (!dir.exists()) {
                String msg = """
                        创建下载目录失败：%s
                        1. 检查 config.ini 下载路径是否合法
                        2. 尝试以管理员身份运行（部分目录需要管理员权限）
                        """.formatted(dir);
                Console.log(render(msg, "red"));
                if (listener != null) {
                    throw new IllegalStateException("创建下载目录失败: " + dir.getAbsolutePath());
                }
                return CrawlOutcome.builder().totalTimeSeconds(0).build();
            }

            // 先初始化 ChapterParser，使 rule.crawl 生效与否反映到 config 中，再计算真实并发上限
            ChapterParser chapterParser = new ChapterParser(config);

            if (config.getConcurrency() > 100) {
                config.setConcurrency(100);
            }

            int maxConcurrent = config.getConcurrency() == -1
                    ? Math.min(50, toc.size())
                    : Math.min(Math.max(1, config.getConcurrency()), toc.size());

            LogUtils.infoConsole("开始下载:《{}》({}) 共计 {} 章 | 最大并发 {}",
                    book.getBookName(), book.getAuthor(), toc.size(), maxConcurrent);
            emitProgress(listener, "downloading", 0, toc.size(), 0, maxConcurrent,
                    "开始下载《%s》(%s)，共 %d 章".formatted(book.getBookName(), book.getAuthor(), toc.size()));

            StopWatch stopWatch = new StopWatch();
            stopWatch.start();
            ProgressBar progressBar = null;

            if (config.getEnableProgressbar() == 1 && listener == null) {
                try {
                    progressBar = ProgressBar.builder()
                            .setTaskName("Downloading...")
                            .setInitialMax(toc.size())
                            .setMaxRenderedLength(100)
                            .setUpdateIntervalMillis(100)
                            .showSpeed()
                            .build();
                } catch (Exception e) {
                    Console.error("下载进度条初始化失败，已切换为静默下载");
                }
            }

            ProgressBar finalProgressBar = progressBar;
            AtomicInteger completed = new AtomicInteger(0);
            AtomicLong downloadedBytes = new AtomicLong(0);
            AtomicLong lastEmitAt = new AtomicLong(0);
            AtomicReference<Throwable> fatalError = new AtomicReference<>();

            // IO 密集任务，瓶颈在网络和磁盘而不是 CPU
            try (var limiter = new VirtualThreadLimiter(maxConcurrent)) {
                toc.forEach(item -> limiter.submit(() -> {
                    if ((cancelled != null && cancelled.get()) || fatalError.get() != null) {
                        return;
                    }
                    try {
                        long written = createChapterFile(chapterParser.parse(item), dir);
                        if (written > 0) {
                            downloadedBytes.addAndGet(written);
                        }
                    } catch (Throwable t) {
                        fatalError.compareAndSet(null, t);
                        return;
                    }

                    long currentIndex = completed.incrementAndGet();
                    if (finalProgressBar != null) {
                        finalProgressBar.stepTo(currentIndex);
                    }

                    if (listener != null) {
                        long now = System.currentTimeMillis();
                        long prev = lastEmitAt.get();
                        if (currentIndex == toc.size() || (now - prev >= 150 && lastEmitAt.compareAndSet(prev, now))) {
                            emitProgress(listener, "downloading", currentIndex, toc.size(), downloadedBytes.get(), maxConcurrent, null);
                        }
                    } else if (config.getWebEnabled() == 1 && (currentIndex % 50 == 0 || currentIndex == toc.size())) {
                        DownloadProgressSseServlet.sendProgress(JSONUtil.toJsonStr(DownloadProgressInfo.builder()
                                .type("download-progress")
                                .index(currentIndex)
                                .total(toc.size())
                                .build()));
                    }
                }));
            } finally {
                if (progressBar != null) {
                    progressBar.close();
                }
            }

            if (cancelled != null && cancelled.get()) {
                if (config.getPreserveChapterCache() == 0 && dir.exists()) {
                    FileUtil.del(dir);
                }
                throw new CancellationException("任务已取消");
            }
            if (fatalError.get() != null) {
                if (config.getPreserveChapterCache() == 0 && dir.exists()) {
                    FileUtil.del(dir);
                }
                throw fatalError.get();
            }

            LogUtils.info("-".repeat(100));
            Console.log("<== 章节下载日志已保存至 {}，请检查是否有 [ERROR] 级别的日志。",
                    LogUtils.getLogFile().getAbsolutePath());

            emitProgress(listener, "merging", toc.size(), toc.size(), downloadedBytes.get(), maxConcurrent,
                    "正在生成 %s 文件...".formatted(config.getExtName().toUpperCase()));
            new CrawlerPostHandler(config).handle(dir);
            stopWatch.stop();

            double totalTimeSeconds = stopWatch.getTotalTimeSeconds();
            Console.log(render("<== 完成！总耗时 {} s\n", "green"), NumberUtil.round(totalTimeSeconds, 2));

            String outputFile = resolveOutputFileName(book, dir);
            File outFileObj = new File(config.getDownloadPath(), outputFile);
            long outputSizeBytes = outFileObj.exists() ? outFileObj.length() : 0L;
            emitProgress(listener, "done", toc.size(), toc.size(), downloadedBytes.get(), maxConcurrent, "导出完成: " + outputFile);

            return CrawlOutcome.builder()
                    .totalTimeSeconds(totalTimeSeconds)
                    .bookName(book.getBookName())
                    .author(book.getAuthor())
                    .outputFile(outputFile)
                    .outputSizeBytes(outputSizeBytes)
                    .downloadedBytes(downloadedBytes.get())
                    .effectiveConcurrency(maxConcurrent)
                    .chapterCount(toc.size())
                    .build();
        } finally {
            BookContext.clear();
        }
    }

    private String resolveOutputFileName(Book book, File dir) {
        String ext = config.getExtName().toLowerCase();
        if ("html".equals(ext)) {
            File producedZip = new File(config.getDownloadPath(), dir.getName() + ".zip");
            File cleanZip = new File(config.getDownloadPath(), baseBookDir + ".zip");
            if (producedZip.exists() && !producedZip.equals(cleanZip)) {
                FileUtil.move(producedZip, cleanZip, true);
                return cleanZip.getName();
            }
            return producedZip.getName();
        }
        return "%s(%s).%s".formatted(book.getBookName(), book.getAuthor(), ext);
    }

    private void emitProgress(ProgressListener listener, String stage, long index, long total, long downloadedBytes, int effectiveConcurrency, String message) {
        if (listener != null) {
            listener.onProgress(stage, index, total, downloadedBytes, effectiveConcurrency, message);
        }
    }

    /**
     * 保存章节并返回写入字节数；若写盘异常则快速失败避免假进度
     */
    private long createChapterFile(Chapter chapter, File dir) {
        if (chapter == null || chapter.getContent() == null) return 0L;

        byte[] bytes = chapter.getContent().getBytes(StandardCharsets.UTF_8);
        String targetPath = generateChapterPath(chapter);
        try {
            if (!dir.exists()) {
                FileUtil.mkdir(dir);
            }
            try (OutputStream fos = new BufferedOutputStream(new FileOutputStream(targetPath))) {
                fos.write(bytes);
                return bytes.length;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("写入章节文件失败: " + targetPath, e);
        }
    }

    private String generateChapterPath(Chapter chapter) {
        String parentPath = config.getDownloadPath() + File.separator + bookDir + File.separator;
        // 文件名下划线前的数字前补零
        String order = digitCount >= String.valueOf(chapter.getOrder()).length()
                ? StrUtil.padPre(chapter.getOrder() + "", digitCount, '0') // 全本下载
                : String.valueOf(chapter.getOrder()); // 非全本下载

        return parentPath + order + switch (config.getExtName()) {
            // 下划线用于兼容，不要删除，见 com/pcdd/sonovel/handler/HtmlTocHandler.java:28
            case "html" -> "_.html";
            case "txt" -> "_" + FileUtils.sanitizeFileName(chapter.getTitle()) + ".txt";
            // 转换前的格式为 html
            case "epub", "pdf" -> "_" + FileUtils.sanitizeFileName(chapter.getTitle()) + ".html";
            default -> throw new IllegalStateException("暂不支持的下载格式: " + config.getExtName());
        };
    }

}
