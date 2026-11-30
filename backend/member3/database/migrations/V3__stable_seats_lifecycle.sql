-- Additive, restartable migration. Backup/preflight required; never removes business rows.
SET NAMES utf8mb4;
USE cinema_schedule;
DELIMITER $$
DROP PROCEDURE IF EXISTS migrate_cinema_v3$$
CREATE PROCEDURE migrate_cinema_v3()
BEGIN
  DECLARE acquired INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN DO RELEASE_LOCK('cinema_migrate_v3'); RESIGNAL; END;
  SELECT GET_LOCK('cinema_migrate_v3',30) INTO acquired;
  IF acquired<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='migration lock unavailable'; END IF;
  IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='hall' AND column_name='layout_policy_version') THEN
    ALTER TABLE hall ADD COLUMN layout_policy_version INT NOT NULL DEFAULT 3;
    UPDATE hall SET layout_policy_version=2 WHERE rows_count>50 OR seats_per_row>50 OR rows_count*seats_per_row>500;
  END IF;
  IF EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='hall' AND constraint_name='ck_hall_bounds') THEN
    ALTER TABLE hall DROP CHECK ck_hall_bounds;
  END IF;
  IF NOT EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='hall' AND constraint_name='ck_hall_v3') THEN
    ALTER TABLE hall ADD CONSTRAINT ck_hall_v3 CHECK (rows_count>=1 AND seats_per_row>=1 AND CHAR_LENGTH(name) BETWEEN 1 AND 100 AND ((layout_policy_version=3 AND rows_count<=50 AND seats_per_row<=50 AND rows_count*seats_per_row<=500) OR (layout_policy_version=2 AND rows_count<=100 AND seats_per_row<=100)));
  END IF;
  CREATE TABLE IF NOT EXISTS seat (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    hall_id BIGINT NOT NULL,
    row_no INT NOT NULL,
    seat_no INT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_seat_hall_v3 FOREIGN KEY(hall_id) REFERENCES hall(id),
    CONSTRAINT uq_seat_position_v3 UNIQUE(hall_id,row_no,seat_no),
    CONSTRAINT ck_seat_v3 CHECK(row_no BETWEEN 1 AND 100 AND seat_no BETWEEN 1 AND 100)
  );
  INSERT INTO seat(hall_id,row_no,seat_no)
  WITH RECURSIVE nums(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM nums WHERE n<100)
  SELECT h.id,r.n,c.n FROM hall h JOIN nums r ON r.n<=h.rows_count JOIN nums c ON c.n<=h.seats_per_row
  WHERE NOT EXISTS(SELECT 1 FROM seat s WHERE s.hall_id=h.id AND s.row_no=r.n AND s.seat_no=c.n);
  IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='showtime' AND column_name='sale_status') THEN
    ALTER TABLE showtime ADD sale_status VARCHAR(20) NOT NULL DEFAULT 'NOT_OPEN',
      ADD version BIGINT NOT NULL DEFAULT 0,
      ADD initialization_mode VARCHAR(20) NOT NULL DEFAULT 'NONE',
      ADD initialized_version BIGINT NOT NULL DEFAULT -1,
      ADD sale_cutoff DATETIME(3),
      ADD operation_id VARCHAR(64),
      ADD updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3);
    UPDATE showtime SET sale_cutoff=DATE_SUB(start_time,INTERVAL 5 MINUTE), sale_status=IF(status='CANCELLED','CLOSED','NOT_OPEN');
  END IF;
  IF EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='showtime' AND constraint_name='ck_showtime_bounds') THEN
    ALTER TABLE showtime DROP CHECK ck_showtime_bounds;
  END IF;
  IF NOT EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='showtime' AND constraint_name='ck_showtime_v3') THEN
    ALTER TABLE showtime ADD CONSTRAINT ck_showtime_v3 CHECK(price>=0 AND end_time>start_time AND version>=0 AND sale_status IN ('NOT_OPEN','OPEN','CLOSED') AND status IN ('SCHEDULED','CANCELLING','CANCELLED','FINISHED') AND initialization_mode IN ('NONE','MOCK','FORMAL'));
  END IF;
  CREATE TABLE IF NOT EXISTS business_operation (
    operation_id VARCHAR(64) PRIMARY KEY, kind VARCHAR(32) NOT NULL, target_id BIGINT NOT NULL,
    payload TEXT NOT NULL, status VARCHAR(20) NOT NULL, error VARCHAR(1000),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
  );
  CREATE TABLE IF NOT EXISTS operation_target (
    operation_id VARCHAR(64) NOT NULL, showtime_id BIGINT NOT NULL,
    PRIMARY KEY(operation_id,showtime_id),
    FOREIGN KEY(operation_id) REFERENCES business_operation(operation_id),
    FOREIGN KEY(showtime_id) REFERENCES showtime(id)
  );
  CREATE TABLE IF NOT EXISTS schema_migration(version VARCHAR(32) PRIMARY KEY,checksum CHAR(64) NOT NULL,applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3));
  DO RELEASE_LOCK('cinema_migrate_v3');
END$$
CALL migrate_cinema_v3()$$
DROP PROCEDURE migrate_cinema_v3$$
DELIMITER ;
