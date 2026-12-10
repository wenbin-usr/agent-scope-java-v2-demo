package edu.whpu.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.time.LocalTime;

public class WeatherTools {

    @Tool(name = "get_weather", description = "查询指定城市的天气")
    public String getWeather(@ToolParam(name = "city", description = "城市名称") String city) {
        System.out.println("模拟查询城市天气---" + LocalTime.now().withNano(0));
        return city + "今天：天晴 28摄氏度";
    }
}
