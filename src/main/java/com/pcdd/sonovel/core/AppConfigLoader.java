package com.pcdd.sonovel.core;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.setting.Setting;
import cn.hutool.setting.dialect.Props;
import com.pcdd.sonovel.context.HttpClientContext;
import com.pcdd.sonovel.context.OkHttpClientFactory;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.utils.EnvUtils;
import com.pcdd.sonovel.utils.FileUtils;
import com.pcdd.sonovel.utils.LangUtils;
import com.pcdd.sonovel.utils.SourceUtils;
import lombok.experimental.UtilityClass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.Set;

/**
 * @author pcdd
 * Created at 2024/3/23
 */
@UtilityClass
public class AppConfigLoader {

    private final String SELECTION_GLOBAL = "global";
    private final String SELECTION_DOWNLOAD = "download";
    private final String SELECTION_SOURCE = "source";
    private final String SELECTION_CRAWL = "crawl";
    private final String SELECTION_WEB = "web";
    private final String SELECTION_COOKIE = "cookie";
    private final String SELECTION_PROXY = "proxy";

    private final Set<String> ALLOWED_FORMATS = Set.of("epub", "txt", "html", "pdf");
    private final Set<String> ALLOWED_LANGUAGES = Set.of("", "zh-cn", "zh-tw", "zh-hant");

    public final AppConfig APP_CONFIG = loadConfig();
    private static volatile Setting cachedSetting;

    /**
     * 加载应用属性
     */
    public Props sys() {
        return Props.getProp("application.properties", StandardCharsets.UTF_8);
    }

    /**
     * 解析用户配置文件路径
     */
    public Path resolveConfigPath() {
        String configFilePath = System.getProperty("config.file");
        if (StrUtil.isNotBlank(configFilePath) && FileUtil.exist(configFilePath)) {
            return Paths.get(configFilePath).toAbsolutePath();
        }
        return Paths.get(resolveConfigFileName()).toAbsolutePath();
    }

    /**
     * 解析应用数据根目录（若通过 -Dconfig.file 指定了配置，则以其所在目录为基准，适配 macOS .app 只读包）
     */
    public Path resolveAppHomeDir() {
        String configFilePath = System.getProperty("config.file");
        if (StrUtil.isNotBlank(configFilePath) && FileUtil.exist(configFilePath)) {
            Path parent = Paths.get(configFilePath).toAbsolutePath().getParent();
            if (parent != null) {
                return parent;
            }
        }
        return Paths.get(".").toAbsolutePath().normalize();
    }

    public String resolveRulesDir() {
        Path homeRules = resolveAppHomeDir().resolve("rules");
        if (FileUtil.exist(homeRules.toFile()) && FileUtil.isDirectory(homeRules.toFile())) {
            return homeRules + File.separator;
        }
        return EnvUtils.isDev() ? "bundle/rules/" : "rules/";
    }

    public File resolveLogsDir() {
        File dir = resolveAppHomeDir().resolve("logs").toFile();
        FileUtil.mkdir(dir);
        return dir;
    }

    /**
     * 加载用户属性，缓存 Setting 避免重复 I/O
     */
    public synchronized Setting usr() {
        Setting s = cachedSetting;
        if (s != null) return s;

        cachedSetting = new Setting(resolveConfigPath().toString(), StandardCharsets.UTF_8, false);
        return cachedSetting;
    }

    public synchronized AppConfig loadConfig() {
        AppConfig cfg = new AppConfig();
        cfg.setVersion(sys().getStr("version"));
        Setting setting = usr();

        // [global]
        cfg.setAutoUpdate(setting.getInt("auto-update", SELECTION_GLOBAL, 0));
        cfg.setGhProxy(setting.getStr("gh-proxy", SELECTION_GLOBAL, ""));
        cfg.setCfBypass(setting.getStr("cf-bypass", SELECTION_GLOBAL, null));

        // [download]
        cfg.setDownloadPath(getStrOrDefault(setting, "download-path", SELECTION_DOWNLOAD, "downloads"));
        cfg.setExtName(getStrOrDefault(setting, "extname", SELECTION_DOWNLOAD, "epub").toLowerCase());
        cfg.setTxtEncoding(getStrOrDefault(setting, "txt-encoding", SELECTION_DOWNLOAD, "UTF-8"));
        cfg.setPreserveChapterCache(setting.getInt("preserve-chapter-cache", SELECTION_DOWNLOAD, 0));
        cfg.setEnableProgressbar(setting.getInt("enable-progressbar", SELECTION_DOWNLOAD, 1));

        // [source]
        cfg.setLanguage(getStrOrDefault(setting, "language", SELECTION_SOURCE, LangUtils.getCurrentLang()));
        cfg.setActiveRules(getStrOrDefault(setting, "active-rules", SELECTION_SOURCE, "main.json"));
        cfg.setSourceId(setting.getInt("source-id", SELECTION_SOURCE, -1));
        cfg.setSearchLimit(setting.getInt("search-limit", SELECTION_SOURCE, -1));
        cfg.setSearchFilter(setting.getInt("search-filter", SELECTION_SOURCE, 1));

        // [crawl]
        cfg.setConcurrency(setting.getInt("concurrency", SELECTION_CRAWL, -1));
        cfg.setMinInterval(setting.getInt("min-interval", SELECTION_CRAWL, 200));
        cfg.setMaxInterval(setting.getInt("max-interval", SELECTION_CRAWL, 400));
        cfg.setEnableRetry(setting.getInt("enable-retry", SELECTION_CRAWL, 1));
        cfg.setMaxRetries(setting.getInt("max-retries", SELECTION_CRAWL, 5));
        cfg.setRetryMinInterval(setting.getInt("retry-min-interval", SELECTION_CRAWL, 2000));
        cfg.setRetryMaxInterval(setting.getInt("retry-max-interval", SELECTION_CRAWL, 4000));
        cfg.setOverrideRuleCrawl(setting.getInt("override-rule-crawl", SELECTION_CRAWL, 0));
        cfg.setMaxConcurrentBooks(setting.getInt("max-concurrent-books", SELECTION_CRAWL, 2));

        // [web]
        String mode = System.getProperty("mode", "tui");
        if ("web".equalsIgnoreCase(mode)) {
            cfg.setWebEnabled(1);
        } else {
            cfg.setWebEnabled(setting.getInt("enabled", SELECTION_WEB, 0));
        }
        int propPort = Integer.getInteger("web.port", -1);
        cfg.setWebPort(propPort > 0 ? propPort : setting.getInt("port", SELECTION_WEB, 7765));

        // [cookie]
        cfg.setQidianCookie(setting.getStr("qidian", SELECTION_COOKIE, ""));

        // [proxy]
        cfg.setProxyEnabled(setting.getInt("enabled", SELECTION_PROXY, 0));
        cfg.setProxyHost(getStrOrDefault(setting, "host", SELECTION_PROXY, "127.0.0.1"));
        cfg.setProxyPort(setting.getInt("port", SELECTION_PROXY, 7890));

        return cfg;
    }

    /**
     * 校验、持久化并热重载配置
     */
    public synchronized AppConfig updateAndSave(AppConfig incoming) {
        if (incoming == null) {
            throw new IllegalArgumentException("配置内容不能为空");
        }

        AppConfig next = BeanUtil.copyProperties(APP_CONFIG, AppConfig.class);
        if (incoming.getAutoUpdate() != null) next.setAutoUpdate(incoming.getAutoUpdate() == 1 ? 1 : 0);
        if (incoming.getGhProxy() != null) next.setGhProxy(incoming.getGhProxy().trim());
        if (incoming.getCfBypass() != null) next.setCfBypass(incoming.getCfBypass().trim());

        if (StrUtil.isNotBlank(incoming.getDownloadPath())) {
            next.setDownloadPath(incoming.getDownloadPath().trim());
        }
        if (StrUtil.isNotBlank(incoming.getExtName())) {
            String ext = incoming.getExtName().trim().toLowerCase();
            if (!ALLOWED_FORMATS.contains(ext)) {
                throw new IllegalArgumentException("不支持的默认格式: " + ext);
            }
            next.setExtName(ext);
        }
        if (incoming.getTxtEncoding() != null) {
            String enc = StrUtil.isBlank(incoming.getTxtEncoding()) ? "UTF-8" : incoming.getTxtEncoding().trim().toUpperCase();
            if (!Set.of("UTF-8", "GBK", "GB2312", "GB18030").contains(enc)) {
                throw new IllegalArgumentException("不支持的 TXT 编码: " + enc);
            }
            next.setTxtEncoding(enc);
        }
        if (incoming.getPreserveChapterCache() != null) {
            next.setPreserveChapterCache(incoming.getPreserveChapterCache() == 1 ? 1 : 0);
        }
        if (incoming.getEnableProgressbar() != null) {
            next.setEnableProgressbar(incoming.getEnableProgressbar() == 1 ? 1 : 0);
        }

        if (incoming.getLanguage() != null) {
            String lang = incoming.getLanguage().trim();
            if (!ALLOWED_LANGUAGES.contains(lang.toLowerCase())) {
                throw new IllegalArgumentException("不支持的语言配置: " + lang);
            }
            next.setLanguage(normalizeLanguage(lang));
        }
        if (StrUtil.isNotBlank(incoming.getActiveRules())) {
            next.setActiveRules(incoming.getActiveRules().trim());
        }
        if (incoming.getSourceId() != null) {
            next.setSourceId(incoming.getSourceId());
        }
        if (incoming.getSearchLimit() != null) {
            int limit = incoming.getSearchLimit();
            if (limit != -1 && (limit < 1 || limit > 500)) {
                throw new IllegalArgumentException("单源搜索条数限制须为 -1 或 1~500");
            }
            next.setSearchLimit(limit);
        }
        if (incoming.getSearchFilter() != null) {
            next.setSearchFilter(incoming.getSearchFilter() == 1 ? 1 : 0);
        }

        if (incoming.getConcurrency() != null) {
            int c = incoming.getConcurrency();
            if (c != -1 && (c < 1 || c > 100)) {
                throw new IllegalArgumentException("并发数须为 -1(自动) 或 1~100");
            }
            next.setConcurrency(c);
        }
        if (incoming.getMinInterval() != null) {
            if (incoming.getMinInterval() < 0) throw new IllegalArgumentException("最小间隔不能为负数");
            next.setMinInterval(incoming.getMinInterval());
        }
        if (incoming.getMaxInterval() != null) {
            if (incoming.getMaxInterval() < next.getMinInterval()) {
                throw new IllegalArgumentException("最大间隔不能小于最小间隔");
            }
            next.setMaxInterval(incoming.getMaxInterval());
        }
        if (incoming.getEnableRetry() != null) {
            next.setEnableRetry(incoming.getEnableRetry() == 1 ? 1 : 0);
        }
        if (incoming.getMaxRetries() != null) {
            if (incoming.getMaxRetries() < 0 || incoming.getMaxRetries() > 20) {
                throw new IllegalArgumentException("最大重试次数须在 0~20 之间");
            }
            next.setMaxRetries(incoming.getMaxRetries());
        }
        if (incoming.getRetryMinInterval() != null) {
            if (incoming.getRetryMinInterval() < 0) throw new IllegalArgumentException("重试最小间隔不能为负数");
            next.setRetryMinInterval(incoming.getRetryMinInterval());
        }
        if (incoming.getRetryMaxInterval() != null) {
            if (incoming.getRetryMaxInterval() < next.getRetryMinInterval()) {
                throw new IllegalArgumentException("重试最大间隔不能小于重试最小间隔");
            }
            next.setRetryMaxInterval(incoming.getRetryMaxInterval());
        }
        if (incoming.getOverrideRuleCrawl() != null) {
            next.setOverrideRuleCrawl(incoming.getOverrideRuleCrawl() == 1 ? 1 : 0);
        }
        if (incoming.getMaxConcurrentBooks() != null) {
            int maxBooks = incoming.getMaxConcurrentBooks();
            if (maxBooks < 1 || maxBooks > 4) {
                throw new IllegalArgumentException("同时下载书籍数须在 1~4 之间");
            }
            next.setMaxConcurrentBooks(maxBooks);
        }

        if (incoming.getQidianCookie() != null) {
            next.setQidianCookie(incoming.getQidianCookie().trim());
        }
        if (incoming.getProxyEnabled() != null) {
            next.setProxyEnabled(incoming.getProxyEnabled() == 1 ? 1 : 0);
        }
        if (incoming.getProxyHost() != null) {
            next.setProxyHost(StrUtil.isBlank(incoming.getProxyHost()) ? "127.0.0.1" : incoming.getProxyHost().trim());
        }
        if (incoming.getProxyPort() != null) {
            int pPort = incoming.getProxyPort();
            if (pPort < 1 || pPort > 65535) {
                throw new IllegalArgumentException("代理端口须在 1~65535 之间");
            }
            next.setProxyPort(pPort);
        }

        boolean proxyChanged = !Objects.equals(APP_CONFIG.getProxyEnabled(), next.getProxyEnabled())
                || !Objects.equals(APP_CONFIG.getProxyHost(), next.getProxyHost())
                || !Objects.equals(APP_CONFIG.getProxyPort(), next.getProxyPort());
        boolean rulesChanged = !Objects.equals(APP_CONFIG.getActiveRules(), next.getActiveRules());

        Setting setting = usr();
        setting.setByGroup("auto-update", SELECTION_GLOBAL, String.valueOf(next.getAutoUpdate()));
        setting.setByGroup("gh-proxy", SELECTION_GLOBAL, StrUtil.nullToEmpty(next.getGhProxy()));
        setting.setByGroup("cf-bypass", SELECTION_GLOBAL, StrUtil.nullToEmpty(next.getCfBypass()));

        setting.setByGroup("download-path", SELECTION_DOWNLOAD, StrUtil.nullToEmpty(next.getDownloadPath()));
        setting.setByGroup("extname", SELECTION_DOWNLOAD, StrUtil.nullToEmpty(next.getExtName()));
        setting.setByGroup("txt-encoding", SELECTION_DOWNLOAD, StrUtil.nullToEmpty(next.getTxtEncoding()));
        setting.setByGroup("preserve-chapter-cache", SELECTION_DOWNLOAD, String.valueOf(next.getPreserveChapterCache()));
        setting.setByGroup("enable-progressbar", SELECTION_DOWNLOAD, String.valueOf(next.getEnableProgressbar()));

        setting.setByGroup("language", SELECTION_SOURCE, StrUtil.nullToEmpty(next.getLanguage()));
        setting.setByGroup("active-rules", SELECTION_SOURCE, StrUtil.nullToEmpty(next.getActiveRules()));
        setting.setByGroup("source-id", SELECTION_SOURCE, String.valueOf(next.getSourceId()));
        setting.setByGroup("search-limit", SELECTION_SOURCE, String.valueOf(next.getSearchLimit()));
        setting.setByGroup("search-filter", SELECTION_SOURCE, String.valueOf(next.getSearchFilter()));

        setting.setByGroup("concurrency", SELECTION_CRAWL, String.valueOf(next.getConcurrency()));
        setting.setByGroup("min-interval", SELECTION_CRAWL, String.valueOf(next.getMinInterval()));
        setting.setByGroup("max-interval", SELECTION_CRAWL, String.valueOf(next.getMaxInterval()));
        setting.setByGroup("enable-retry", SELECTION_CRAWL, String.valueOf(next.getEnableRetry()));
        setting.setByGroup("max-retries", SELECTION_CRAWL, String.valueOf(next.getMaxRetries()));
        setting.setByGroup("retry-min-interval", SELECTION_CRAWL, String.valueOf(next.getRetryMinInterval()));
        setting.setByGroup("retry-max-interval", SELECTION_CRAWL, String.valueOf(next.getRetryMaxInterval()));
        setting.setByGroup("override-rule-crawl", SELECTION_CRAWL, String.valueOf(next.getOverrideRuleCrawl()));
        setting.setByGroup("max-concurrent-books", SELECTION_CRAWL, String.valueOf(next.getMaxConcurrentBooks()));

        setting.setByGroup("qidian", SELECTION_COOKIE, StrUtil.nullToEmpty(next.getQidianCookie()));

        setting.setByGroup("enabled", SELECTION_PROXY, String.valueOf(next.getProxyEnabled()));
        setting.setByGroup("host", SELECTION_PROXY, StrUtil.nullToEmpty(next.getProxyHost()));
        setting.setByGroup("port", SELECTION_PROXY, String.valueOf(next.getProxyPort()));

        setting.store(resolveConfigPath().toString());
        // 重新绑定只读内存镜像，保持原有 webPort / webEnabled 等运行时状态
        BeanUtil.copyProperties(next, APP_CONFIG);

        if (proxyChanged) {
            HttpClientContext.setGlobal(OkHttpClientFactory.create(APP_CONFIG));
        }
        if (rulesChanged) {
            SourceUtils.reloadRules();
        }
        return BeanUtil.copyProperties(APP_CONFIG, AppConfig.class);
    }

    private String normalizeLanguage(String lang) {
        if (StrUtil.isBlank(lang)) return "";
        return switch (lang.toLowerCase()) {
            case "zh-cn" -> "zh-CN";
            case "zh-tw" -> "zh-TW";
            case "zh-hant" -> "zh-Hant";
            default -> lang;
        };
    }

    // 修复 hutool 空串不能触发默认值的 bug
    private String getStrOrDefault(Setting setting, String key, String group, String defaultValue) {
        String value = setting.getByGroup(key, group);
        return StrUtil.isBlank(value) ? defaultValue : value;
    }

    private String resolveConfigFileName() {
        if (EnvUtils.isDev()) {
            String devPath = FileUtils.toAbsolutePath("config-dev.ini");
            if (FileUtil.exist(devPath)) {
                return devPath;
            }
            String bundlePath = FileUtils.toAbsolutePath("bundle/config.ini");
            if (FileUtil.exist(bundlePath)) {
                return bundlePath;
            }
        }
        return FileUtils.toAbsolutePath("config.ini");
    }

}
