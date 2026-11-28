package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.util.NumberUtil;
import com.pcdd.sonovel.utils.LogUtils;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class LogTailServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        try {
            String fileName = req.getParameter("file");
            String linesParam = req.getParameter("lines");
            int maxLines = NumberUtil.isInteger(linesParam) ? Integer.parseInt(linesParam) : 200;

            List<String> files = LogUtils.listRecentLogFileNames();
            List<String> lines = LogUtils.readLatestLogLines(fileName, maxLines);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("files", files);
            payload.put("lines", lines);
            RespUtils.writeJson(resp, payload);
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, "读取日志失败: " + e.getMessage());
        }
    }

}
