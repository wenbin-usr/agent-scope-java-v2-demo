package edu.whpu;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;

import java.nio.file.Path;

/**
 * Hello world!
 *
 */
public class App {
    // 应用启动时配置一次，之后只调用 build()。

    public static void main(String[] args) {
        try {
            CompactionConfig compactionConfig = CompactionConfig.builder()
                    .truncateArgs(CompactionConfig.TruncateArgsConfig.builder().build()).build();
            HarnessAgent agent = HarnessAgent.builder()
                    .name("note-taker")
                    .agentId("note-taker")
                    .sysPrompt("你是一个帮助用户做笔记的助手。")
                    .model("dashscope:qwen3.7-plus")
                    .workspace(Path.of(".agentscope/workspace"))
                    .compaction(compactionConfig)
                    .build();

            RuntimeContext ctx = RuntimeContext.builder()
                    .userId("alice").sessionId("demo-session1").build();
            Msg msg = agent.call(new UserMessage("介绍下Apollo配置中心的实现原理，输出到md文件中"), ctx).block();
            System.out.println(msg.getTextContent());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        // 下一次请求使用新实例；相同会话身份从持久日志恢复上下文。
//        try (HarnessAgent agent = AGENT_BUILDER.build()) {
//            RuntimeContext ctx = RuntimeContext.builder()
//                    .userId("alice").sessionId("demo-session").build();
//            Msg reply = agent.call(new UserMessage("帮我做一个关于Higress的技术分享"), ctx).block();
//            System.out.println(reply.getTextContent());
//        }
    }
}
