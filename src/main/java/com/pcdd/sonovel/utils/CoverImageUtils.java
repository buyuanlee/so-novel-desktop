package com.pcdd.sonovel.utils;

import cn.hutool.core.lang.Console;
import cn.hutool.core.util.StrUtil;
import com.pcdd.sonovel.context.HttpClientContext;
import com.pcdd.sonovel.context.OkHttpClientFactory;
import com.pcdd.sonovel.model.Rule.Book;
import lombok.experimental.UtilityClass;
import okhttp3.OkHttpClient;
import okhttp3.Response;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 封面地址规范化、安全下载与兜底排版封面生成工具
 */
@UtilityClass
public class CoverImageUtils {

    private final String NO_COVER_PREFIX = "https://bookcover.yuewen.com/qdbimg/no-cover";

    /**
     * 结合详情页 URL 规范化封面链接（补全 // 协议相对路径与站内相对路径）
     */
    public String normalizeCoverUrl(String rawUrl, String pageUrl) {
        if (StrUtil.isBlank(rawUrl)) {
            return "";
        }
        String trimmed = rawUrl.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("//")) {
            String scheme = "https";
            if (StrUtil.isNotBlank(pageUrl)) {
                try {
                    String pageScheme = URI.create(pageUrl.trim()).getScheme();
                    if (StrUtil.isNotBlank(pageScheme)) {
                        scheme = pageScheme;
                    }
                } catch (Exception ignored) {
                }
            }
            return scheme + ":" + trimmed;
        }
        if (StrUtil.isNotBlank(pageUrl)) {
            try {
                return URI.create(pageUrl.trim()).resolve(trimmed).toString();
            } catch (Exception ignored) {
            }
        }
        return trimmed;
    }

    /**
     * 下载并校验封面图片，自动转为标准 JPEG 字节；失败返回 null
     */
    public byte[] downloadValidCoverBytes(String coverUrl) {
        String normalized = normalizeCoverUrl(coverUrl, null);
        if (StrUtil.isBlank(normalized)
                || normalized.startsWith(NO_COVER_PREFIX)
                || (!normalized.startsWith("http://") && !normalized.startsWith("https://"))) {
            return null;
        }

        OkHttpClient client = HttpClientContext.get();
        if (client == null) {
            client = OkHttpClientFactory.create();
        }

        try (Response resp = CrawlUtils.request(client, normalized, 8)) {
            if (!resp.isSuccessful() || resp.body() == null) {
                return null;
            }
            byte[] raw = resp.body().bytes();
            if (raw.length < 100) {
                return null;
            }

            BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw));
            if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
                return null;
            }

            // 已是标准 JPEG 直接返回原图字节，避免二次压缩损失清晰度
            if (isJpeg(raw)) {
                return raw;
            }
            return encodeAsJpeg(img);
        } catch (Exception e) {
            Console.error("下载封面 {} 失败：{}", normalized, e.getMessage());
            return null;
        }
    }

    /**
     * 获取封面字节：优先下载远程封面，若无效或不可达则生成本地排版封面
     */
    public byte[] resolveCoverBytes(Book book) {
        if (book != null) {
            byte[] remote = downloadValidCoverBytes(book.getCoverUrl());
            if (remote != null && remote.length > 0) {
                return remote;
            }
        }
        return generateFallbackCover(book);
    }

    /**
     * 绘制典雅排版兜底封面 (600x800 JPEG)
     */
    public byte[] generateFallbackCover(Book book) {
        int width = 600;
        int height = 800;
        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // 深靛青渐变底色
            GradientPaint bg = new GradientPaint(0, 0, new Color(30, 36, 54), width, height, new Color(17, 21, 33));
            g.setPaint(bg);
            g.fillRect(0, 0, width, height);

            // 双层细金线书框
            g.setColor(new Color(198, 166, 108, 190));
            g.setStroke(new BasicStroke(2.5f));
            g.drawRect(36, 36, width - 72, height - 72);
            g.setColor(new Color(198, 166, 108, 95));
            g.setStroke(new BasicStroke(1.0f));
            g.drawRect(46, 46, width - 92, height - 92);

            String fontName = pickCjkFont();
            String title = book != null && StrUtil.isNotBlank(book.getBookName()) ? book.getBookName().trim() : "未命名书籍";
            String author = book != null && StrUtil.isNotBlank(book.getAuthor()) ? book.getAuthor().trim() + " 著" : "";

            // 标题自适应字号与折行
            int titleFontSize = title.length() <= 6 ? 56 : title.length() <= 12 ? 44 : 36;
            Font titleFont = new Font(fontName, Font.BOLD, titleFontSize);
            g.setFont(titleFont);
            List<String> lines = wrapText(title, g.getFontMetrics(), width - 140, 3);

            int lineHeight = (int) (titleFontSize * 1.4);
            int startY = 270 - ((lines.size() - 1) * lineHeight) / 2;
            g.setColor(new Color(245, 240, 228));
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                int textW = g.getFontMetrics().stringWidth(line);
                g.drawString(line, (width - textW) / 2, startY + i * lineHeight);
            }

            // 中部装饰分隔线
            int dividerY = startY + lines.size() * lineHeight + 24;
            g.setColor(new Color(198, 166, 108, 180));
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(width / 2 - 70, dividerY, width / 2 + 70, dividerY);

            // 作者
            if (StrUtil.isNotBlank(author)) {
                g.setFont(new Font(fontName, Font.PLAIN, 26));
                g.setColor(new Color(204, 206, 214));
                int authorW = g.getFontMetrics().stringWidth(author);
                g.drawString(author, (width - authorW) / 2, dividerY + 56);
            }

            // 底部落款
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
            g.setColor(new Color(150, 156, 172));
            String footer = "SO NOVEL EDITION";
            int footerW = g.getFontMetrics().stringWidth(footer);
            g.drawString(footer, (width - footerW) / 2, height - 74);

            return encodeAsJpeg(canvas);
        } catch (IOException e) {
            throw new IllegalStateException("生成兜底封面失败", e);
        } finally {
            g.dispose();
        }
    }

    private byte[] encodeAsJpeg(BufferedImage src) throws IOException {
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, src.getWidth(), src.getHeight());
        g.drawImage(src, 0, 0, null);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpg", baos);
        return baos.toByteArray();
    }

    private boolean isJpeg(byte[] data) {
        return data.length >= 3
                && (data[0] & 0xFF) == 0xFF
                && (data[1] & 0xFF) == 0xD8
                && (data[2] & 0xFF) == 0xFF;
    }

    private String pickCjkFont() {
        Set<String> available = Set.copyOf(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()
        ));
        for (String candidate : List.of("PingFang SC", "Hiragino Sans GB", "STHeiti", "STSong", "Microsoft YaHei", "Noto Sans CJK SC")) {
            if (available.contains(candidate)) {
                return candidate;
            }
        }
        return Font.SERIF;
    }

    private List<String> wrapText(String text, FontMetrics fm, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (fm.stringWidth(current.toString() + c) > maxWidth && !current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
                if (lines.size() == maxLines) {
                    return lines;
                }
            }
            current.append(c);
        }
        if (!current.isEmpty() && lines.size() < maxLines) {
            lines.add(current.toString());
        }
        return lines;
    }

}
