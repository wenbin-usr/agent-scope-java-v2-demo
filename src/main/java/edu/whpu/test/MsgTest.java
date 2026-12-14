package edu.whpu.test;

import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.harness.agent.memory.compaction.TokenCounterUtil;

import java.util.List;

public class MsgTest {
    public static void main(String[] args) {
        Msg msg = Msg.builder()
                .role(MsgRole.USER)
                .content(TextBlock.builder().text("介绍下XXL-JOB的实现原理，输出到md文件中").build())
                .build();
        int i = TokenCounterUtil.calculateToken(List.of(msg));
        System.out.println(i);
    }
}
