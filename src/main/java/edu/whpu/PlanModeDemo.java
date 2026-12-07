package edu.whpu;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;

import java.nio.file.Path;

public class PlanModeDemo {
    public static void main(String[] args) {
        HarnessAgent agent = HarnessAgent.builder()
                .name("planner")
                .model("dashscope:qwen3.7-plus")
                .workspace(Path.of(".agentscope/workspace"))
                .enablePlanMode()                          // 装 PlanMode 三件套
                .planFileDirectory("plans")                // 可选；默认 "plans"
                .build();

        RuntimeContext ctx = RuntimeContext.builder()
                .userId("wenbin").sessionId("session-1001").build();

        Msg msg = agent.call(new UserMessage("介绍下SkyWalking的架构和实现原理，输出到md文件中"), ctx).block();
        System.out.println(msg.getTextContent());
    }
}
