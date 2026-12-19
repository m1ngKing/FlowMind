package dev.flowmind;

import java.util.*;

record MailRules(String category, String reason) {
    private static final List<String> JUNK = List.of("刷单返利","点击领奖","中奖通知","高额返利","稳赚不赔","博彩",
        "免费领取大奖","加微信领红包","代开发票","领取奖金","一夜暴富","claim your prize","you won the lottery",
        "guaranteed profit","get rich quick","free bitcoin","click to claim");
    static MailRules classify(String text,String config) {
        String input=text.toLowerCase(Locale.ROOT);
        for(String word:JUNK) if(input.contains(word)) return new MailRules("疑似垃圾","风险词 · "+word);
        for(String word:Engine.keywords(config)) if(input.contains(word.toLowerCase(Locale.ROOT)))
            return new MailRules("高优先级","命中 · "+word);
        return new MailRules("普通","未命中优先或风险词");
    }
    String result() {
        return switch(category) {
            case "高优先级" -> "高优先级 · 建议优先处理";
            case "疑似垃圾" -> "疑似垃圾邮件 · 请核查发件人，不要点击可疑链接";
            default -> "普通优先级 · 按常规顺序处理";
        };
    }
}
