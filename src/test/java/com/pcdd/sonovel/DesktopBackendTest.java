package com.pcdd.sonovel;

import cn.hutool.core.io.FileUtil;
import com.pcdd.sonovel.context.HttpClientContext;
import com.pcdd.sonovel.context.OkHttpClientFactory;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.utils.LogUtils;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.task.DownloadTaskManager;
import com.pcdd.sonovel.web.task.DownloadTaskManager.DownloadRequest;
import com.pcdd.sonovel.web.task.DownloadTaskManager.TaskSnapshot;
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

}
