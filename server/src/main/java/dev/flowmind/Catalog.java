package dev.flowmind;

import java.util.List;
import java.util.Map;
import static dev.flowmind.Domain.*;

final class Catalog {
    private static App app(String id, String name, String kind, String description, String icon,
                           String color, String type, String config) {
        var nodes = List.of(new Node("task", type, config, List.of(), 65, 85));
        return new App(id, name, kind, description, icon, color, false, nodes, 0, 0, 0);
    }

    static final App CHAT = app("chat","AI 对话","智能体","连续提问、整理思路或起草内容","Bot","blue",
            "generate","你是 FlowMind 助手，请用用户的语言简洁、准确地回答问题。不确定时说明原因。");

    static final List<App> TEMPLATES = List.of(
        app("support","智能客服助手","智能体","结合企业知识库，自动解答客户咨询","Headset","green","support",""),
        CHAT,
        app("copy","多平台文案生成","工作流","根据商品资料生成两种渠道的文案草稿","Feather","purple","format",
            "社交动态\n今天的推荐：{{input}}。想了解更多，欢迎留言。\n\n商品详情页\n商品亮点：{{input}}。请在下单前核对规格。"),
        app("sales","销售数据分析","工作流","汇总销售数字，计算总额、均值与极值","ChartColumnIncreasing","blue","stats",""),
        app("report","自动周报生成","工作流","把本周工作整理为可复制的周报","FileText","orange","format",
            "本周工作进展\n{{input}}\n\n需协调事项：待补充\n下周计划：待补充"),
        app("mail","邮件分类助手","智能体","接入 Gmail，区分紧急来信与疑似垃圾邮件","Mail","blue","classify","紧急 故障 投诉 退款"),
        app("translate","多语言翻译","智能体","使用已配置的大模型翻译文本","Languages","purple","generate",
            "把以下内容翻译成英文，只输出译文。"),
        new App("triage","客服咨询分流","工作流","并行整理咨询内容和判断优先级，再汇合为处理建议","Workflow","blue",false,
            List.of(new Node("priority","condition","紧急 投诉 故障",List.of(),20,100),
                new Node("summary","format","咨询内容：{{input}}",List.of(),270,0),
                new Node("urgent","format","优先处理 · 请值班同事尽快核实",List.of("priority"),270,100,Map.of("priority",true)),
                new Node("normal","format","常规处理 · 按接收顺序跟进",List.of("priority"),270,200,Map.of("priority",false)),
                new Node("result","merge","",List.of("summary","urgent","normal"),530,100)),0,0,0)
    );

    static final List<Doc> DOCS = List.of(
        new Doc("returns","退货政策 §1","退货 退款 退换","签收后 7 天内，商品及配件完好且未影响二次销售，可在订单详情中申请退货。"),
        new Doc("shipping","物流说明 §2","发货 物流 快递","现货商品通常在付款后 48 小时内发出，预售商品以商品页标注的时间为准。"),
        new Doc("invoice","发票指南 §3","发票 开票","订单完成后，请在订单详情中选择「申请开票」，填写抬头和接收邮箱。")
    );
}
