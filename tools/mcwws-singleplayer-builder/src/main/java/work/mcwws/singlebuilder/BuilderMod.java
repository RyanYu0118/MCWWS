package work.mcwws.singlebuilder;

import com.google.gson.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class BuilderMod implements ClientModInitializer {
    private static final int PORT = 8766;
    private static final int MAX_BLOCKS = 2048;
    private static final int MAX_OFFSET = 32;
    private static final int MAX_REQUEST_BYTES = 256 * 1024;
    private static final Gson JSON = new Gson();
    private static final Set<String> PROTOCOLS = Set.of("2025-03-26", "2025-06-18", "2025-11-25");
    private static final Set<String> GROUND = Set.of("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:rooted_dirt", "minecraft:stone", "minecraft:gravel", "minecraft:cobblestone");
    private static HttpServer http;
    private static ExecutorService httpExecutor;
    private Plan pending;
    private Plan lastBuild;

    private record Change(BlockPos pos, BlockState before, BlockState after) {}
    private record Plan(String id, ServerLevel level, UUID player, BlockPos anchor, Direction facing, boolean checkRoadClearance,
                        List<Change> changes) {}

    @Override
    public void onInitializeClient() {
        try {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 8);
            http.createContext("/mcp", this::handle);
            httpExecutor = Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().daemon().name("MCWWS-SingleplayerBuilder-HTTP").factory());
            http.setExecutor(httpExecutor);
            http.start();
            System.out.println("[MCWWS_SingleplayerBuilder] http://127.0.0.1:8766/mcp");
        } catch (IOException e) {
            System.err.println("[MCWWS_SingleplayerBuilder] Unable to bind localhost: " + e.getMessage());
        } catch (RuntimeException e) {
            stopHttp();
            throw e;
        }
    }

    public static void stopHttp() {
        if (http == null) return;

        try {
            http.stop(0);
        } finally {
            http = null;
            if (httpExecutor != null) {
                httpExecutor.shutdownNow();
                httpExecutor = null;
            }
        }
        System.out.println("[MCWWS_SingleplayerBuilder] HTTP server stopped");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getRequestHeaders();
            String host = headers.getFirst("Host");
            if (!("127.0.0.1:8766".equals(host) || "localhost:8766".equalsIgnoreCase(host))
                    || headers.containsKey("Origin")) {
                send(exchange, 403, null);
                return;
            }
            if (!"/mcp".equals(exchange.getRequestURI().getPath())) {
                send(exchange, 404, null);
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                send(exchange, 405, null);
                return;
            }
            String protocol = headers.getFirst("MCP-Protocol-Version");
            String contentType = Objects.toString(headers.getFirst("Content-Type"), "");
            if ((protocol != null && !PROTOCOLS.contains(protocol))
                    || !contentType.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) {
                send(exchange, 400, null);
                return;
            }
            byte[] bytes = exchange.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length > MAX_REQUEST_BYTES) {
                send(exchange, 413, null);
                return;
            }
            JsonObject request;
            String method;
            try {
                request = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                if (!"2.0".equals(request.get("jsonrpc").getAsString())) throw new IllegalArgumentException();
                method = request.get("method").getAsString();
            } catch (RuntimeException e) {
                send(exchange, 400, null);
                return;
            }
            if (!request.has("id")) {
                send(exchange, 202, null);
                return;
            }

            var response = new JsonObject();
            response.addProperty("jsonrpc", "2.0");
            response.add("id", request.get("id"));
            try {
                var params = request.has("params") ? request.getAsJsonObject("params") : new JsonObject();
                Object result = switch (method) {
                    case "initialize" -> initialize(params);
                    case "ping" -> Map.of();
                    case "tools/list" -> Map.of("tools", tools());
                    case "tools/call" -> call(params);
                    default -> null;
                };
                if (result == null) response.add("error", JSON.toJsonTree(Map.of("code", -32601, "message", "Method not found")));
                else response.add("result", JSON.toJsonTree(result));
            } catch (RuntimeException e) {
                response.add("error", JSON.toJsonTree(Map.of("code", -32602, "message", "Invalid parameters")));
            }
            send(exchange, 200, JSON.toJson(response));
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        if (body == null) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static Map<String, Object> initialize(JsonObject params) {
        String requested = params.get("protocolVersion").getAsString();
        return Map.of("protocolVersion", PROTOCOLS.contains(requested) ? requested : "2025-11-25",
                "capabilities", Map.of("tools", Map.of()),
                "serverInfo", Map.of("name", "mcwws-singleplayer-builder", "version", "0.2.0"));
    }

    private static List<Map<String, Object>> tools() {
        var offset = Map.of("type", "integer", "minimum", -MAX_OFFSET, "maximum", MAX_OFFSET);
        var cell = Map.of("type", "object", "required", List.of("right", "up", "forward", "block"),
                "additionalProperties", false, "properties", Map.of(
                        "right", offset, "up", offset, "forward", offset,
                        "block", Map.of("type", "string", "maxLength", 160,
                                "description", "例如 minecraft:oak_stairs[facing=north,half=bottom]。方块状态的方向使用世界方向。")));
        return List.of(
                tool("player_status", "读取当前单人世界、站位、朝向和脚下方块。", Map.of()),
                tool("preview_build", "按提示词生成逐格方案。坐标以玩家脚部方块为原点，right 向右、up 向上、forward 向前。"
                        + "建造前把实际范围和覆盖材料报给玩家。仅在玩家明确要求原地覆盖时使用 force=true。",
                        Map.of("blocks", Map.of("type", "array", "minItems", 1, "maxItems", MAX_BLOCKS, "items", cell),
                                "force", Map.of("type", "boolean"))),
                tool("apply_build", "玩家确认预览后，使用返回的 plan_id 施工。", Map.of("plan_id", Map.of("type", "string"))),
                tool("preview_halloween_road", "预览玩家前方 12×3 的万圣节石路。报告坐标范围。", Map.of()),
                tool("preview_halloween_road_force", "玩家明确要求原地强制施工时使用。预览覆盖的地面和保留的上方障碍。", Map.of()),
                tool("build_halloween_road", "仅在玩家已确认预览后使用 plan_id 施工并核验。", Map.of("plan_id", Map.of("type", "string"))),
                tool("undo_last_build", "按玩家要求撤销本次世界会话的最后一次施工。", Map.of()));
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> properties) {
        return Map.of("name", name, "description", description, "inputSchema",
                Map.of("type", "object", "properties", properties, "required", properties.keySet(), "additionalProperties", false));
    }

    private Map<String, Object> call(JsonObject params) {
        String action = params.get("name").getAsString();
        var args = params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject();
        try {
            return toolReply(runOnServer(action, args), false);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalStateException problem) return toolReply(problem.getMessage(), true);
            System.err.println("[MCWWS_SingleplayerBuilder] " + e.getCause());
            return toolReply("建造调用失败，请查看游戏日志。", true);
        } catch (TimeoutException e) {
            return toolReply("游戏未及时响应。请返回游戏画面后重试。", true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return toolReply("建造调用已中断。", true);
        }
    }

    private static Map<String, Object> toolReply(Object result, boolean error) {
        return Map.of("isError", error, "content", List.of(Map.of("type", "text", "text", JSON.toJson(result))));
    }

    private Object runOnServer(String action, JsonObject args)
            throws ExecutionException, TimeoutException, InterruptedException {
        var result = new CompletableFuture<Object>();
        var claimed = new AtomicBoolean();
        var client = Minecraft.getInstance();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        client.execute(() -> {
            var server = client.getSingleplayerServer();
            if (server == null || client.player == null || server.isPublished()) {
                result.completeExceptionally(new IllegalStateException("请进入未共享的 Java 单人世界。"));
                return;
            }
            if (client.isPaused()) {
                result.completeExceptionally(new IllegalStateException("请退出暂停菜单并返回游戏画面。"));
                return;
            }
            UUID owner = client.player.getUUID();
            server.execute(() -> {
                if (System.nanoTime() >= deadline || !claimed.compareAndSet(false, true)) return;
                try {
                    result.complete(execute(server, owner, action, args));
                } catch (RuntimeException e) {
                    result.completeExceptionally(e);
                }
            });
        });
        try {
            return result.get(5, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            if (!claimed.compareAndSet(false, true)) return result.get();
            throw e;
        } catch (InterruptedException e) {
            claimed.compareAndSet(false, true);
            throw e;
        }
    }

    private Object execute(IntegratedServer server, UUID owner, String action, JsonObject args) {
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        require(player != null && !server.isPublished(), "单人世界已退出或已共享。");
        ServerLevel level = player.level();
        if (pending != null && pending.level().getServer() != server) pending = null;
        if (lastBuild != null && lastBuild.level().getServer() != server) lastBuild = null;
        BlockPos feet = player.blockPosition();
        Direction direction = player.getDirection();
        return switch (action) {
            case "player_status" -> Map.of("world", server.getWorldData().getLevelName(),
                    "dimension", level.dimension().identifier().toString(), "feet", xyz(feet),
                    "facing", direction.getName(), "ground", blockName(read(level, feet.below())));
            case "preview_halloween_road" -> preview(level, player, feet, direction, false);
            case "preview_halloween_road_force" -> preview(level, player, feet, direction, true);
            case "preview_build" -> previewCustom(level, player, feet, direction, args);
            case "build_halloween_road", "apply_build" -> build(level, player, feet, direction, args);
            case "undo_last_build" -> undo(level, player);
            default -> throw new IllegalStateException("未知的建造工具。");
        };
    }

    private Object preview(ServerLevel level, ServerPlayer player, BlockPos feet, Direction facing, boolean force) {
        pending = null;
        var changes = new ArrayList<Change>();
        var forcedGround = new LinkedHashMap<String, Integer>();
        var overhead = new ArrayList<List<Integer>>();
        BlockPos origin = feet.below().relative(facing);
        Direction right = facing.getClockWise();
        for (int length = 0; length < 12; length++) {
            for (int offset = -1; offset <= 1; offset++) {
                BlockPos pos = origin.relative(facing, length).relative(right, offset);
                BlockState before = read(level, pos);
                String material = blockName(before);
                require(!before.hasBlockEntity(), "目标含有容器或其他带数据方块 " + xyz(pos) + "，该范围不能覆盖。");
                if (!GROUND.contains(material)) {
                    require(force, "遇到 " + material + " " + xyz(pos) + "。如要原地覆盖，请使用强制预览。");
                    forcedGround.merge(material, 1, Integer::sum);
                }
                if (!hasClearance(level, pos)) {
                    require(force, "道路上方有障碍 " + xyz(pos) + "，如要保留障碍并原地施工，请使用强制预览。");
                    overhead.add(xyz(pos));
                }
                changes.add(new Change(pos, before, roadBlock(length, offset, pos).defaultBlockState()));
            }
        }
        pending = new Plan(UUID.randomUUID().toString(), level, player.getUUID(), feet, facing, !force, List.copyOf(changes));
        BlockPos cornerA = origin.relative(right, -1);
        BlockPos cornerB = origin.relative(facing, 11).relative(right);
        return Map.of("plan_id", pending.id(), "blocks", changes.size(), "force", force, "extra_ground_replacements", forcedGround, "overhead_obstructions_left_in_place", overhead, "dimension", level.dimension().identifier().toString(),
                "min", xyz(new BlockPos(Math.min(cornerA.getX(), cornerB.getX()), origin.getY(), Math.min(cornerA.getZ(), cornerB.getZ()))),
                "max", xyz(new BlockPos(Math.max(cornerA.getX(), cornerB.getX()), origin.getY(), Math.max(cornerA.getZ(), cornerB.getZ()))));
    }

    private Object previewCustom(ServerLevel level, ServerPlayer player, BlockPos feet, Direction facing, JsonObject args) {
        pending = null;
        JsonElement mode = args.get("force");
        require(mode != null && mode.isJsonPrimitive() && mode.getAsJsonPrimitive().isBoolean(), "force 必须是真或假。");
        boolean force = mode.getAsBoolean();
        JsonElement input = args.get("blocks");
        require(input != null && input.isJsonArray(), "blocks 必须是逐格方块数组。");
        JsonArray blocks = input.getAsJsonArray();
        require(!blocks.isEmpty() && blocks.size() <= MAX_BLOCKS, "每次预览需要 1 至 " + MAX_BLOCKS + " 格。");
        var seen = new HashSet<BlockPos>();
        var changes = new ArrayList<Change>();
        var materials = new TreeMap<String, Integer>();
        var replacements = new TreeMap<String, Integer>();
        for (JsonElement entry : blocks) {
            require(entry.isJsonObject(), "每个方块必须是含 right、up、forward、block 的对象。");
            JsonObject cell = entry.getAsJsonObject();
            BlockPos pos = relativePosition(feet, facing, offset(cell, "right"), offset(cell, "up"), offset(cell, "forward"));
            require(seen.add(pos), "方案中有重复坐标 " + xyz(pos));
            BlockState before = read(level, pos);
            BlockState after = parseBlock(cell.get("block"));
            if (before.equals(after)) continue;
            require(!before.hasBlockEntity() && !after.hasBlockEntity(), "这版仅施工普通方块，不能处理带数据的方块 " + xyz(pos));
            require(before.getFluidState().isEmpty() && after.getFluidState().isEmpty(), "这版仅施工干燥方块 " + xyz(pos));
            require(force || before.isAir() || (before.canBeReplaced() && !after.isAir()),
                    "目标已有 " + blockName(before) + " " + xyz(pos) + "。要原地覆盖，请明确开启强制模式后重新预览。");
            require(after.isAir() || (!pos.equals(feet) && !pos.equals(feet.above())), "方案会占用玩家站立空间，请移开后再预览。");
            changes.add(new Change(pos, before, after));
            materials.merge(BlockStateParser.serialize(after), 1, Integer::sum);
            if (!before.isAir()) replacements.merge(BlockStateParser.serialize(before), 1, Integer::sum);
        }
        require(!changes.isEmpty(), "目标位置已经符合方案，无需施工。");
        BlockPos min = changes.getFirst().pos();
        BlockPos max = min;
        for (Change change : changes) {
            BlockPos p = change.pos();
            min = new BlockPos(Math.min(min.getX(), p.getX()), Math.min(min.getY(), p.getY()), Math.min(min.getZ(), p.getZ()));
            max = new BlockPos(Math.max(max.getX(), p.getX()), Math.max(max.getY(), p.getY()), Math.max(max.getZ(), p.getZ()));
        }
        pending = new Plan(UUID.randomUUID().toString(), level, player.getUUID(), feet, facing, false, List.copyOf(changes));
        return Map.of("plan_id", pending.id(), "blocks", changes.size(), "force", force, "min", xyz(min), "max", xyz(max),
                "dimension", level.dimension().identifier().toString(), "materials", materials, "replacements", replacements);
    }

    private static BlockPos relativePosition(BlockPos feet, Direction facing, int right, int up, int forward) {
        return feet.relative(facing, forward).relative(facing.getClockWise(), right).above(up);
    }

    private static int offset(JsonObject cell, String name) {
        JsonElement value = cell.get(name);
        require(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), name + " 必须为整数。");
        try {
            int result = value.getAsBigDecimal().intValueExact();
            require(result >= -MAX_OFFSET && result <= MAX_OFFSET, name + " 超出允许的相对坐标范围。");
            return result;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalStateException(name + " 必须为有效整数。");
        }
    }

    private static BlockState parseBlock(JsonElement value) {
        require(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(), "block 必须为方块 ID 或方块状态。");
        String name = value.getAsString();
        require(!name.isBlank() && name.length() <= 160 && !name.contains("{"), "请输入方块 ID 或状态，方块 NBT 暂不支持。");
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException("方块 ID 或状态无效：" + name);
        }
    }

    private Object build(ServerLevel level, ServerPlayer player, BlockPos feet, Direction direction, JsonObject args) {
        Plan plan = pending;
        require(plan != null && plan.id().equals(args.get("plan_id").getAsString())
                && sameWorld(plan, level, player) && plan.anchor().equals(feet) && plan.facing() == direction,
                "预览失效。请保持站位和方向，重新预览。");
        for (Change change : plan.changes()) {
            require(read(level, change.pos()).equals(change.before()), "目标方块在预览后发生变化，请重新预览。");
            if (plan.checkRoadClearance()) require(hasClearance(level, change.pos()), "道路上方出现障碍，请重新预览。");
        }
        write(level, plan.changes(), false);
        pending = null;
        lastBuild = plan;
        return Map.of("verified_blocks", plan.changes().size(), "undo_available", true);
    }

    private Object undo(ServerLevel level, ServerPlayer player) {
        Plan plan = lastBuild;
        require(plan != null && sameWorld(plan, level, player), "当前世界没有可撤销的施工记录。");
        for (Change change : plan.changes()) {
            require(read(level, change.pos()).equals(change.after()), "施工区域后来被修改，已保留现有方块。");
        }
        write(level, plan.changes(), true);
        lastBuild = null;
        pending = null;
        return Map.of("restored_blocks", plan.changes().size());
    }

    private static void write(ServerLevel level, List<Change> changes, boolean undo) {
        var attempted = new ArrayList<Change>();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE
                | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SUPPRESS_DROPS;
        try {
            for (Change change : changes) {
                attempted.add(change);
                level.setBlock(change.pos(), undo ? change.before() : change.after(), flags);
            }
            for (Change change : changes) {
                require(read(level, change.pos()).equals(undo ? change.before() : change.after()), "写入核验失败。");
            }
        } catch (RuntimeException error) {
            for (Change change : attempted.reversed()) {
                level.setBlock(change.pos(), undo ? change.after() : change.before(), flags);
            }
            throw error;
        }
    }

    private static boolean sameWorld(Plan plan, ServerLevel level, ServerPlayer player) {
        return plan.level() == level && plan.player().equals(player.getUUID());
    }

    private static BlockState read(ServerLevel level, BlockPos pos) {
        require(level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos) && level.hasChunkAt(pos),
                "这格在未加载区块或世界边界外 " + xyz(pos));
        return level.getBlockState(pos);
    }

    private static boolean hasClearance(ServerLevel level, BlockPos pos) {
        return read(level, pos.above()).isAir() && read(level, pos.above(2)).isAir();
    }

    private static Block roadBlock(int length, int offset, BlockPos pos) {
        int roll = new Random(pos.asLong()).nextInt(100);
        if (offset != 0 && (length == 2 || length == 8) && roll < 70) {
            return roll < 52 ? Blocks.COARSE_DIRT : Blocks.ROOTED_DIRT;
        }
        return roll < 60 ? Blocks.POLISHED_DEEPSLATE : roll < 82 ? Blocks.CRACKED_DEEPSLATE_BRICKS : Blocks.DEEPSLATE_BRICKS;
    }

    private static String blockName(BlockState state) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.toString();
    }

    private static List<Integer> xyz(BlockPos pos) {
        return List.of(pos.getX(), pos.getY(), pos.getZ());
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }
}
