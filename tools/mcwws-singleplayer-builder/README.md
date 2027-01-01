# MCWWS_SingleplayerBuilder

Minecraft Java 26.3、Fabric Loader 0.19.5 或兼容的新版本、Java 25。
把构建生成的 JAR 放入 Fabric 实例的 mods 目录，启动一次游戏，
像平时一样进入单人世界。模组无需 Fabric API。

在能访问本机网络的桌面 AI 中添加 Streamable HTTP MCP 连接，
地址为 http://127.0.0.1:8766/mcp。保存连接后确认能看到
player_status、preview_halloween_road、build_halloween_road 和
undo_last_build。无状态 JSON 传输，游戏启动时监听本机端口。
0.2.1 在退出客户端时关闭 HTTP 服务和请求线程池。更新时先把旧版 JAR
备份到 mods 目录之外，再把新版本放入 mods 目录。
如果切换到 AI 窗口时游戏会暂停，请用并排窗口运行或关掉游戏的失焦暂停。

## 历史版下载

[下载 0.2.0（Fabric / Java 26.3）](https://github.com/RyanYu0118/MCWWS/releases/download/singleplayer-builder-v0.2.0/MCWWS_SingleplayerBuilder-0.2.0.jar)

SHA-256：293BBD22FCEAFCB49D060EEA7BC744483C9972B3192F888515A1C4B40F90C213

## 通用建造

AI 按笔记内容生成逐格 blocks 数组，再发送到 preview_build。
每项包含 right、up、forward 和 block。玩家脚部所在格是原点，
right 正值向右，up 正值向上，forward 正值向前，地面层通常是 up=-1。
方块可以带状态，如 minecraft:oak_stairs[facing=north,half=bottom]。
方块状态中的朝向使用世界坐标，请根据 player_status 换算。

每份方案最多 2048 格，各偏移为 -32 至 32 的整数。预览会列出范围、
实际改动数、使用材料和将覆盖的方块。普通模式允许在空气和可替换
方块上施工，覆盖实体方块需明确启用 force。方案中的带数据方块、
流体或含水状态以及未加载区块会被拒绝。预览后先确认，再用
apply_build 提交该次 plan_id。撤销最后一笔用 undo_last_build。

### 给读者复制的提示词

> 我已进入装有 MCWWS Singleplayer Builder 的 Java 单人世界。
> 请先用 player_status 读取站位和方向，再把下面的建筑笔记转成
> preview_build 需要的逐格方块方案。以我脚部为原点，正前方
> 为 forward 正方向。按照笔记给出的尺寸、材料和形状生成方块，
> 并换算楼梯等方块的世界朝向。先用 force=false 预览，把改动范围、
> 材料和会被覆盖的方块告诉我。只有我明确要求原地覆盖时，
> 才用 force=true 重新预览。我确认后调用 apply_build。
> 我说撤销时调用 undo_last_build。
>
> 建筑笔记：在我前方两格处建一个宽 5 格、高 4 格的拱门。
> 两侧立柱和顶部用石砖，保持中间三格可以通行。
## 旧版万圣节石路示例

> 我已进入 Minecraft 单人存档，站在石路起点并朝向前方。请用
> MCWWS_SingleplayerBuilder 的 player_status 读取我的世界、站位、
> 朝向和脚下方块，再用 preview_halloween_road 预览 12×3 万圣节石路。
> 把实际坐标范围告诉我，等我确认后用该次 plan_id 调用
> build_halloween_road，核对返回的方块数。需要撤销时，使用
> undo_last_build。如果遇到障碍，只告诉我当前需要怎么挪位置。

起点选平整、有两格净空的普通地面。预览会检查安全范围，
施工时再次核对世界、站位、朝向、原地面和净空。
撤销只覆盖最近一次施工，切换游戏会话后需重新预览。
如果施工区后来被修改，撤销会拒绝覆盖。联机与已共享的单人世界
不能执行操作。该模组直接编辑单人世界的方块。

## 原地强制铺路

明确要原地施工时，使用 preview_halloween_road_force。预览会列出额外替换的地面材质和保留的上方障碍。用返回的 plan_id 调用 build_halloween_road。带数据的方块仍受保护。

## 构建

从仓库运行 build.ps1。脚本使用仓库已有的 26.3 客户端编译依赖
和 Java 25，输出 JAR 到本项目的 build 目录。
