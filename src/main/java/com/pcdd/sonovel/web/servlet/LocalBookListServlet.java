package com.pcdd.sonovel.web.servlet;

import cn.hutool.core.io.FileUtil;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.web.model.LocalBookItem;
import com.pcdd.sonovel.web.util.RespUtils;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class LocalBookListServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        File dir = new File(AppConfigLoader.APP_CONFIG.getDownloadPath());
        File[] files = dir.listFiles(f -> f.isFile() && !f.getName().startsWith("."));

        List<LocalBookItem> list = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                LocalBookItem localBookItem = new LocalBookItem();
                localBookItem.setName(f.getName());
                localBookItem.setPath(f.getAbsolutePath());
                localBookItem.setExt(FileUtil.extName(f).toLowerCase());
                localBookItem.setSize(f.length());
                localBookItem.setTimestamp(f.lastModified());
                list.add(localBookItem);
            }
        }
        list.sort(Comparator.comparingLong(LocalBookItem::getTimestamp).reversed());

        RespUtils.writeJson(resp, list);
    }

}
