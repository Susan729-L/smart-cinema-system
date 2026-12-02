-- 演示数据：一笔已支付订单 + 一张未核销票券 + 一个检票员账号。
-- 账号密码为 CinemaDemo123! 的 BCrypt(12) 哈希（已校验 matches=true）。
-- 直接写在这里而不只依赖 CheckinUserSeeder 的 CommandLineRunner，避免 runner 时序/条件
-- 导致演示账号缺失、登录 500。Seeder 仍保留：若账号已存在会安全跳过。
INSERT INTO cinema_user(id, username, password_hash, role_code, enabled)
VALUES (1, 'checker01', '$2a$12$HDXoFf.MJ8rczKpBV2MrXeMlp1ZBj87M2JKJL0peWQEkscayPbsda', 'CHECKER', TRUE);

INSERT INTO orders(id, order_no, user_id, showtime_id, status) VALUES (1, 'ORD-DEMO-0001', 1, 9, 'PAID');

INSERT INTO ticket(id, ticket_code, order_id, order_no, showtime_id, showtime_seat_id, seat_label, price, checked_in)
VALUES (1, 'TKT-DEMO-0001', 1, 'ORD-DEMO-0001', 9, 101, 'A-01', 45.00, 0);
