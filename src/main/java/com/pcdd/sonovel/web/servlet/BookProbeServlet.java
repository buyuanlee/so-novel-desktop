package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.core.Source;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Chapter;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.model.Rule.Book;
import com.pcdd.sonovel.parser.BookParser;
import com.pcdd.sonovel.parser.TocParser;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 搜索页按需探查书籍详情与目录章节数，用于估算导出文件大小
 */
public class BookProbeServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        try {
            String url = req.getParameter("url");
            String sourceIdStr = req.getParameter("sourceId");
            if (StrUtil.isBlank(url)) {
                RespUtils.writeError(resp, 400, "参数 url 不能为空");
                return;
            }

            AppConfig cfg = BeanUtil.copyProperties(AppConfigLoader.APP_CONFIG, AppConfig.class);
            int sourceId = StrUtil.isNotBlank(sourceIdStr)
                    ? Integer.parseInt(sourceIdStr)
                    : SourceUtils.getRule(url.trim()).getId();
            cfg.setSourceId(sourceId);

            Rule rule = new Source(cfg).rule;
            Book book = new BookParser(cfg).parse(url.trim());
            List<Chapter> toc = new TocParser(cfg).parseAll(url.trim());
            int chapterCount = toc == null ? 0 : toc.size();

            // 基于常规网络小说单章约 3000 汉字（~9.5KB UTF-8）进行格式体积估算
            long estTxtBytes = chapterCount * 9500L;
            long estEpubBytes = chapterCount * 4200L;
            long estPdfBytes = chapterCount * 12500L;
            long estHtmlBytes = chapterCount * 4500L;

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("url", url.trim());
            payload.put("sourceId", rule.getId());
            payload.put("sourceName", rule.getName());
            payload.put("bookName", book.getBookName());
            payload.put("author", book.getAuthor());
            payload.put("intro", book.getIntro());
            payload.put("latestChapter", book.getLatestChapter());
            payload.put("chapterCount", chapterCount);
            payload.put("estimatedBytes", Map.of(
                    "txt", estTxtBytes,
                    "epub", estEpubBytes,
                    "pdf", estPdfBytes,
                    "html", estHtmlBytes
            ));
            RespUtils.writeJson(resp, payload);
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, "探测书籍目录失败: " + e.getMessage());
        }
    }

}
