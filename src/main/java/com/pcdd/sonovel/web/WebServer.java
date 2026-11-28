package com.pcdd.sonovel.web;

import cn.hutool.core.lang.Console;
import com.pcdd.sonovel.core.AppConfigLoader;
import com.pcdd.sonovel.web.servlet.*;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.eclipse.jetty.ee11.servlet.DefaultServlet;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.util.Jetty;
import org.eclipse.jetty.util.resource.ResourceFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.EnumSet;

import static org.fusesource.jansi.AnsiRenderer.render;

public class WebServer {

    public static class LocalCorsFilter implements Filter {
        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            if (request instanceof HttpServletRequest req && response instanceof HttpServletResponse resp) {
                String origin = req.getHeader("Origin");
                if (origin != null && (origin.startsWith("http://localhost")
                        || origin.startsWith("http://127.0.0.1")
                        || origin.startsWith("tauri://")
                        || origin.startsWith("http://tauri.localhost")
                        || origin.startsWith("https://tauri.localhost"))) {
                    resp.setHeader("Access-Control-Allow-Origin", origin);
                    resp.setHeader("Vary", "Origin");
                } else {
                    resp.setHeader("Access-Control-Allow-Origin", "*");
                }
                resp.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
                resp.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");

                if ("OPTIONS".equalsIgnoreCase(req.getMethod())) {
                    resp.setStatus(HttpServletResponse.SC_OK);
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }

    public void start() {
        int port = AppConfigLoader.APP_CONFIG.getWebPort();
        String host = System.getProperty("web.host", "0.0.0.0");
        Server server = new Server(new InetSocketAddress(host, port));
        ServletContextHandler context = createServletContext();
        registerServlets(context);
        server.setHandler(context);
        try {
            server.start();
            Console.log("SoNovel {}", "v" + AppConfigLoader.APP_CONFIG.getVersion());
            Console.log(render("✔ Web server started (Jetty {})", "green"), Jetty.VERSION);
            Console.log(render("➜ Local: http://{}:{}/", "blue"), host, port);
            server.join();
        } catch (Exception e) {
            Console.error(e, render("✖ Startup failed.", "red"));
        }
    }

    private ServletContextHandler createServletContext() {
        ServletContextHandler context = new ServletContextHandler("/");
        context.setBaseResource(ResourceFactory.of(context)
                .newResource(WebServer.class.getClassLoader().getResource("static")));
        return context;
    }

    private void registerServlets(ServletContextHandler context) {
        context.addFilter(LocalCorsFilter.class, "/*", EnumSet.of(DispatcherType.REQUEST));

        context.addServlet(BookFetchServlet.class, "/book-fetch");
        context.addServlet(BookDownloadServlet.class, "/book-download");
        context.addServlet(LocalBookListServlet.class, "/local-books");
        context.addServlet(AggregatedSearchServlet.class, "/search/aggregated");
        context.addServlet(DownloadProgressSseServlet.class, "/download-progress");
        context.addServlet(ConfigServlet.class, "/config");
        context.addServlet(BookDeleteServlet.class, "/book-delete");
        context.addServlet(SourceListServlet.class, "/sources");
        context.addServlet(SourceListServlet.class, "/sources/check");
        context.addServlet(SuggestionServlet.class, "/suggestion");

        // 桌面端新增 REST API
        context.addServlet(HealthServlet.class, "/api/health");
        context.addServlet(ConfigServlet.class, "/api/config");
        context.addServlet(SingleSearchServlet.class, "/api/search/single");
        context.addServlet(RulesManageServlet.class, "/api/rules");
        context.addServlet(RulesManageServlet.class, "/api/rules/switch");
        context.addServlet(RulesManageServlet.class, "/api/sources/detail");
        context.addServlet(TaskQueueServlet.class, "/api/tasks");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/download");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/batch-resolve");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/pause");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/resume");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/cancel");
        context.addServlet(TaskQueueServlet.class, "/api/tasks/clear");
        context.addServlet(BookProbeServlet.class, "/api/book/probe");
        context.addServlet(LogTailServlet.class, "/api/logs");

        ServletHolder staticHolder = new ServletHolder("default", DefaultServlet.class);
        // 不显示目录列表，但子文件依然可访问
        staticHolder.setInitParameter("dirAllowed", "false");
        context.addServlet(staticHolder, "/");
    }

}
