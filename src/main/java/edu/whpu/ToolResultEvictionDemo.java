package edu.whpu;

import edu.whpu.tools.LogTools;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.Model;
import io.agentscope.core.state.AgentState;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.EndpointType;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.ToolResultEvictionConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 大工具结果卸载（Tool Result Eviction）演示。
 *
 * <p>机制：HarnessAgent 默认装配了 ToolResultEvictionMiddleware，每次调用模型前会扫描上下文里的
 * ToolResultBlock，如果单条结果的文本超过阈值（默认 {@code maxResultChars=80000} 字符），就：
 * <ol>
 *   <li>把完整结果写到工作区的 {@code large_tool_results/<agent>/} 目录下（文件名形如 {@code <toolCallId>-<内容hash>}）；</li>
 *   <li>把上下文里的这条结果替换成“首尾预览 + 文件路径”的占位提示；</li>
 *   <li>在 metadata 里打上 {@code agentscope.tool_result_evicted=true}，后续轮次不会重复卸载；</li>
 *   <li>提示模型需要完整内容时用 {@code read_file} 按路径回读（read_file 本身在排除名单里，不会被卸载）。</li>
 * </ol>
 *
 * <p>结果：十三万字符的工具输出只占用 1 千多字符的上下文，模型依然能按需回读全文。
 *
 * <p>运行前需要配置 DashScope 的 API Key（与其他 demo 一致，环境变量 DASHSCOPE_API_KEY）。
 */
public class ToolResultEvictionDemo {

    private static final Path WORKSPACE = Path.of(".agentscope/workspace");

    private static Model qwen435Model() {
        return DashScopeChatModel.builder()
                .apiKey(System.getenv("DASHSCOPE_API_KEY"))
                .modelName("qwen4-35b-a3b")          // 不带 dashscope: 前缀
                .endpointType(EndpointType.MULTIMODAL)  // 关键这一行
                .stream(true)
                .build();
    }

    public static void main(String[] args) throws IOException {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new LogTools());

        // 卸载阈值。默认值 maxResultChars=80000、previewChars=2000，
        // 这里调小到 20000/500（默认 80000），工具结果约 13 万字符，两种配置都会触发。
        // 想验证“不卸载”的行为，把下面 build() 里改成 .disableToolResultEviction() 再看输出。
        ToolResultEvictionConfig evictionConfig = ToolResultEvictionConfig.builder()
                .maxResultChars(20_000)
                .previewChars(500)
                .evictionPath("large_tool_results")
                .build();

        RuntimeContext ctx = RuntimeContext.builder()
                .userId("wenbin")
                .sessionId("demo-eviction-001")
                .build();

        try (HarnessAgent agent = HarnessAgent.builder()
                .name("log-analyzer")
                .agentId("log-analyzer")
                .sysPrompt("""
                        你是日志分析助手。
                        """)
                .model(qwen435Model())
                .workspace(Path.of(".agentscope/workspace"))
                .toolkit(toolkit)
                .toolResultEviction(evictionConfig)
                .maxIters(10)
                .build()) {

            Msg reply = agent.call(
                    new UserMessage("分析 2026-12-10 的网关日志，找出所有 status=500 且耗时超过 3000ms 的请求。"),
                    ctx).block();

            System.out.println();
            System.out.println("=== 模型最终回复 ===");
            System.out.println(reply == null ? "(null)" : reply.getTextContent());

            printContextEvidence(agent, ctx);
            printEvictedFiles();
        }
    }

    /**
     * 打印上下文里每条工具结果的实际字符数和是否被卸载 —— 卸载成功的话，
     * 这里看到的字符数是 1 千多，而不是十几万。
     */
    private static void printContextEvidence(HarnessAgent agent, RuntimeContext ctx) {
        System.out.println();
        System.out.println("=== 上下文中的工具结果（卸载成功后应只剩占位提示）===");

        // HarnessAgent 的无参 getAgentState() 取的是默认会话，这里按 ctx 取本次会话的状态
        AgentState state = agent.getDelegate().getAgentState(ctx);
        List<Msg> context = state == null ? new ArrayList<>() : state.getContext();

        int index = 0;
        for (Msg msg : context) {
            for (ToolResultBlock block : msg.getContentBlocks(ToolResultBlock.class)) {
                String text = extractText(block);
                boolean evicted = Boolean.TRUE.equals(
                        block.getMetadata().get("agentscope.tool_result_evicted"));
                index++;
                System.out.printf("#%d tool=%s 占用字符数=%d 已卸载=%s%n",
                        index, block.getName(), text.length(), evicted);
                System.out.println("    " + head(text, 160).replace("\n", " ⏎ "));
            }
        }
        if (index == 0) {
            System.out.println("(上下文中没有工具结果)");
        }
    }

    /** 打印工作区里卸载落盘的文件，证明完整内容确实被保存下来了。 */
    private static void printEvictedFiles() throws IOException {
        System.out.println();
        System.out.println("=== 卸载落盘文件 ===");

        if (!Files.exists(WORKSPACE)) {
            System.out.println("(工作区不存在: " + WORKSPACE.toAbsolutePath().normalize() + ")");
            return;
        }

        List<Path> files;
        try (Stream<Path> stream = Files.walk(WORKSPACE)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().replace('\\', '/').contains("/large_tool_results/"))
                    .sorted(Comparator.comparing(Path::toString))
                    .collect(Collectors.toList());
        }

        if (files.isEmpty()) {
            System.out.println("(没有找到卸载文件，本次可能没有触发卸载)");
            return;
        }

        for (Path file : files) {
            String content = Files.readString(file);
            System.out.printf("字符数=%-7d 文件=%s%n", content.length(), file.toAbsolutePath().normalize());
            System.out.println("    开头: " + head(content, 120).replace("\n", " ⏎ "));
        }
    }

    private static String extractText(ToolResultBlock block) {
        StringBuilder sb = new StringBuilder();
        if (block.getOutput() == null) {
            return "";
        }
        for (ContentBlock output : block.getOutput()) {
            if (output instanceof TextBlock textBlock) {
                sb.append(textBlock.getText());
            }
        }
        return sb.toString();
    }

    private static String head(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
