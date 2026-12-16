# 1.2 第一个接口 GET /api/health

先单独检查 Java 服务，方便联调时区分后端启动问题和下游服务故障。

## 从请求到响应

1. [FlowMind.java](../../server/src/main/java/dev/flowmind/FlowMind.java) 启动 Spring Boot。`@SpringBootApplication` 默认扫描启动类所在的 `dev.flowmind` 包及其子包。
2. Spring 在 `controller` 子包中发现带有 `@RestController` 的 [HealthController](../../server/src/main/java/dev/flowmind/controller/HealthController.java)，注册其中的请求处理方法。
3. 浏览器发送 `GET /api/health` 时，Spring MVC 根据 `@GetMapping` 找到 `health()`。
4. 方法返回一个 Java 记录对象 `HealthResponse`。Spring MVC 使用 Jackson 将它序列化为 JSON，字段名来自 `service` 和 `status`。

## 动手调试

在 `health()` 的返回语句上打断点，用 IDEA 的 Debug 启动 `FlowMind.main()`。打开 [健康检查地址](http://localhost:18180/api/health)，观察程序停在哪一行，然后按 F9 恢复执行，查看浏览器收到的响应。

[接口测试](../../server/src/test/java/dev/flowmind/controller/HealthControllerTest.java) 使用 MockMvc 模拟 HTTP 请求，验证返回状态码、JSON 类型和完整字段。测试不占用 18180 端口。
