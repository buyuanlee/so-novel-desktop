package com.pcdd.sonovel.handler;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Console;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import com.pcdd.sonovel.context.BookContext;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule.Book;
import lombok.AllArgsConstructor;
import lombok.SneakyThrows;

import java.io.File;
import java.util.Set;

/**
 * @author pcdd
 * Created at 2024/3/17
 */
@AllArgsConstructor
public class CrawlerPostHandler {

    private final AppConfig config;
    private static final Set<String> EXTENSIONS = Set.of("txt", "epub", "html", "pdf");

    @SneakyThrows
    public void handle(File saveDir) {
        Book book = BookContext.get();
        String extName = config.getExtName();
        StringBuilder s = new StringBuilder(StrUtil.format("<== 章节下载完毕《{}》({})，", book.getBookName(), book.getAuthor()));

        if (EXTENSIONS.contains(extName.toLowerCase())) {
            s.append("正在生成 ").append(extName.toUpperCase());
        }
        if ("txt".equals(extName)) {
            s.append(" (%s 编码)".formatted(CharsetUtil.parse(config.getTxtEncoding())));
        }
        Console.log(s.append("..."));

        // 等待文件系统更新索引，并安全校验目录是否存在
        int attempts = 10;
        while ((!saveDir.exists() || FileUtil.isDirEmpty(saveDir)) && attempts > 0) {
            Thread.sleep(100);
            attempts--;
        }

        if (!saveDir.exists() || FileUtil.isDirEmpty(saveDir)) {
            throw new IllegalStateException("临时章节目录不存在或有效章节数为 0: " + saveDir.getName());
        }

        PostHandlerFactory.getHandler(extName, config).handle(book, saveDir);

        if (EXTENSIONS.contains(extName.toLowerCase()) && config.getPreserveChapterCache() == 0 && saveDir.exists()) {
            FileUtil.del(saveDir);
        }
    }

}
