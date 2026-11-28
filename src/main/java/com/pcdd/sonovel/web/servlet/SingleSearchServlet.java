package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.core.HtmlExtractor;
import com.pcdd.sonovel.core.Source;
import com.pcdd.sonovel.handler.SearchResultsHandler;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.model.Rule.Book;
import com.pcdd.sonovel.model.SearchResult;
import com.pcdd.sonovel.parser.BookParser;
import com.pcdd.sonovel.parser.SearchParser;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.List;

/**
 * 独立书源搜索 / 指定详情页直连解析（对应 TUI SingleSearchAction）
 */
public class SingleSearchServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        try {
            String sourceIdStr = req.getParameter("sourceId");
            String kw = req.getParameter("kw");
            String bookUrl = req.getParameter("bookUrl");

            if (StrUtil.isBlank(sourceIdStr) && StrUtil.isBlank(bookUrl)) {
                RespUtils.writeError(resp, 400, "sourceId 或 bookUrl 不可同时为空");
                return;
            }

            AppConfig cfg = BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
            if (StrUtil.isNotBlank(sourceIdStr)) {
                cfg.setSourceId(Integer.parseInt(sourceIdStr));
            } else {
                cfg.setSourceId(SourceUtils.getRule(bookUrl).getId());
            }

            Rule rule = new Source(cfg).rule;
            if (rule.isDisabled()) {
                RespUtils.writeError(resp, 400, "书源 %s (%s) 已被禁用".formatted(rule.getId(), rule.getName()));
                return;
            }

            if (StrUtil.isNotBlank(bookUrl)) {
                String resolvedUrl = rule.getBook() != null && StrUtil.isNotBlank(rule.getBook().getUrl())
                        ? HtmlExtractor.executeDsl(rule.getBook().getUrl(), bookUrl.trim())
                        : bookUrl.trim();
                Book book = new BookParser(cfg).parse(resolvedUrl);
                SearchResult sr = SearchResult.builder()
                        .sourceId(rule.getId())
                        .sourceName(rule.getName())
                        .url(resolvedUrl)
                        .bookName(book.getBookName())
                        .author(book.getAuthor())
                        .intro(book.getIntro())
                        .category(book.getCategory())
                        .latestChapter(book.getLatestChapter())
                        .lastUpdateTime(book.getLastUpdateTime())
                        .status(book.getStatus())
                        .build();
                RespUtils.writeJson(resp, List.of(sr));
                return;
            }

            if (StrUtil.isBlank(kw)) {
                RespUtils.writeError(resp, 400, "搜索关键词 kw 不能为空");
                return;
            }
            if (rule.getSearch() == null || rule.getSearch().isDisabled()) {
                RespUtils.writeError(resp, 400, "书源 %s (%s) 不支持关键词搜索，请直接输入书籍详情页链接".formatted(rule.getId(), rule.getName()));
                return;
            }

            List<SearchResult> raw = new SearchParser(cfg).parse(kw.trim());
            List<SearchResult> results = SearchResultsHandler.filterAndSort(raw, kw.trim());
            RespUtils.writeJson(resp, results);
        } catch (IllegalArgumentException e) {
            RespUtils.writeError(resp, 400, e.getMessage());
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, "单源搜索失败: " + e.getMessage());
        }
    }

}
