package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.io.IoUtil;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.charset.StandardCharsets;

public class ConfigServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        AppConfig cfg = AppConfigLoader.APP_CONFIG;
        RespUtils.writeJson(resp, cfg);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) {
        try {
            String body = IoUtil.read(req.getInputStream(), StandardCharsets.UTF_8);
            AppConfig incoming = JSONUtil.toBean(body, AppConfig.class);
            AppConfig updated = AppConfigLoader.updateAndSave(incoming);
            RespUtils.writeJson(resp, updated);
        } catch (IllegalArgumentException e) {
            RespUtils.writeError(resp, 400, e.getMessage());
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, "保存配置失败: " + e.getMessage());
        }
    }

}
