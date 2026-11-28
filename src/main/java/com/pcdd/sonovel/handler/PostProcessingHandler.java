package com.pcdd.sonovel.handler;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Console;
import com.pcdd.sonovel.model.Rule.Book;
import com.pcdd.sonovel.utils.CoverImageUtils;

import java.io.File;

import static org.fusesource.jansi.AnsiRenderer.render;

/**
 * @author pcdd
 * Created at 2024/12/4
 */
public interface PostProcessingHandler {

    void handle(Book book, File saveDir);

    /**
     * 保存封面图片到导出目录（使用统一 OkHttp + 兜底排版封面）
     */
    default void downloadCover(Book book, File saveDir) {
        try {
            byte[] coverBytes = CoverImageUtils.resolveCoverBytes(book);
            if (coverBytes != null && coverBytes.length > 0) {
                FileUtil.writeBytes(coverBytes, new File(saveDir, "0_封面.jpg"));
            }
        } catch (Exception e) {
            Console.error(render("TXT/HTML 最新封面 {} 下载失败：{}", "red"),
                    book != null ? book.getCoverUrl() : "", e.getMessage());
        }
    }

}
