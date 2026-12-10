package edu.whpu;

import edu.whpu.tools.WeatherTools;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;

import java.nio.file.Path;

public class ToolDemo {
    public static void main(String[] args) {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new WeatherTools());

        RuntimeContext ctx = RuntimeContext.builder()
                .userId("wenbin").sessionId("demo-session11").build();

        HarnessAgent agent = HarnessAgent.builder()
                .name("weather-assistant")
                .agentId("weather-assistant")
                .sysPrompt("""
                        你是一个天气助手。
                        """)
                .model("dashscope:qwen3.7-plus")
                .workspace(Path.of(".agentscope/workspace"))
                .toolkit(toolkit)
                .maxIters(6)
                .build();
        Msg msg = agent.call(new UserMessage("查询今天深圳的天气"), ctx).block();
        System.out.println(msg.getTextContent());

    }


}
