package dev.flowmind;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;

@Service
class Orders {
    record Order(String number,String product,BigDecimal total,String state) {}
    record Shipment(String number,String tracking,String progress) {}
    private final JdbcTemplate db;
    Orders(JdbcTemplate db) { this.db=db; }

    List<Order> list() {
        return db.query("""
            select order_no,product,total,state from service_orders
            where org_id=? and user_id=? order by total
            """,(r,i)->new Order(r.getString(1),r.getString(2),r.getBigDecimal(3),r.getString(4)),
            current().org(),current().id());
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"找不到可访问的订单，请核对本人订单号。");
    }

    Order find(String number) {
        return db.query("""
            select order_no,product,total,state from service_orders
            where org_id=? and user_id=? and order_no=?
            """,(r,i)->new Order(r.getString(1),r.getString(2),r.getBigDecimal(3),r.getString(4)),
            current().org(),current().id(),number).stream().findFirst().orElseThrow(Orders::missing);
    }

    Shipment track(String number) {
        return db.query("""
            select order_no,tracking,progress from service_orders
            where org_id=? and user_id=? and order_no=?
            """,(r,i)->new Shipment(r.getString(1),r.getString(2),r.getString(3)),
            current().org(),current().id(),number).stream().findFirst().orElseThrow(Orders::missing);
    }

    @Transactional
    public List<Order> examples() {
        var me=current();
        db.queryForObject("select id from accounts where org_id=? and id=? for update",String.class,me.org(),me.id());
        if(list().isEmpty()) {
            add("蓝鲸无线耳机",299,"运输中","包裹已离开杭州转运中心，正在前往上海。");
            add("青岚微单相机",3299,"已签收","包裹已送达，收件人已签收。");
        }
        return list();
    }

    private void add(String product,int price,String state,String progress) {
        String code=Domain.uuid().substring(0,8).toUpperCase(Locale.ROOT);
        db.update("insert into service_orders values(?,?,?,?,?,?,?,?)",
            current().org(),current().id(),"FM"+code,product,price,state,"DEMO"+code,progress);
    }
}
