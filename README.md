# 社区一站式服务平台

软件工程课程项目。业务依据见 [需求文档 V1.0 整合版](docs/需求文档-V1.0.md)。根目录的需求填写模板和 AI 提示词保留作参考。

## Windows 本地运行

开发计划第 4 节的默认启动方式为 Docker Compose 同时启动 `app` 和 `db`。日常只需 Docker Desktop（Linux 容器模式）、Docker Compose 和桌面浏览器。Java 21 和 Maven Wrapper 在应用镜像构建阶段运行。

在项目根目录打开 PowerShell，启动 Docker Desktop 并等引擎就绪，然后依次执行：

```powershell
docker compose version
docker info
docker compose config -q
docker compose up --build -d
docker compose ps
docker compose logs --tail 100 db app
```

首次构建需要访问镜像仓库、Ubuntu 软件包仓库和 Maven Central。课堂前完成下载、构建和试运行。等 `db` 与 `app` 都显示 `healthy` 后，打开 [http://localhost:8080](http://localhost:8080)。应用使用容器网络中的 `db` 连接 PostgreSQL，启动时由 Flyway 迁移。网页端口仅绑定本机 `127.0.0.1`，数据库无宿主机端口映射。

若 8080 已占用，首次启动前执行 `Copy-Item .env.example .env`，把 `.env` 的 `APP_PORT` 改为例如 `8081`，之后打开 [http://localhost:8081](http://localhost:8081)。已有 `.env` 时直接修改它。已有数据库卷时，保持与初始化时一致的数据库密码。

若 `docker info` 提示 `dockerDesktopLinuxEngine` 命名管道不可用，请先在 Docker Desktop 确认 Linux 引擎已经启动，再执行上述 Compose 启动和健康检查。

## 演示账号

下列账号均为课程样例。共享演示密码为 `DemoPortal!2026`。

| 账号 | 社区与身份 |
|---|---|
| `resident` | 青禾社区，居民甲、演示家庭负责人 |
| `family` | 青禾社区，按对象授权的家属 |
| `viewer` | 青禾社区，只获王阿姨助餐记录查看权限的家属 |
| `outsider` | 晴川社区，其他社区的居民 |
| `admin` | 青禾社区，社区管理员 |
| `worker` | 青禾社区，合作维修人员周师傅 |
| `unassigned` | 青禾社区，合作维修人员林师傅，用于未派单校验 |
| `multi` | 青禾社区，同时拥有居民与合作人员入口 |
| `restaurant`、`courier`、`carer` | 青禾社区，餐厅、配送、照护者入口 |

先用 `multi` 登录，选择「居民服务区」，再切换到「合作人员工作台」，然后访问 `/resident` 检查拒绝提示。退出后访问 `/roles` 应返回登录页。用 `resident` 查看家庭档案的成员、宠物、联系人、户号及权限，用 `viewer` 复核可见范围。维护户号需要在社区后台操作。可用不同的浏览器配置文件维持不同账号会话。

## 停止与重置

日常停止运行 `docker compose down`，下次可用 `docker compose up -d` 恢复。正常停止保留 PostgreSQL 数据及报修照片的命名卷。演示样例只在对应初始化步骤首次执行时加载。

**仅在明确要清空课堂数据时**运行 `docker compose down --volumes`。它会删除项目的数据库卷与报修照片卷，已保存的家庭资料、工单、操作历史和图片会被清除。下一次 `docker compose up -d` 会从空库重新初始化样例。
