# So Novel Desktop (macOS GUI)

基于 [freeok/so-novel](https://github.com/freeok/so-novel) 改写的 macOS 可视化桌面客户端，复用原项目 Java 21 抓取与导出引擎（OkHttp + Jsoup + Javet V8 + 虚拟线程 + epub4j / openhtmltopdf / HanLP），结合 **Tauri v2 + React + TypeScript + Tailwind CSS** 构建原生离线桌面应用。

## 核心功能

- **搜书工作台**：支持全源聚合搜索（含搜索建议、历史记录、结果二次筛选）与单源精准搜索 / 直连详情页 URL；支持一键选择 EPUB / TXT / PDF / HTML 导出。
- **批量下载**：选择书源并粘贴多行「书名 作者」或导入 `.txt` 书单，预检匹配后一键加入任务队列，未匹配项支持一键复制切换书源继续重试。
- **实时任务队列与日志**：基于 SSE 实时推送解析目录、并发章节抓取、电子书合并打包进度；支持取消任务、完成后直接打开或定位到 Finder，以及查看引擎运行日志。
- **本地书库**：查看导出目录中的电子书文件，支持按格式筛选、调用默认阅读器打开、在 Finder 中显示或删除。
- **书源管理**：可视化切换激活规则集（`main.json`、`no-search.json`、`proxy-required.json`、`cloudflare.json`、`rate-limit.json`），支持全量书源测速与查看单条规则 JSON 详情。
- **系统配置中心**：完整可视化编辑 `config.ini`（macOS 原生目录选择、默认格式、TXT 编码、并发与间隔/重试策略、简繁转换、HTTP 代理、Cloudflare Bypass、起点 Cookie），保存后即时热生效。

## 本地开发与构建

前置依赖：JDK 21、Maven 3.9+、Node.js 20+、Rust / Cargo。

```bash
# 1. 运行后端单元测试并打包 Java 内核
mvn test -Pmacos-arm64 -Dtest=DesktopBackendTest
mvn package -Pmacos-arm64 -Dmaven.test.skip=true

# 2. 准备 JRE 21 并打包 macOS .app / .dmg
./desktop/scripts/build-macos.sh arm64
```

开发模式启动（前端热更新 + Tauri 壳 + Java Sidecar）：

```bash
cd desktop
npm install
CI=false npx tauri dev
```

## 开源协议

本项目基于上游 [`freeok/so-novel`](https://github.com/freeok/so-novel) 衍生改写，遵循 **GNU AGPL-3.0** 开源协议。
