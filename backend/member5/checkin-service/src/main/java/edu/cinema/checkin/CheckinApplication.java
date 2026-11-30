package edu.cinema.checkin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 成员5独立检票服务入口。不要在此引入 edu.cinema.security（成员2的主业务安全模块）。 */
@SpringBootApplication
public class CheckinApplication {

    public static void main(String[] args) {
        SpringApplication.run(CheckinApplication.class, args);
    }
}
