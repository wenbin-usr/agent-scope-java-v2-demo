package edu.whpu;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Human-in-the-Loop（人工确认）最小示例。
 *
 * <p>演示 AgentScope 2.x 的 HITL 不是"回调里阻塞等人点按钮"，而是：
 *
 * <ol>
 *   <li>模型返回 {@code tool_use}，权限检查得出 {@code ASK}，工具<b>不执行</b>；
 *   <li>本次 call 结束，{@code AgentState} 里留下一个"有 tool_use、没有 tool_result"的 pending；
 *   <li>调用方拿到 {@link RequireUserConfirmEvent}，去问人；
 *   <li>人做出决定后，把 {@link ConfirmResult} 塞进下一条 {@link UserMessage} 的 metadata
 *       （key 是 {@link Msg#METADATA_CONFIRM_RESULTS}），用<b>同一个 userId + sessionId</b> 再 call 一次；
 *   <li>{@code ReActAgent} 识别出这是确认结果，匹配 pending 的 tool_call_id，然后 resume 续跑。
 * </ol>
 *
 * <p>运行（在 IDEA 里直接跑 main 也可以）：
 *
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=edu.whpu.HitlDemo
 *
 * # 非交互、自动做决定，方便 CI / 录屏：
 * mvn -q compile exec:java -Dexec.mainClass=edu.whpu.HitlDemo -Dhitl.decision=approve
 * mvn -q compile exec:java -Dexec.mainClass=edu.whpu.HitlDemo -Dhitl.decision=reject
 *
 * # 额外跑一遍"不带确认结果"的反例：
 * mvn -q compile exec:java -Dexec.mainClass=edu.whpu.HitlDemo -Dhitl.decision=approve -Dhitl.demoError=true
 * </pre>
 *
 * <p>关键前提：必须让 {@code send_email} 命中一条 <b>ASK 规则</b>。
 * 实测 2.0.4 里 {@code PermissionMode.DEFAULT} 并不会"看到非只读工具就自动问"，
 * 注解工具的默认 {@code checkPermissions} 是放行的；ASK 来自
 * {@link PermissionContextState} 里注册的 ask rule（命中后 {@code PermissionEngine}
 * 直接返回 ASK，工具不会执行）。
 */
public class HitlDemo {

    private static final Path WORKSPACE = Path.of(".agentscope/workspace");

    /** 百炼文本模型；密钥从环境变量 DASHSCOPE_API_KEY 读取。 */
    private static final String MODEL = "dashscope:qwen3.7-plus";

    /** 命令行覆盖决策：ask（默认，交互）/ approve / reject。 */
    private static final String DECISION_PROP = "hitl.decision";

    /** 固定的一句用户请求，保证模型一定会去调 send_email。 */
    private static final String REQUEST =
            "帮我给 alice@example.com 发一封邮件，主题是“周会纪要”，正文写“本周进度见附件”。";

    public static void main(String[] args) throws Exception {
        String userId = "demo-user";
        RuntimeContext ctx = RuntimeContext.builder()
                .userId("demo-user")
                .sessionId("hitl-demo-" + System.currentTimeMillis())
                .build();

        try (HarnessAgent agent = newBuilder().build()) {
            // ------------------------------------------------------------------
            // 1. 第一次 call：模型想发邮件 → 权限 ASK → 挂起
            // ------------------------------------------------------------------
            System.out.println("=== 第 1 轮：用户请求 ===");
            System.out.println("用户: " + REQUEST);
            System.out.println();

            List<AgentEvent> events = callAndCollect(agent, new UserMessage(REQUEST), ctx);
            printEventTrace(events);

            RequireUserConfirmEvent confirmEvent = events.stream()
                    .filter(RequireUserConfirmEvent.class::isInstance)
                    .map(RequireUserConfirmEvent.class::cast)
                    .findFirst()
                    .orElse(null);

            if (confirmEvent == null) {
                // 模型没调用工具（比如直接回答了），把最终文本打出来就结束
                System.out.println("=== 没有产生待确认的工具调用，本轮正常结束 ===");
                System.out.println(lastResultText(events));
                return;
            }

            List<ToolUseBlock> pendingCalls = confirmEvent.getToolCalls();
            System.out.println("=== 已挂起，等待人工确认 ===");
            System.out.println("replyId = " + confirmEvent.getReplyId());
            for (ToolUseBlock call : pendingCalls) {
                System.out.println("  tool_call_id = " + call.getId());
                System.out.println("  tool_name    = " + call.getName());
                System.out.println("  input        = " + call.getInput());
            }
            System.out.println("（此刻工具还没有执行，AgentState 里只有 tool_use、没有 tool_result）");
            System.out.println();

            // ------------------------------------------------------------------
            // 2. 问人：批准还是拒绝
            // ------------------------------------------------------------------
            Decision decision = askHuman(pendingCalls);

            // ------------------------------------------------------------------
            // 3. 第二次 call：把确认结果放进 metadata，恢复执行
            // ------------------------------------------------------------------
            List<ConfirmResult> confirmResults = pendingCalls.stream()
                    .map(call -> new ConfirmResult(
                            decision.approved(),
                            call,
                            List.of(),                 // 可选：顺手写入 allow/deny 规则
                            decision.reason()))
                    .toList();

            UserMessage confirmMsg = UserMessage.builder()
                    .textContent(decision.approved() ? "批准执行" : "拒绝执行")
                    // 关键：HITL 的"答案"不是普通文本，而是这个 metadata
                    .metadata(Map.<String, Object>of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))
                    .build();

            System.out.println();
            System.out.println("=== 第 2 轮：提交确认结果并恢复 ===");
            System.out.println("decision=" + (decision.approved() ? "APPROVE" : "REJECT")
                    + ", reason=" + decision.reason());
            System.out.println();

            try {
                Msg reply = agent.call(confirmMsg, ctx).block();
                System.out.println("=== Agent 最终回复 ===");
                System.out.println(reply == null ? "(null)" : reply.getTextContent());
            } catch (IllegalStateException e) {
                // 典型错误：pending 存在，但这次输入不被识别为匹配的确认结果
                System.out.println("!!! 恢复失败: " + e.getMessage());
                System.out.println("提示：确认结果的 tool_call_id 必须和 pending 的 tool_use 完全一致。");
            }
        }

        // 可选反例：不带确认结果直接继续对话，会命中 "paused for human-in-the-loop"
        if (Boolean.getBoolean("hitl.demoError")) {
            demoMismatchedConfirm();
        }
    }

    /** 构建 agent 的公共配置；需要多个独立会话时各建一个，互不影响。 */
    private static HarnessAgent.Builder newBuilder() {
        // ------------------------------------------------------------------
        // 0. 准备一个"有副作用"的工具，并注册到 Toolkit
        // ------------------------------------------------------------------
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new MailTools());

        // 显式声明"send_email 需要人工确认"。
        // ruleContent 为空串表示匹配该工具的所有调用；也可以写 glob，比如 "*.example.com"。
        PermissionContextState permissions = PermissionContextState.builder()
                .mode(PermissionMode.DEFAULT)
                .addAskRule("send_email", new PermissionRule(
                        "send_email",
                        "",
                        PermissionBehavior.ASK,
                        "hitl-demo"))
                .build();

        return HarnessAgent.builder()
                .name("mail-assistant")
                .agentId("mail-assistant")
                .sysPrompt("""
                        你是一个邮件助手。
                        用户要求发邮件时，直接调用 send_email 工具，不要在回复里反问"是否确认"，
                        确认环节由系统的人工确认机制负责。
                        工具返回后，用一句话说明结果。
                        """)
                .model(MODEL)
                .workspace(WORKSPACE)
                .toolkit(toolkit)
                .permissionContext(permissions)
                // 这个 demo 只关心 HITL，把无关的内置工具关掉，减少噪声
                .disableFilesystemTools()
                .disableShellTool()
                .disableWebTools()
                .maxIters(6);
    }

    /**
     * 反例：挂起之后，用户直接发一句普通消息（不带确认结果）会怎样。
     *
     * <p>{@code ReActAgent} 看到 context 里有 pending tool_use，会把这次输入当成确认结果来校验；
     * 匹配不上就抛 {@code IllegalStateException: paused for human-in-the-loop confirmation ...}。
     */
    private static void demoMismatchedConfirm() {
        System.out.println();
        System.out.println("########## 反例：挂起后不提交确认结果 ##########");
        RuntimeContext ctx = RuntimeContext.builder()
                .userId("demo-user")
                .sessionId("hitl-error-" + System.currentTimeMillis())
                .build();

        try (HarnessAgent agent = newBuilder().build()) {
            List<AgentEvent> events = callAndCollect(agent, new UserMessage(REQUEST), ctx);
            boolean suspended = events.stream().anyMatch(RequireUserConfirmEvent.class::isInstance);
            if (!suspended) {
                System.out.println("这轮没有挂起，跳过反例。");
                return;
            }

            try {
                agent.call(new UserMessage("先不发了，帮我看下今天天气"), ctx).block();
                System.out.println("（意外）没有抛异常");
            } catch (IllegalStateException e) {
                System.out.println("抛出 IllegalStateException:");
                System.out.println("  " + e.getMessage());
                System.out.println();
                System.out.println("原因：pending 还在，但这条消息不是匹配的确认结果。");
                System.out.println("正解：带上 metadata[" + Msg.METADATA_CONFIRM_RESULTS + "]，或换 sessionId / 清状态。");
            }
        }
    }

    /**
     * 用 streamEvents 跑一轮，把事件收集成 List。
     *
     * <p>用流式而不是 {@code call()}，是因为 {@link RequireUserConfirmEvent} 走的是 AgentEvent 通道；
     * {@code call()} 只返回最终的 Msg，看不到"要求确认"这个中间事件。
     */
    private static List<AgentEvent> callAndCollect(HarnessAgent agent, Msg msg, RuntimeContext ctx) {
        List<AgentEvent> events = agent.streamEvents(msg, ctx).collectList().block();
        return events == null ? List.of() : events;
    }

    /** 打印事件流水，方便观察"挂起"发生在哪一步。 */
    private static void printEventTrace(List<AgentEvent> events) {
        System.out.println("=== 事件流水 ===");
        for (AgentEvent event : events) {
            String type = event.getType().getValue();
            String extra = "";
            if (event instanceof RequireUserConfirmEvent require) {
                extra = "  <- 人工确认请求，pending=" + require.getToolCalls().stream()
                        .map(ToolUseBlock::getName)
                        .collect(Collectors.joining(","));
            } else if (event instanceof AgentResultEvent result) {
                extra = "  <- 最终结果";
            }
            System.out.println("  " + type + extra);
        }
        System.out.println();
    }

    private static String lastResultText(List<AgentEvent> events) {
        List<AgentResultEvent> results = new ArrayList<>();
        for (AgentEvent event : events) {
            if (event instanceof AgentResultEvent result) {
                results.add(result);
            }
        }
        if (results.isEmpty()) {
            return "(没有拿到结果事件)";
        }
        return results.get(results.size() - 1).getResult().getTextContent();
    }

    /** 控制台询问；也可以用 -Dhitl.decision=approve/reject 免交互。 */
    private static Decision askHuman(List<ToolUseBlock> pendingCalls) throws Exception {
        String preset = System.getProperty(DECISION_PROP, "ask").trim().toLowerCase();
        if ("approve".equals(preset) || "reject".equals(preset)) {
            return new Decision("approve".equals(preset), preset + "（来自 -D" + DECISION_PROP + "）");
        }

        String tools = pendingCalls.stream()
                .map(ToolUseBlock::getName)
                .collect(Collectors.joining(", "));
        System.out.println("=== 需要你确认 ===");
        System.out.println("Agent 想执行: " + tools);
        System.out.print("批准执行？[y/N] ");

        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = reader.readLine();
        boolean approved = line != null && (line.trim().equalsIgnoreCase("y")
                || line.trim().equalsIgnoreCase("yes")
                || line.trim().equals("是"));
        return new Decision(approved, approved ? "用户在控制台批准" : "用户在控制台拒绝");
    }

    private record Decision(boolean approved, String reason) {
    }

    /**
     * 会真实产生副作用的工具：发邮件。
     *
     * <p>{@code readOnly = false} 是对模型和权限层的语义标注（"这个操作会改外部状态"），
     * 但它本身不会自动触发 ASK——真正触发的是上面注册的 ask rule。
     */
    public static class MailTools {

        @Tool(
                name = "send_email",
                description = "给指定收件人发送邮件。这是不可撤销的外部副作用，调用前需要人工确认。",
                readOnly = false)
        public String sendEmail(
                @ToolParam(name = "to", required = true, description = "收件人邮箱地址") String to,
                @ToolParam(name = "subject", required = true, description = "邮件主题") String subject,
                @ToolParam(name = "body", required = true, description = "邮件正文") String body) {

            // 真实场景这里会调用 SMTP / 邮件网关；demo 里用打印代替
            System.out.println();
            System.out.println("  ┌──────────────────────────────────────────────");
            System.out.println("  │ [真实副作用] 邮件已发送 @" + LocalTime.now().withNano(0));
            System.out.println("  │ to      = " + to);
            System.out.println("  │ subject = " + subject);
            System.out.println("  │ body    = " + body);
            System.out.println("  └──────────────────────────────────────────────");
            System.out.println();

            return "邮件已发送给 " + to + "，主题：" + subject;
        }
    }
}
