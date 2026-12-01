# 青禾社区 · 网页预览

双击 [index.html](index.html) 就可以在浏览器体验。页面使用示例数据，支持按分类筛选、搜索、切换排序、查看话题与回复，以及添加刷新后会清除的预览话题。

## 用 Docker 预览

在项目根目录运行：

```powershell
docker compose -f community-preview/compose.yaml up --build -d
```

打开 [http://localhost:8090](http://localhost:8090)。容器用 Nginx 提供静态文件，只绑定本机回环地址。端口被占用时，在启动前设置 `$env:PREVIEW_PORT = '8091'`，再访问对应端口。停止预览：

```powershell
docker compose -f community-preview/compose.yaml down
```

页面布局参考 [Baklib Community 模板文档](https://github.com/baklib-templates/community/blob/main/README.zh-CN.md)，用独立的 HTML、CSS 和 JavaScript 实现。
