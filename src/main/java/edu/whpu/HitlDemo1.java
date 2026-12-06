package edu.whpu;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.*;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;

import java.nio.file.Path;
import java.util.List;

public class HitlDemo1 {
    public static void main(String[] args) {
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

            askingTools.forEach(t -> System.out.println("Pending: " + t.getName() + " " + t.getInput()));

        }

    }
}
