SET NAMES utf8mb4;
CREATE DATABASE IF NOT EXISTS cinema_schedule CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE cinema_schedule;

CREATE TABLE IF NOT EXISTS movie (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  title VARCHAR(200) NOT NULL,
  duration INT NOT NULL,
  genre VARCHAR(100) NOT NULL,
  description TEXT,
  poster_url VARCHAR(500),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT ck_movie_bounds CHECK (duration BETWEEN 1 AND 600 AND CHAR_LENGTH(title) BETWEEN 1 AND 200 AND CHAR_LENGTH(genre) BETWEEN 1 AND 100 AND (description IS NULL OR CHAR_LENGTH(description)<=10000) AND status IN ('ACTIVE','INACTIVE'))
);

CREATE TABLE IF NOT EXISTS cinema (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(200) NOT NULL,
  address VARCHAR(500) NOT NULL
);

CREATE TABLE IF NOT EXISTS hall (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  cinema_id BIGINT NOT NULL,
  name VARCHAR(100) NOT NULL,
  rows_count INT NOT NULL,
  seats_per_row INT NOT NULL,
  CONSTRAINT fk_hall_cinema FOREIGN KEY (cinema_id) REFERENCES cinema(id),
  CONSTRAINT ck_hall_bounds CHECK (rows_count BETWEEN 1 AND 100 AND seats_per_row BETWEEN 1 AND 100 AND CHAR_LENGTH(name) BETWEEN 1 AND 100),
  CONSTRAINT uq_hall_name UNIQUE (cinema_id, name)
);

CREATE TABLE IF NOT EXISTS showtime (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  movie_id BIGINT NOT NULL,
  cinema_id BIGINT NOT NULL,
  hall_id BIGINT NOT NULL,
  start_time DATETIME(3) NOT NULL,
  end_time DATETIME(3) NOT NULL,
  price DECIMAL(10,2) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_showtime_movie FOREIGN KEY (movie_id) REFERENCES movie(id),
  CONSTRAINT fk_showtime_cinema FOREIGN KEY (cinema_id) REFERENCES cinema(id),
  CONSTRAINT fk_showtime_hall FOREIGN KEY (hall_id) REFERENCES hall(id),
  CONSTRAINT ck_showtime_bounds CHECK (price>=0 AND end_time>start_time AND status IN ('SCHEDULED','CANCELLED')),
  INDEX idx_showtime_hall_time (hall_id, status, start_time, end_time),
  INDEX idx_showtime_movie_time (movie_id, start_time)
);

INSERT INTO cinema (id, name, address) VALUES (1, '演示影院', '演示地址')
  ON DUPLICATE KEY UPDATE name = VALUES(name), address = VALUES(address);
INSERT INTO hall (id, cinema_id, name, rows_count, seats_per_row) VALUES
  (1, 1, '1号厅', 5, 8), (2, 1, '2号厅', 6, 10)
  ON DUPLICATE KEY UPDATE name = VALUES(name), rows_count = VALUES(rows_count), seats_per_row = VALUES(seats_per_row);
