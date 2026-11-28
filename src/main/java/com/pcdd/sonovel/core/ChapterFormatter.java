package com.pcdd.sonovel.core;

import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.utils.HtmlUtils;

import java.util.regex.Pattern;

/**
 * @author pcdd
 * Created at 2024/12/4
 */
public class ChapterFormatter {

    private static final Pattern NON_P_TAG_PATTERN = Pattern.compile("<(?!p\\b)([^>]+)>(.*?)</\\1>");
    private final Rule.Chapter chapterRule;

    public ChapterFormatter(AppConfig config) {
        this.chapterRule = new Source(config).rule.getChapter();
    }

    /**
     * 格式化正文排版
     */
    public String format(String content) {
        // 这里的 content 不应被 cleanBlank（不能为  <divclass="xxx">），否则 clearAllAttributes 无效
        content = HtmlUtils.clearAllAttributes(content);

        // 标签闭合，例如：<tag>段落内容</tag>
        if (chapterRule.isParagraphTagClosed()) {
            // 非 <p> 闭合标签（例如 <span>段落</span>）替换为 <p>
            return NON_P_TAG_PATTERN.matcher(content).replaceAll("<p>$2</p>");
        }

        // 标签不闭合，例如：段落1<br><br>段落2
        StringBuilder contentBuilder = new StringBuilder();
        for (String line : content.split(chapterRule.getParagraphTag())) {
            if (!line.isBlank()) {
                contentBuilder.append("<p>").append(line).append("</p>");
            }
        }

        return contentBuilder.toString();
    }

}
