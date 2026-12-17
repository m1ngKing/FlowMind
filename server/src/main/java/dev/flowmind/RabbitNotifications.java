package dev.flowmind;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
@ConditionalOnProperty(name="flowmind.rabbit.enabled",havingValue="true")
class RabbitNotifications implements NotificationOutbox.Publisher {
    private final RabbitTemplate rabbit;
    private final NotificationDelivery delivery;
    private final String queue;

    RabbitNotifications(RabbitTemplate rabbit,NotificationDelivery delivery,
                        @Value("${flowmind.rabbit.queue}") String queue) {
        this.rabbit=rabbit;
        this.delivery=delivery;
        this.queue=queue;
    }

    @Bean Declarables ticketQueues() {
        String dead=queue+".dead";
        return new Declarables(QueueBuilder.durable(dead).build(),
            QueueBuilder.durable(queue).deadLetterExchange("").deadLetterRoutingKey(dead).build());
    }

    public void send(String id) throws Exception {
        var ack=new CorrelationData();
        var message=MessageBuilder.withBody(id.getBytes(java.nio.charset.StandardCharsets.US_ASCII))
            .setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN)
            .setDeliveryMode(MessageDeliveryMode.PERSISTENT).setMessageId(id).build();
        rabbit.send("",queue,message,ack);
        if(!ack.getFuture().get(5,TimeUnit.SECONDS).isAck() || ack.getReturned()!=null)
            throw new IllegalStateException("Notification not routed");
    }

    @RabbitListener(queues="${flowmind.rabbit.queue}")
    public void handle(Message message) {
        byte[] body=message.getBody();
        if(body.length!=36) throw new IllegalArgumentException("Invalid notification");
        String id=new String(body,java.nio.charset.StandardCharsets.US_ASCII);
        if(!id.equals(UUID.fromString(id).toString()) || !id.equals(message.getMessageProperties().getMessageId()))
            throw new IllegalArgumentException("Invalid notification ID");
        delivery.deliver(id);
    }
}
