package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.model.AppConfig;
import com.pcdd.sonovel.model.Rule;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class RulesManageServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        String uri = req.getRequestURI();
        try {
            if (uri.endsWith("/sources/detail")) {
                int id = Integer.parseInt(req.getParameter("id"));
                Rule rule = SourceUtils.getRule(id);
                RespUtils.writeJson(resp, rule);
                return;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("activeRules", AppConfigLoader.APP_CONFIG.getActiveRules());
            payload.put("files", SourceUtils.listRuleFiles());
            RespUtils.writeJson(resp, payload);
        } catch (IllegalArgumentException e) {
            RespUtils.writeError(resp, 400, e.getMessage());
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, e.getMessage());
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) {
        try {
            String body = IoUtil.read(req.getInputStream(), StandardCharsets.UTF_8);
            String activeRules = JSONUtil.parseObj(body).getStr("activeRules");
            if (StrUtil.isBlank(activeRules)) {
                RespUtils.writeError(resp, 400, "activeRules 不能为空");
                return;
            }
            AppConfig patch = new AppConfig();
            patch.setActiveRules(activeRules.trim());
            AppConfigLoader.updateAndSave(patch);
            SourceUtils.reloadRules();

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("activeRules", AppConfigLoader.APP_CONFIG.getActiveRules());
            payload.put("files", SourceUtils.listRuleFiles());
            payload.put("sources", SourceUtils.getActivatedSources());
            RespUtils.writeJson(resp, payload);
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, "切换规则集失败: " + e.getMessage());
        }
    }

}
