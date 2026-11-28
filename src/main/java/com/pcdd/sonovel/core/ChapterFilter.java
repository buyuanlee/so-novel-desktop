package com.pcdd.sonovel.core;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Chapter;
import com.pcdd.sonovel.utils.CrawlUtils;
import com.pcdd.sonovel.utils.HtmlUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author pcdd
 * Created at 2024/3/17
 */
public class ChapterFilter extends Source {

    private static final Pattern TITLE_NUMBER_PATTERN = Pattern.compile("^(\\d+)\\s*\\.\\s*(.+)$");
    private static final Pattern HTML_ENTITY_PATTERN = Pattern.compile("&[^;]+;");
    private final Pattern filterTxtPattern;
    private final String filterTag;

    public ChapterFilter(AppConfig config) {
        super(config);
        String filterTxt = rule.getChapter() != null ? rule.getChapter().getFilterTxt() : null;
        this.filterTxtPattern = StrUtil.isNotEmpty(filterTxt) ? Pattern.compile(filterTxt) : null;
        this.filterTag = rule.getChapter() != null ? rule.getChapter().getFilterTag() : null;
    }

    /**
     * 主过滤方法
     */
    public Chapter filter(Chapter chapter) {
        return new FilterBuilder(chapter)
                .filterInvisibleChars(true)
                .filterEscape(true)
                .filterAds(true)
                .filterTitle(true)
                .build();
    }

    /**
     * 建造者类，用于动态组合过滤步骤
     */
    public class FilterBuilder {
        private String title;
        private String content;
        private boolean applyInvisibleCharsFilter;
        private boolean applyEscapeFilter;
        private boolean applyAdsFilter;
        private boolean applyDuplicateTitleFilter;

        public FilterBuilder(Chapter chapter) {
            this.title = chapter.getTitle();
            this.content = chapter.getContent();
        }

        public FilterBuilder filterInvisibleChars(boolean apply) {
            this.applyInvisibleCharsFilter = apply;
            return this;
        }

        public FilterBuilder filterEscape(boolean apply) {
            this.applyEscapeFilter = apply;
            return this;
        }

        public FilterBuilder filterAds(boolean apply) {
            this.applyAdsFilter = apply;
            return this;
        }

        public FilterBuilder filterTitle(boolean apply) {
            this.applyDuplicateTitleFilter = apply;
            return this;
        }

        public Chapter build() {
            if (applyInvisibleCharsFilter) {
                this.content = CrawlUtils.cleanInvisibleChars(this.content);
            }
            if (this.content == null) {
                this.content = "";
            }

            if (applyEscapeFilter) {
                this.content = HTML_ENTITY_PATTERN.matcher(this.content).replaceAll("");
            }

            if (applyAdsFilter) {
                String filteredContent = filterTxtPattern != null
                        ? filterTxtPattern.matcher(this.content).replaceAll("")
                        : this.content;
                this.content = HtmlUtils.removeTags(filteredContent, filterTag);
            }

            if (applyDuplicateTitleFilter && this.title != null) {
                String regex = "^(\\s|<[^>]+>)*(%s|%s)".formatted(
                        Pattern.quote(this.title),
                        Pattern.quote(StrUtil.cleanBlank(this.title))
                );
                this.content = this.content.replaceFirst(regex, "$1");

                Matcher matcher = TITLE_NUMBER_PATTERN.matcher(this.title);
                if (matcher.find()) {
                    this.title = "第%s章 %s".formatted(matcher.group(1), matcher.group(2));
                }
            }

            this.content = HtmlUtil.cleanEmptyTag(this.content);

            return Chapter.builder()
                    .title(this.title)
                    .content(this.content)
                    .build();
        }
    }

}
