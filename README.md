# 社区一站式服务平台

软件工程课程项目。业务依据见 [需求文档 V1.0 整合版](docs/需求文档-V1.0.md)。当前构建从空库启动，只执行数据库迁移和系统初始化。社区、账号和业务资料由操作者创建。

## Windows 本地运行

在项目根目录打开 PowerShell，确认 Docker Desktop 使用 Linux 容器。首次启动复制配置模板，然后在 `.env` 的 `POSTGRES_PASSWORD=` 后填入自选的数据库密码。已有 `.env` 时保留文件，只核对相关值。数据库卷初始化后，沿用对应密码。

```powershell
Copy-Item .env.example .env  # 仅在 .env 尚不存在时执行
notepad .env
docker compose version
docker info
docker compose config -q
docker compose up --build -d --wait
docker compose ps
```

默认日常项目为 `community-portal-live`，打开 [本机登录页](http://127.0.0.1:8080/login)。端口冲突时，修改 `.env` 的 `APP_PORT` 并使用相应回环地址。数据库只在 Compose 内网可访问。首次构建会下载镜像及依赖，Java 21 与 Maven Wrapper 均由构建镜像提供。可用 `docker compose logs --tail 100 db app` 查询启动和 Flyway 状态。

## 首次建立社区和管理员

1. 等 `app` 和 `db` 都显示 `healthy`。建立本机私有目录 `secrets`，新建其中的 `bootstrap.properties`，用 UTF-8 保存。以下值只说明格式，管理员账号、名称和密码均由操作者自行填写。按 Java properties 格式书写，密码包含反斜杠时用 `\\` 表示单个反斜杠。

   ```properties
   community.code=填写小写社区编码
   community.name=填写社区名称
   admin.username=填写管理员账号
   admin.display-name=填写管理员显示名
   admin.password=填写管理员密码
   ```

   社区编码以小写字母开头，可包含小写字母、数字和短横线。账号以字母开头，长 3–40 位，可用英文字母、数字、点、下划线或短横线。密码至少 8 个字符，且 UTF-8 至多 72 字节。

2. 执行本机初始化命令。应用读取只读挂载中的配置，事务内创建社区和首位管理员，只保存 BCrypt 哈希。命令结束后妥善移除本机明文文件。`secrets/` 和 `.env` 均已被 Git 忽略。

   ```powershell
   $bootstrapFile = (Resolve-Path .\secrets\bootstrap.properties).Path
   docker compose run --rm --no-deps -T -v "${bootstrapFile}:/run/portal-bootstrap.properties:ro" app --bootstrap-community /run/portal-bootstrap.properties
   ```

   同一社区编码再次初始化会被拒绝，账号冲突会回滚本次创建。已有社区增加管理员，请由其管理员在「账号审核 → 管理员邀请」生成一次性邀请。公开注册页要求管理员邀请；居民可选择已有社区自行注册，餐厅、配送、照护及合作人员须审核启用。

3. 用刚创建的管理员登录。打开「社区基础资料」登记餐厅和公共设施，并给餐厅分配已经审核启用的餐厅人员。餐厅人员登录后维护菜单、菜品规格、开放时段、供应和证明附件。管理员从「合作人员」维护合作档案和派单类别；居民建立家庭后，管理员从「水电户号关联」建立或绑定户号。资格审核、账单、异常和广场继续从管理工作台办理。

## 居民工作台与邻里广场

工作台左栏包含六项服务及邻里广场。右上角「个人信息」提供姓名、头像、家庭档案与授权。顶栏可切换显示模式与主题色。

广场展示本社区通过审核的正式帖子。支持组合搜索标题或正文、分类和标签片段；作者编辑后重新审核，新版本通过前保留最近一次公开版本。帖子和回复各有独立的点赞计数，回复可嵌套和按最热或最新排列，作者可置顶回复。居民可举报、删除本人帖子、加入群组和支持建议。管理员可审核帖子、处理举报、软删除本社区帖子、维护群组和愿望进度。空社区显示空列表与可用的录入入口。原独立预览目录仅供历史设计参考。

## 停止、备份和隔离验收

- 日常停止使用 `docker compose down`，恢复使用 `docker compose up -d --wait`。普通重建保留 `postgres-data` 和 `repair-uploads`，包括业务附件和头像。`down -v` 会删除当前项目的两个数据卷。
- 独立验收使用不同项目名、独立配置和回环端口。本轮项目 `community-portal-clean-check` 在 [18085](http://127.0.0.1:18085/login)，手工建立的测试记录保留在该项目中。完整命令和实测记录见 [空库逐项测试手册](docs/空库逐项测试手册.md)。
- 原 `community-portal` 项目的数据库和上传卷保持原状，2026 年 11 月 19 日停机只读备份位于本机 `.verify/legacy-20261119/`，包含两份归档、内容清单及校验文件。旧库混有用户录入记录，按历史数据整体保留；若要迁入日常实例，须另做可核对的迁移清单。历史手册和脚本中的固定账号、固定编号及虚拟时间入口仅对应旧提交的专项记录。
- 到期提醒和业务超时扫描根据项目时区与真实时钟运行。可在 `.env` 调整提醒节点、巡检开关和质量阈值。住户疏通预约须先由运营方在 `.env` 设置 `REPAIR_CHECK_FEE`，然后重建 `app`；未配置时该预约入口提示暂不可用。其他便民服务正常开放。涉及正式费用、时限和治理的规则见缺口清单。平台记录价格、费用确认和模拟结算；缴费仍走原有渠道。

## 交付材料

- [空库逐项测试手册](docs/空库逐项测试手册.md)和[本轮验收记录](docs/验收记录.md#无内置示例空库验收)。
- [功能缺口清单](docs/功能缺口清单.md)区分本轮实测、待复验、缺少入口、待确认规则与后续版本。
- [用户手册](docs/用户手册.md)按角色介绍日常办理；[技术交付](docs/技术交付.md)保留架构与数据模型。
- [历史 V25 验收](docs/验收记录.md#标签搜索帖子软删除与回复互动v25)和[阶段 5 验收](docs/验收记录.md#阶段-5-首版整体验收)可供回归比对。当前新装按空库手册复做。

本机具备 Java 21 时可运行 `./mvnw.cmd verify`，包含单元测试和 Spotless。Docker 镜像构建也运行相同检查。
