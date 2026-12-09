package edu.whpu;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.filesystem.spec.LocalFilesystemSpec;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import io.agentscope.harness.agent.workspace.LocalFsMode;

import java.nio.file.Path;

public class FileSystemDemo {
    public static void main(String[] args) {
        try {
            HarnessAgent agent = HarnessAgent.builder()
                    .name("agent-demo-001")
                    .agentId("agent-demo-001")
                    .sysPrompt("你是一个帮助用户做笔记的助手。")
                    .model("dashscope:qwen3.7-plus")
                    .workspace(Path.of(".agentscope/workspace"))
                    .filesystem(new LocalFilesystemSpec()
                            .mode(LocalFsMode.ROOTED)
                            .project(Path.of("./path/to/project"))
                            .projectWritable(true)
                            .addRoot(Path.of("./path/to/libs"))        // 只读白名单
                            .executeTimeoutSeconds(120))
                    .build();

            RuntimeContext ctx = RuntimeContext.builder()
                    .userId("wenbin-001").sessionId("demo-session-001").build();
            Msg msg = agent.call(new UserMessage("介绍下XXL-JOB的实现原理，输出到md文件中"), ctx).block();
            System.out.println(msg.getTextContent());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
