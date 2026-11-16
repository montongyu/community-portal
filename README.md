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

## 公共报修演示

1. 用 `resident` 登录，进入「公共报修 → 提交报修」，选择「1 栋 2 楼 · 楼道灯」。填写「靠近西侧楼梯」「楼道灯无法点亮」，上传 [走廊演示图片](docs/demo-hallway.png) 并提交。记下详情页上的工单编号和照片链接。
2. 用 `admin` 登录，打开「社区报修工单」中的同一编号，填写受理说明并点击「确认受理」。选择「维修员周师傅」，点击「确认派单」。候选人须在本社区拥有合作人员身份，合作有效并符合设施类别。
3. 用 `worker` 登录，从「我的派单」打开工单，填写「更换灯泡，测试照明正常」，可上传处理照片，点击「提交结果待验收」。
4. 用 `admin` 打开同一工单，填写「现场验收通过」并验收。切回 `resident`，刷新详情，核对「已提交 → 已受理 → 已派单 → 待验收 → 已验收」及各步操作者、时间、说明和照片。
5. 用 `outsider` 访问 `/resident/repairs/<编号>` 和居民照片链接，两者返回 404。用 `unassigned` 打开「我的派单」，确认列表没有这条工单，并访问 `/partner/repairs/<编号>` 检查 404。后端也拒绝该账号的结果提交，见[验收记录](docs/验收记录.md)。
6. 运行 `docker compose down`，再运行 `docker compose up -d`。等服务健康后用原账号重新登录，核对工单、照片、时间线和家庭授权；用 `multi` 核对仍有居民与合作人员两个角色。

目前居民只能看自己提交的工单，社区只能看本社区工单，合作人员只能看分配给自己的工单。照片通过同一工单权限校验提供。重复报修合并、居民反馈重开、合作人员管理与后续业务会按开发计划继续迭代。

## 停止与重置

日常停止运行 `docker compose down`，下次可用 `docker compose up -d` 恢复。正常停止保留 PostgreSQL 数据及报修照片的命名卷。演示样例只在对应初始化步骤首次执行时加载。

**仅在明确要清空课堂数据时**运行 `docker compose down --volumes`。它会删除项目的数据库卷与报修照片卷，已保存的家庭资料、工单、操作历史和图片会被清除。下一次 `docker compose up -d` 会从空库重新初始化样例。

## 后续迭代

沿用同一个 `app` 和 `db`。把便民服务接到现有合作人员、工单和受理体系，为公共和私人费用定义各自的确认规则。助餐和宠物照护分别增加业务页面、状态及迁移，调用家庭档案与按对象授权。水电以已有户号关联为基础，增加账单、缴费反馈、核对、站内及人工提醒。日历、周期计划和异常中心通过原业务记录联动。家庭授权撤销再接入任务交接和后续提醒取消。新增表和规则继续用新版本 Flyway 迁移。
