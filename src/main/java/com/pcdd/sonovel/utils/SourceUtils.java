package com.pcdd.sonovel.utils;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.lang.Console;
import cn.hutool.core.lang.ConsoleTable;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.context.OkHttpClientFactory;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.core.Source;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.model.SourceInfo;
import lombok.Builder;
import lombok.Data;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import static org.fusesource.jansi.AnsiRenderer.render;

/**
 * @author pcdd
 * Created at 2025/1/29
 */
@UtilityClass
public class SourceUtils {

    public final String META_BOOK_NAME = "meta[property=\"og:novel:book_name\"]";
    public final String META_AUTHOR = "meta[property=\"og:novel:author\"]";
    public final String META_INTRO = "meta[name=\"description\"]";
    public final String META_CATEGORY = "meta[property=\"og:novel:category\"]";
    public final String META_COVER_URL = "meta[property=\"og:image\"]";
    public final String META_LATEST_CHAPTER = "meta[property=\"og:novel:latest_chapter_name\"]";
    public final String META_LATEST_CHAPTER_URL = "meta[property=\"og:novel:latest_chapter_url\"]";
    public final String META_LAST_UPDATE_TIME = "meta[property=\"og:novel:update_time\"]";
    public final String META_STATUS = "meta[property=\"og:novel:status\"]";

    private final AppConfig APP_CONFIG = AppConfigLoader.APP_CONFIG;
    private volatile List<Rule> cachedAllRules;
    private volatile List<Rule> cachedActivatedRules;

    @Data
    @Builder
    public static class RuleFileInfo {
        private String fileName;
        private int count;
        private boolean active;
    }

    /**
     * 清空书源规则缓存（切换 active-rules 或编辑规则后调用）
     */
    public synchronized void reloadRules() {
        cachedAllRules = null;
        cachedActivatedRules = null;
    }

    /**
     * 列出规则目录下的全部 JSON 规则文件
     */
    public List<RuleFileInfo> listRuleFiles() {
        File dir = new File(AppConfigLoader.resolveRulesDir());
        if (!dir.exists() || !dir.isDirectory()) {
            return List.of();
        }
        File[] files = dir.listFiles(f -> f.isFile() && f.getName().endsWith(".json"));
        if (files == null) {
            return List.of();
        }
        String activeName = new File(APP_CONFIG.getActiveRules()).getName();
        List<RuleFileInfo> result = new ArrayList<>();
        for (File f : files) {
            int count = 0;
            try {
                count = JSONUtil.readJSONArray(f, CharsetUtil.CHARSET_UTF_8).size();
            } catch (Exception ignored) {
            }
            result.add(RuleFileInfo.builder()
                    .fileName(f.getName())
                    .count(count)
                    .active(f.getName().equals(activeName) || f.getAbsolutePath().equals(APP_CONFIG.getActiveRules()))
                    .build());
        }
        result.sort(Comparator.comparing(RuleFileInfo::getFileName));
        return result;
    }

    /**
     * 根据书籍详情页 url 从当前激活书源匹配规则
     */
    public Rule getRule(String bookUrl) {
        Rule rule = getActivatedRules().stream()
                .filter(r -> bookUrl.startsWith(r.getUrl()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(StrUtil.format("{} 找不到 bookUrl 为 {} 的规则！", APP_CONFIG.getActiveRules(), bookUrl)));
        return applyDefaultRule(rule);
    }

    /**
     * 根据 sourceId 从当前激活书源匹配规则
     */
    public Rule getRule(int sourceId) {
        Rule rule = getActivatedRules().stream()
                .filter(r -> r.getId() == sourceId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(StrUtil.format("{} 找不到 ID 为 {} 的规则！", APP_CONFIG.getActiveRules(), sourceId)));
        return applyDefaultRule(rule);
    }

    private Rule applyDefaultRule(Rule rule) {
        Rule.Search ruleSearch = rule.getSearch();
        Rule.Book ruleBook = rule.getBook();
        Rule.Toc ruleToc = rule.getToc();
        Rule.Chapter ruleChapter = rule.getChapter();

        // language
        if (StrUtil.isBlank(rule.getLanguage())) rule.setLanguage(LangUtils.getCurrentLang());

        // baseUri
        if (ruleSearch != null && StrUtil.isBlank(ruleSearch.getBaseUri())) ruleSearch.setBaseUri(rule.getUrl());
        if (ruleBook != null && StrUtil.isBlank(ruleBook.getBaseUri())) ruleBook.setBaseUri(rule.getUrl());
        if (ruleToc != null && StrUtil.isBlank(ruleToc.getBaseUri())) ruleToc.setBaseUri(rule.getUrl());
        if (ruleChapter != null && StrUtil.isBlank(ruleChapter.getBaseUri())) ruleChapter.setBaseUri(rule.getUrl());

        // timeout
        if (ruleSearch != null && ruleSearch.getTimeout() == null) ruleSearch.setTimeout(15);
        if (ruleBook != null && ruleBook.getTimeout() == null) ruleBook.setTimeout(15);
        if (ruleToc != null && ruleToc.getTimeout() == null) ruleToc.setTimeout(60);
        if (ruleChapter != null && ruleChapter.getTimeout() == null) ruleChapter.setTimeout(15);

        if (ruleBook != null) {
            // 先从规则获取详情，没有再从 meta 获取
            String nameQuery = StrUtil.emptyToDefault(ruleBook.getBookName(), META_BOOK_NAME);
            String authorQuery = StrUtil.emptyToDefault(ruleBook.getAuthor(), META_AUTHOR);
            String introQuery = StrUtil.emptyToDefault(ruleBook.getIntro(), META_INTRO);
            String coverUrlQuery = StrUtil.emptyToDefault(ruleBook.getCoverUrl(), META_COVER_URL);
            String categoryQuery = StrUtil.emptyToDefault(ruleBook.getCategory(), META_CATEGORY);
            String latestChapterQuery = StrUtil.emptyToDefault(ruleBook.getLatestChapter(), META_LATEST_CHAPTER);
            String latestChapterUrlQuery = StrUtil.emptyToDefault(ruleBook.getLatestChapterUrl(), META_LATEST_CHAPTER_URL);
            String lastUpdateTimeQuery = StrUtil.emptyToDefault(ruleBook.getLastUpdateTime(), META_LAST_UPDATE_TIME);
            String statusQuery = StrUtil.emptyToDefault(ruleBook.getStatus(), META_STATUS);

            ruleBook.setBookName(nameQuery);
            ruleBook.setAuthor(authorQuery);
            ruleBook.setIntro(introQuery);
            ruleBook.setCoverUrl(coverUrlQuery);
            ruleBook.setCategory(categoryQuery);
            ruleBook.setLatestChapter(latestChapterQuery);
            ruleBook.setLatestChapterUrl(latestChapterUrlQuery);
            ruleBook.setLastUpdateTime(lastUpdateTimeQuery);
            ruleBook.setStatus(statusQuery);
        }

        return rule;
    }

    /**
     * 获取当前激活的规则（带缓存）
     */
    public synchronized List<Rule> getActivatedRules() {
        if (cachedActivatedRules != null) {
            return cachedActivatedRules;
        }
        cachedActivatedRules = loadRulesFromPath(getActiveRulesPath());
        return cachedActivatedRules;
    }

    /**
     * 获取 rules 目录下全部规则（带缓存）
     */
    public synchronized List<Rule> getAllRules() {
        if (cachedAllRules != null) {
            return cachedAllRules;
        }
        cachedAllRules = loadRulesFromPath(AppConfigLoader.resolveRulesDir());
        return cachedAllRules;
    }

    /**
     * 获取激活规则文件路径
     */
    private String getActiveRulesPath() {
        Path path = Paths.get(APP_CONFIG.getActiveRules());
        if (path.isAbsolute()) {
            return path.toString();
        }
        return AppConfigLoader.resolveRulesDir() + APP_CONFIG.getActiveRules();
    }

    /**
     * @param pathname 规则目录路径 or 规则文件路径
     */
    private List<Rule> loadRulesFromPath(String pathname) {
        File file = new File(pathname);
        Assert.isTrue(file.exists(), "书源规则文件不存在: {}", file.getAbsolutePath());

        List<Rule> rules = FileUtil.loopFiles(file, f -> f.getName().endsWith(".json"))
                .stream()
                .flatMap(f -> JSONUtil.readJSONArray(f, CharsetUtil.CHARSET_UTF_8)
                        .toList(Rule.class)
                        .stream()
                        .map(SourceUtils::applyDefaultRule))
                .toList();

        // 填充自增 ID
        IntStream.range(0, rules.size())
                .forEach(i -> rules.get(i).setId(i + 1));

        return rules;
    }

    /**
     * 获取可聚合搜索的书源列表。排除不支持搜索的、搜索有限流的、搜索意义不大的、暂时无法访问的书源
     */
    public List<Source> getSearchableSources() {
        return getActivatedRules().stream()
                .filter(r -> !r.isDisabled() && r.getSearch() != null && !r.getSearch().isDisabled())
                .map(r -> {
                    AppConfig cfg = BeanUtil.copyProperties(APP_CONFIG, AppConfig.class);
                    cfg.setSourceId(r.getId());
                    return new Source(cfg);
                })
                .toList();
    }

    @SneakyThrows
    public List<SourceInfo> getActivatedSourcesWithAvailabilityCheck() {
        List<Rule> rules = SourceUtils.getActivatedRules();
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        CompletionService<SourceInfo> completionService = new ExecutorCompletionService<>(executor);
        OkHttpClient client = OkHttpClientFactory.create(APP_CONFIG);

        for (Rule r : rules) {
            completionService.submit(() -> {
                SourceInfo source = toSourceInfo(r);
                try {
                    Call call = client.newCall(new Request.Builder()
                            .url(r.getUrl())
                            .header(Header.USER_AGENT.toString(), RandomUA.generate())
                            .head() // 只发 HEAD 请求，不获取 body，更快！
                            .build());
                    call.timeout().timeout(3, TimeUnit.SECONDS);

                    // 放这里才最准确
                    long startTime = System.currentTimeMillis();
                    try (Response resp = call.execute()) {
                        source.setDelay((int) (System.currentTimeMillis() - startTime));
                        source.setCode(resp.code());
                    }
                } catch (Exception e) {
                    source.setDelay(-1);
                    source.setCode(-1);
                    if (EnvUtils.isDev()) {
                        Console.error(render("书源 {} ({}) 测试连通性异常：{}", "red"), r.getId(), r.getName(), e.getMessage());
                    }
                }

                return source;
            });
        }
        List<SourceInfo> res = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            // 获取最先完成的任务的结果
            res.add(completionService.take().get());
        }
        executor.shutdown();

        res.sort((o1, o2) -> {
            int delay1 = o1.getDelay() < 0 ? Integer.MAX_VALUE : o1.getDelay();
            int delay2 = o2.getDelay() < 0 ? Integer.MAX_VALUE : o2.getDelay();
            return Integer.compare(delay1, delay2);
        });

        return res;
    }

    public List<SourceInfo> getActivatedSources() {
        return SourceUtils.getActivatedRules().stream()
                .map(SourceUtils::toSourceInfo)
                .toList();
    }

    private SourceInfo toSourceInfo(Rule r) {
        boolean paginated = r.getChapter() != null && StrUtil.isNotBlank(r.getChapter().getNextPage());
        Integer ruleConc = r.getCrawl() != null ? r.getCrawl().getConcurrency() : null;
        return SourceInfo.builder()
                .id(r.getId())
                .name(r.getName())
                .url(r.getUrl())
                .comment(r.getComment())
                .needProxy(r.isNeedProxy())
                .disabled(r.isDisabled())
                .paginatedChapter(paginated)
                .ruleConcurrency(ruleConc)
                .build();
    }

    public void printActivatedSources() {
        ConsoleTable asciiTables = ConsoleTable.create()
                .setSBCMode(false)
                .addHeader("ID", "书源", "主页", "状态");
        getActivatedSources()
                .forEach(e -> asciiTables.addBody(
                        e.getId() + "",
                        e.getName(),
                        e.getUrl(),
                        e.isDisabled() ? "禁用" : "启用"
                ));
        Console.table(asciiTables);
    }

}
