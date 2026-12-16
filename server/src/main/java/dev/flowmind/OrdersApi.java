package dev.flowmind;

import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
class OrdersApi {
    private final Orders orders;
    OrdersApi(Orders orders) { this.orders=orders; }

    @GetMapping
    List<Orders.Order> list() { return orders.list(); }

    @PostMapping("/examples")
    List<Orders.Order> examples() { return orders.examples(); }

    @GetMapping("/{number}")
    Orders.Order find(@PathVariable String number) { return orders.find(number); }

    @GetMapping("/{number}/shipment")
    Orders.Shipment track(@PathVariable String number) { return orders.track(number); }
}
