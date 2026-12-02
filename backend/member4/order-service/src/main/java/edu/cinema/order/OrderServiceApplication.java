package edu.cinema.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 智慧影院订单服务（成员4）。
 *
 * <p>职责：订单创建/支付/取消/超时取消、座位占用（Redis Lua 原子占座）、
 * outbox 可靠事件发布、MySQL 主从读写路由。</p>
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
