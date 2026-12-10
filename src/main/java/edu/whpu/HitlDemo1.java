package edu.whpu;

import edu.whpu.tools.MailTools;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.message.*;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class HitlDemo1 {
    public static void main(String[] args) throws IOException {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new MailTools());

        PermissionContextState permissions = PermissionContextState.builder()
                .mode(PermissionMode.DEFAULT)
                .addAskRule("send_email", new PermissionRule(
                        "send_email",
                        "",
                        PermissionBehavior.ASK,
                        "hitl-demo"))
                .build();

        RuntimeContext ctx = RuntimeContext.builder()
                .userId("wenbin").sessionId("demo-session1").build();

        HarnessAgent agent = HarnessAgent.builder()
                .name("mail-assistant")
                .agentId("mail-assistant")
                .sysPrompt("""
                        你是一个邮件助手。
                        """)
                .model("dashscope:qwen3.7-plus")
                .workspace(Path.of(".agentscope/workspace"))
                .toolkit(toolkit)
                .permissionContext(permissions)
                // 这个 demo 只关心 HITL，把无关的内置工具关掉，减少噪声
                .disableFilesystemTools()
                .disableShellTool()
                .disableWebTools()
                .maxIters(6)
                .build();

        Msg result = agent.call(new UserMessage("帮我给 alice@example.com 发一封邮件，主题是“重点项目进度汇报”，正文写“项目进度见附件”。"), ctx).block();
        System.out.println(result.getTextContent());
        if (result != null && result.getGenerateReason() == GenerateReason.PERMISSION_ASKING) {
            // 从返回的 Msg 中提取待确认的 ToolUseBlock
            List<ToolUseBlock> askingTools =
                    result.getContent().stream()
                            .filter(b -> b instanceof ToolUseBlock)
                            .map(ToolUseBlock.class::cast)
                            .filter(t -> t.getState() == ToolCallState.ASKING)
                            .toList();

            String tools = askingTools.stream()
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
            String reason = "";
            if (approved) {
                reason = "批准执行";
            } else {
                reason = "不批准";
            }

            String finalReason = reason;
            List<ConfirmResult> confirmResults = askingTools.stream()
                    .map(call -> new ConfirmResult(
                            approved,
                            call,
                            List.of(),                 // 可选：顺手写入 allow/deny 规则
                            finalReason))
                    .toList();

            Map<String, Object> meta = new HashMap<>();
            meta.put(Msg.METADATA_CONFIRM_RESULTS, confirmResults);
            Msg resumeMsg =
                    Msg.builder()
                            .name("user")
                            .role(MsgRole.USER)
                            .textContent(approved ? "approved" : "denied")
                            .metadata(meta)
                            .build();

            Msg finalResult = agent.call(List.of(resumeMsg), ctx).block();
            System.out.println(finalResult.getTextContent());

        }

    }
}
