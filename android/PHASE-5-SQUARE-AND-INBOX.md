# 安卓第四步收尾与第五步 · 完整站内消息、异常中心与邻里广场

从周期计划与界面升级提交 `6884f78` 建立开发分支 `codex/android-incidents-square`。18101 沿用 `community-portal-android-meals`、PostgreSQL V42 与上传卷，未新增迁移。

## 范围与移动接口

路径前缀 `/api/mobile/v1`，统一要求居民身份、既有会话与 CSRF，均注册于 `MobileErrors`。

| 模块 | 接口 | 作用 |
| --- | --- | --- |
| 完整站内消息 | `GET /messages`、`GET /messages/{id}`、`POST /messages/{id}/read`、`POST /messages/read-all`、`POST /messages/{id}/feedback` | 全业务站内消息分页筛选、未读数、单条/全部已读、社区人工提醒反馈，以及跳转原报修/助餐/宠物/账单/周期计划/异常详情 |
| 异常中心 | `GET /incidents`、`GET /incidents/{id}`、`POST /incidents/{id}/feedback`、`GET /incidents/{id}/attachment` | 居民可见异常列表、详情与时间线（裁剪管理员内部备注）、来源业务跳转、居民反馈与鉴权附件查看 |
| 邻里广场 | `GET/POST /square/posts`、`GET /square/posts/{id}`、`POST /square/posts/{id}/revise\|vote\|replies\|report`、`GET /square/events`、`POST /square/events/{id}/signup`、`GET/POST /square/wishes`、`POST /square/wishes/{id}/support` | 话题浏览/搜索/发帖/改版/点赞/回复/置顶/举报、社区活动报名与取消、愿望清单提出/支持/跟进记录 |

## 18101 跨端验收 · 2026-11-26

- Maven **28/28** 单测与 Spotless 通过，18101 保卷重建后 `healthy`（`/health` 返回 `ready`，Flyway V42）。
- 调试 APK 编译并安装至模拟器，SHA-256：`BD111871E3742DC6792CFC76B08280722F15CFED98F29B8E57A8E720AD083EE2`。
- 实测非居民访问 `403`、缺 CSRF `403`、跨社区帖子拦截通过；全量站内消息（含周期预约更新）、异常中心、邻里广场发帖 #1 与改版（v2）、愿望清单 #1 创建与支持/取消支持全部通过。

居民端全部功能入口已上线，下一步进入第六步（其余五类角色业务端）。
