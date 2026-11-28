package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import com.pcdd.sonovel.web.task.DownloadTaskManager;
import com.pcdd.sonovel.web.task.DownloadTaskManager.BatchResolveRequest;
import com.pcdd.sonovel.web.task.DownloadTaskManager.DownloadRequest;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public class TaskQueueServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        RespUtils.writeJson(resp, DownloadTaskManager.getInstance().listTasks());
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) {
        String uri = req.getRequestURI();
        try {
            if (uri.endsWith("/download")) {
                String body = IoUtil.read(req.getInputStream(), StandardCharsets.UTF_8);
                if (JSONUtil.isTypeJSONArray(body)) {
                    JSONArray arr = JSONUtil.parseArray(body);
                    List<DownloadRequest> list = arr.toList(DownloadRequest.class);
                    RespUtils.writeJson(resp, DownloadTaskManager.getInstance().submitAll(list));
                } else {
                    DownloadRequest single = JSONUtil.toBean(body, DownloadRequest.class);
                    RespUtils.writeJson(resp, DownloadTaskManager.getInstance().submit(single));
                }
                return;
            }

            if (uri.endsWith("/batch-resolve")) {
                String body = IoUtil.read(req.getInputStream(), StandardCharsets.UTF_8);
                BatchResolveRequest batchReq = JSONUtil.toBean(body, BatchResolveRequest.class);
                RespUtils.writeJson(resp, DownloadTaskManager.getInstance().batchResolve(batchReq));
                return;
            }

            if (uri.endsWith("/pause")) {
                String taskId = extractTaskId(req);
                RespUtils.writeJson(resp, DownloadTaskManager.getInstance().pause(taskId));
                return;
            }

            if (uri.endsWith("/resume")) {
                String taskId = extractTaskId(req);
                RespUtils.writeJson(resp, DownloadTaskManager.getInstance().resume(taskId));
                return;
            }

            if (uri.endsWith("/cancel")) {
                String taskId = extractTaskId(req);
                RespUtils.writeJson(resp, DownloadTaskManager.getInstance().cancel(taskId));
                return;
            }

            if (uri.endsWith("/clear")) {
                int removed = DownloadTaskManager.getInstance().clearFinished();
                RespUtils.writeJson(resp, Map.of("removed", removed));
                return;
            }

            RespUtils.writeError(resp, 404, "未知任务操作: " + uri);
        } catch (IllegalArgumentException e) {
            RespUtils.writeError(resp, 400, e.getMessage());
        } catch (Exception e) {
            RespUtils.writeError(resp, 500, e.getMessage());
        }
    }

    private String extractTaskId(HttpServletRequest req) throws java.io.IOException {
        String taskId = req.getParameter("taskId");
        if (StrUtil.isBlank(taskId)) {
            String body = IoUtil.read(req.getInputStream(), StandardCharsets.UTF_8);
            if (JSONUtil.isTypeJSONObject(body)) {
                taskId = JSONUtil.parseObj(body).getStr("taskId");
            }
        }
        return taskId;
    }

}
