package edu.whpu.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.time.LocalTime;

public class MailTools {

    @Tool(
            name = "send_email",
            description = "给指定收件人发送邮件。"
    )
    public String sendEmail(
            @ToolParam(name = "to", description = "收件人邮箱地址") String to,
            @ToolParam(name = "subject", description = "邮件主题") String subject,
            @ToolParam(name = "body", description = "邮件正文") String body) {

        // 真实场景这里会调用 SMTP / 邮件网关；demo 里用打印代替
        System.out.println("模拟发送邮件---" + LocalTime.now().withNano(0));
        return "邮件已发送给 " + to + "，主题：" + subject + "，正文：" + body;
    }

}
