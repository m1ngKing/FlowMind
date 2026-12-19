package dev.flowmind;

import java.util.List;
import org.junit.jupiter.api.Test;
import static dev.flowmind.Domain.*;
import static dev.flowmind.DocumentModels.*;
import static org.junit.jupiter.api.Assertions.*;

class DocumentModelsTest {
    private final List<Evidence> docs = List.of(new Evidence("a",1,1,1,12,"只接受申请。",0.72),
        new Evidence("b",2,1,1,20,"# 办理\n当天可申请。请提供订单编号。",0.66));

    @Test void exactSentenceOnly() {
        assertEquals(2,verify(new Raw("lora","请提供订单编号。",1),docs).citation());
        for (var text : List.of("订单编号。","当天可申请。请提供订单编号。","凭证三天到账。","")) {
            var result=verify(new Raw("lora",text,1),docs);
            assertEquals("unverified",result.status());
            assertNull(result.citation());
        }
    }

    @Test void distinguishesRefusal() {
        assertEquals("refused",verify(new Raw("qlora","依据不足。",1),docs).status());
        assertEquals("unverified",verify(new Raw("qlora","依据不足，可能明天。",1),docs).status());
    }

    @Test void emptyResultsSkipModel() {
        var models=new DocumentModels(null,"","http://localhost:18185");
        assertTrue(models.status().modes().isEmpty());
        var answer=models.answer("lora","问题",List.of());
        assertTrue(answer.evidence().isEmpty());
        assertTrue(answer.reply().contains("依据不足"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->models.answer("qlora","问题",docs));
    }
}
