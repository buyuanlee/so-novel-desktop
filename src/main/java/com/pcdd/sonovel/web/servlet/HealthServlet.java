package com.pcdd.sonovel.web.servlet;

import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.utils.SourceUtils;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.LinkedHashMap;
import java.util.Map;

public class HealthServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", "ready");
        payload.put("version", AppConfigLoader.APP_CONFIG.getVersion());
        payload.put("activeRules", AppConfigLoader.APP_CONFIG.getActiveRules());
        payload.put("sourceCount", SourceUtils.getActivatedRules().size());
        payload.put("downloadPath", AppConfigLoader.APP_CONFIG.getDownloadPath());
        RespUtils.writeJson(resp, payload);
    }

}
