package com.pcdd.sonovel;

import cn.hutool.core.io.FileUtil;
import com.pcdd.sonovel.context.HttpClientContext;
import com.pcdd.sonovel.context.OkHttpClientFactory;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.core.ChapterRenderer;
import com.pcdd.sonovel.core.Crawler;
import com.pcdd.sonovel.core.Source;
import com.pcdd.sonovel.handler.CrawlerPostHandler;
import com.pcdd.sonovel.handler.EpubMergeHandler;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Chapter;
import com.pcdd.sonovel.model.Rule.Book;
import com.pcdd.sonovel.model.SourceInfo;
import com.pcdd.sonovel.utils.CoverImageUtils;
import com.pcdd.sonovel.utils.CrawlUtils;
import com.pcdd.sonovel.utils.LogUtils;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.task.DownloadTaskManager;
import com.pcdd.sonovel.web.task.DownloadTaskManager.DownloadRequest;
import com.pcdd.sonovel.web.task.DownloadTaskManager.TaskSnapshot;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DesktopBackendTest {

    @Test
    void testConfigValidationAndPersistence(@TempDir Path tempDir) throws Exception {
        File cfgFile = tempDir.resolve("config.ini").toFile();
        FileUtil.copy(new File("bundle/config.ini"), cfgFile, true);
        File rulesDir = tempDir.resolve("rules").toFile();
        FileUtil.copyContent(new File("bundle/rules"), rulesDir, true);

        System.setProperty("config.file", cfgFile.getAbsolutePath());
        try {
            // 强制刷新 Setting 路径以指向临时 config.ini
            var field = AppConfigLoader.class.getDeclaredField("cachedSetting");
            field.setAccessible(true);
            field.set(null, null);

            AppConfig reloaded = AppConfigLoader.loadConfig();
            cn.hutool.core.bean.BeanUtil.copyProperties(reloaded, AppConfigLoader.APP_CONFIG);
            HttpClientContext.set(OkHttpClientFactory.create(AppConfigLoader.APP_CONFIG));

            AppConfig patch = new AppConfig();
            patch.setDownloadPath(tempDir.resolve("books").toString());
            patch.setExtName("txt");
            patch.setTxtEncoding("GBK");
            patch.setConcurrency(24);
            patch.setProxyEnabled(1);
            patch.setProxyHost("127.0.0.1");
            patch.setProxyPort(7890);

            AppConfig saved = AppConfigLoader.updateAndSave(patch);
            assertEquals("txt", saved.getExtName());
            assertEquals("GBK", saved.getTxtEncoding());
            assertEquals(24, saved.getConcurrency());
            assertEquals(1, saved.getProxyEnabled());
            assertNotNull(HttpClientContext.get());
            assertNotNull(HttpClientContext.get().proxy());

            String rawIni = FileUtil.readString(cfgFile, StandardCharsets.UTF_8);
            assertTrue(rawIni.contains("extname = txt"));
            assertTrue(rawIni.contains("concurrency = 24"));

            // 非法参数校验
            AppConfig badFormat = new AppConfig();
            badFormat.setExtName("mobi");
            assertThrows(IllegalArgumentException.class, () -> AppConfigLoader.updateAndSave(badFormat));

            AppConfig badConcurrency = new AppConfig();
            badConcurrency.setConcurrency(999);
            assertThrows(IllegalArgumentException.class, () -> AppConfigLoader.updateAndSave(badConcurrency));

            // 规则文件列表
            List<SourceUtils.RuleFileInfo> files = SourceUtils.listRuleFiles();
            assertFalse(files.isEmpty());
            assertTrue(files.stream().anyMatch(f -> "main.json".equals(f.getFileName())));
        } finally {
            System.clearProperty("config.file");
            var field = AppConfigLoader.class.getDeclaredField("cachedSetting");
            field.setAccessible(true);
            field.set(null, null);
            SourceUtils.reloadRules();
        }
    }

    @Test
    void testLogTailAndTaskValidation() {
        LogUtils.info("desktop test log line");
        List<String> lines = LogUtils.readLatestLogLines(null, 20);
        assertFalse(lines.isEmpty());
        assertTrue(lines.stream().anyMatch(l -> l.contains("desktop test log line")));

        DownloadRequest bad = new DownloadRequest();
        bad.setUrl("");
        assertThrows(IllegalArgumentException.class, () -> DownloadTaskManager.getInstance().submit(bad));

        DownloadRequest badFmt = new DownloadRequest();
        badFmt.setUrl("https://www.shuhaige.net/123/");
        badFmt.setFormat("azw3");
        assertThrows(IllegalArgumentException.class, () -> DownloadTaskManager.getInstance().submit(badFmt));
    }

    @Test
    void testCancelQueuedTask() {
        // 先确保规则可用
        List<com.pcdd.sonovel.model.SourceInfo> sources = SourceUtils.getActivatedSources();
        assertFalse(sources.isEmpty());
        String firstUrl = sources.getFirst().getUrl();

        DownloadRequest req = new DownloadRequest();
        req.setUrl(firstUrl + "book/test-nonexistent");
        req.setSourceId(sources.getFirst().getId());
        req.setBookName("测试书籍");
        req.setFormat("epub");

        TaskSnapshot created = DownloadTaskManager.getInstance().submit(req);
        assertNotNull(created.getTaskId());

        TaskSnapshot cancelled = DownloadTaskManager.getInstance().cancel(created.getTaskId());
        assertTrue("CANCELLED".equals(cancelled.getStatus()) || "RUNNING".equals(cancelled.getStatus()) || "FAILED".equals(cancelled.getStatus()));
        DownloadTaskManager.getInstance().clearFinished();
    }

    @Test
    void testOkHttpPoolAndSpeedOverrides() {
        OkHttpClient client = OkHttpClientFactory.create(AppConfigLoader.APP_CONFIG);
        assertTrue(client.dispatcher().getMaxRequests() >= 256);
        assertTrue(client.dispatcher().getMaxRequestsPerHost() >= 128);

        List<SourceInfo> sources = SourceUtils.getActivatedSources();
        SourceInfo cappedSource = sources.stream()
                .filter(s -> s.getRuleConcurrency() != null && s.getRuleConcurrency() <= 5)
                .findFirst()
                .orElseThrow();
        assertTrue(cappedSource.getRuleConcurrency() <= 5);

        AppConfig respectCfg = cn.hutool.core.bean.BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
        respectCfg.setSourceId(cappedSource.getId());
        respectCfg.setConcurrency(32);
        respectCfg.setOverrideRuleCrawl(0);
        new Source(respectCfg);
        assertEquals(cappedSource.getRuleConcurrency(), respectCfg.getConcurrency());

        AppConfig turboCfg = cn.hutool.core.bean.BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
        turboCfg.setSourceId(cappedSource.getId());
        turboCfg.setConcurrency(32);
        turboCfg.setMinInterval(20);
        turboCfg.setMaxInterval(20);
        turboCfg.setOverrideRuleCrawl(1);
        new Source(turboCfg);
        assertEquals(32, turboCfg.getConcurrency());
        assertEquals(20L, CrawlUtils.randomInterval(turboCfg));

        // 章节渲染复用校验
        turboCfg.setExtName("txt");
        ChapterRenderer renderer = new ChapterRenderer(turboCfg);
        Chapter rendered = renderer.process(Chapter.builder()
                .title("第一章 测试")
                .content("<p>第一段</p><p>第二段</p>")
                .build());
        assertTrue(rendered.getContent().contains("第一段"));
        assertTrue(rendered.getContent().contains("第二段"));

        // 速度与预估文件大小计算校验
        TaskSnapshot snap = new TaskSnapshot();
        snap.setFormat("epub");
        snap.setIndex(100);
        snap.setTotal(1000);
        snap.setDownloadedBytes(1_000_000L);
        DownloadTaskManager.updateSpeedAndEstimate(snap, 1000L, 11_000L);
        assertEquals(10.0, snap.getChaptersPerSecond());
        assertEquals(90L, snap.getEtaSeconds());
        assertEquals(4_200_000L, snap.getEstimatedTotalBytes());
    }

    @Test
    void testTaskCacheIsolationAndMissingDirGuard(@TempDir Path tempDir) {
        String dir1 = Crawler.resolveBookCacheDirName("凡人修仙传", "忘语", "epub", "aaaaaa111111", 0);
        String dir2 = Crawler.resolveBookCacheDirName("凡人修仙传", "忘语", "epub", "bbbbbb222222", 0);
        assertNotEquals(dir1, dir2);
        assertTrue(dir1.startsWith("."));
        assertTrue(dir2.startsWith("."));

        String htmlDir = Crawler.resolveBookCacheDirName("凡人修仙传", "忘语", "html", "cccccc333333", 0);
        assertTrue(htmlDir.contains("cccccc"));

        Book mockBook = new Book();
        mockBook.setBookName("凡人修仙传");
        mockBook.setAuthor("忘语");
        com.pcdd.sonovel.context.BookContext.set(mockBook);
        try {
            AppConfig cfg = cn.hutool.core.bean.BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
            cfg.setExtName("epub");
            File missingDir = tempDir.resolve("nonexistent-dir").toFile();
            assertThrows(IllegalStateException.class, () -> new CrawlerPostHandler(cfg).handle(missingDir));
        } finally {
            com.pcdd.sonovel.context.BookContext.clear();
        }
    }

    @Test
    void testCoverUrlNormalizationFallbackAndEpubCover(@TempDir Path tempDir) throws Exception {
        assertEquals(
                "https://www.d8zw.com/images/0/102/102s.jpg",
                CoverImageUtils.normalizeCoverUrl("//www.d8zw.com/images/0/102/102s.jpg", "https://www.d8zw.com/0/102/")
        );
        assertEquals(
                "https://www.d8zw.com/images/nocover.jpg",
                CoverImageUtils.normalizeCoverUrl("/images/nocover.jpg", "https://www.d8zw.com/0/102/")
        );

        Book book = new Book();
        book.setBookName("凡人修仙传");
        book.setAuthor("忘语");
        book.setIntro("测试简介");
        book.setCoverUrl("https://bookcover.yuewen.com/qdbimg/no-cover");

        byte[] fallbackBytes = CoverImageUtils.resolveCoverBytes(book);
        assertNotNull(fallbackBytes);
        assertTrue(fallbackBytes.length > 1000);
        var decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(fallbackBytes));
        assertNotNull(decoded);
        assertEquals(600, decoded.getWidth());
        assertEquals(800, decoded.getHeight());

        File saveDir = tempDir.resolve("凡人修仙传 (忘语) EPUB").toFile();
        FileUtil.mkdir(saveDir);
        FileUtil.writeUtf8String("<html><head><title>第一章</title></head><body><p>正文测试</p></body></html>",
                new File(saveDir, "1_第一章.html"));

        new EpubMergeHandler().handle(book, saveDir);
        File epubFile = tempDir.resolve("凡人修仙传(忘语).epub").toFile();
        assertTrue(epubFile.exists());

        try (var zip = new java.util.zip.ZipFile(epubFile)) {
            assertNotNull(zip.getEntry("OEBPS/cover.jpg"));
            assertNotNull(zip.getEntry("OEBPS/cover.html"));
            var opfEntry = zip.getEntry("OEBPS/content.opf");
            assertNotNull(opfEntry);
            String opf = new String(zip.getInputStream(opfEntry).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(opf.contains("cover.jpg"));
            assertTrue(opf.contains("cover.html"));
        }
    }

}
