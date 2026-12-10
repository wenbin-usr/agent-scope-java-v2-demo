package edu.whpu.tools;

import edu.whpu.ToolResultEvictionDemo;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.time.LocalTime;
import java.util.Map;

/**
 * 模拟“大结果”工具：一次返回 1200 行网关访问日志（十三万字符左右）。
 * <p>
 * 用途：配合 {@link ToolResultEvictionDemo} 触发 AgentScope 的大工具结果卸载
 * （ToolResultEvictionMiddleware）。真实场景里通常是读大文件、grep 大仓库、
 * 查询报表、跑 SQL 等返回超长文本的工具。
 */
public class LogTools {

    /** 日志总行数，1200 行约 13 万字符（每行约 110 字符） */
    private static final int TOTAL_LINES = 1200;

    /** 埋在日志里的目标记录（status=500 且 cost>3000ms），行号 -> 日志内容 */
    private static final Map<Integer, String> TARGET_LINES = Map.of(
            137, "2026-12-10T02:14:37.421Z ERROR POST /api/order/submit       status=500 cost=4120ms traceId=tr-9f3a2c",
            512, "2026-12-10T05:41:08.115Z ERROR POST /api/order/submit       status=500 cost=3855ms traceId=tr-7b1d4e",
            1203, "2026-12-10T11:07:52.986Z ERROR POST /api/order/submit       status=500 cost=5210ms traceId=tr-2c8e6a",
            1877, "2026-12-10T14:22:19.744Z ERROR POST /api/order/submit       status=500 cost=3302ms traceId=tr-5f0b9d");

    private static final String[] PATHS = {
            "/api/user/profile", "/api/order/list", "/api/order/detail", "/api/cart/items",
            "/api/pay/prepay", "/api/gateway/ping", "/api/report/daily", "/api/search"
    };

    /** 服务名交替出现，让日志看起来像真的 */
    private static final String[] SERVICES = {"gateway", "order-service", "user-service", "pay-service"};

    @Tool(name = "analyze_logs",
            description = "获取指定日期网关的完整访问日志。返回逐行明细，内容非常大（通常十几万字符），"
                    + "不要在对话里直接复述全部内容。")
    public String analyzeLogs(@ToolParam(name = "date", description = "日志日期，格式 yyyy-MM-dd") String date) {
        StringBuilder sb = new StringBuilder(TOTAL_LINES * 96);
        for (int i = 1; i <= TOTAL_LINES; i++) {
            String target = TARGET_LINES.get(i);
            if (target != null) {
                sb.append(target).append('\n');
                continue;
            }
            sb.append(buildLine(date, i)).append('\n');
        }
        String result = sb.toString();
        System.out.printf("[analyze_logs] date=%s lines=%d chars=%d%n", date, TOTAL_LINES, result.length());
        return result;
    }

    private String buildLine(String date, int i) {
        LocalTime time = LocalTime.ofSecondOfDay((i * 43L) % 86400);
        String level = (i % 53 == 0) ? "WARN " : ((i % 7 == 0) ? "DEBUG" : "INFO ");
        String method = (i % 3 == 0) ? "POST" : "GET ";
        String path = PATHS[i % PATHS.length];
        String service = SERVICES[i % SERVICES.length];
        int status = (i % 97 == 0) ? 404 : 200;
        int cost = 6 + (i * 37) % 260;
        return String.format("%sT%s.%03dZ %s [%s] %s %-22s status=%d cost=%dms traceId=tr-%05d",
                date, time, i % 1000, level, service, method, path, status, cost, i);
    }
}
