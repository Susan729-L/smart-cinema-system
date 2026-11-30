package cn.jjq.cinema.schedule.service;

import cn.jjq.cinema.schedule.api.ApiException;
import cn.jjq.cinema.schedule.api.Models;
import cn.jjq.cinema.schedule.integration.OrderIntegrationPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class ScheduleService {
    private final JdbcTemplate jdbc;
    private final OrderIntegrationPort orderPort;
    @org.springframework.beans.factory.annotation.Autowired private BusinessRules rules;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<ShowtimeLifecycleService> lifecycle;
    @org.springframework.beans.factory.annotation.Value("${cinema.orders.allow-mock:false}") private boolean allowMock;

    public ScheduleService(JdbcTemplate jdbc, OrderIntegrationPort orderPort) {
        this.jdbc = jdbc;
        this.orderPort = orderPort;
    }

    private static final RowMapper<Models.Movie> MOVIE = (r, n) -> new Models.Movie(
            r.getLong("id"), r.getString("title"), r.getInt("duration"), r.getString("genre"),
            r.getString("description"), r.getString("poster_url"), r.getString("status"),
            r.getTimestamp("created_at").toLocalDateTime());
    private static final RowMapper<Models.Hall> HALL = (r, n) -> new Models.Hall(
            r.getLong("id"), r.getLong("cinema_id"), r.getString("name"),
            r.getInt("rows_count"), r.getInt("seats_per_row"));
    private static final RowMapper<Models.Showtime> SHOWTIME = (r, n) -> new Models.Showtime(
            r.getLong("id"), r.getLong("movie_id"), r.getLong("cinema_id"), r.getLong("hall_id"),
            r.getTimestamp("start_time").toLocalDateTime(), r.getTimestamp("end_time").toLocalDateTime(),
            r.getBigDecimal("price"), r.getString("status"), r.getTimestamp("created_at").toLocalDateTime(),
            r.getString("sale_status"),r.getLong("version"),r.getString("initialization_mode"),r.getLong("initialized_version"),
            r.getTimestamp("sale_cutoff").toLocalDateTime(),r.getString("operation_id"));

    private long insert(String sql, Object... args) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[] {"id"});
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    public List<Models.Movie> movies() {
        return jdbc.query("SELECT * FROM movie ORDER BY id", MOVIE);
    }

    public List<Models.Movie> publicMovies() {
        return jdbc.query("SELECT * FROM movie WHERE status='ACTIVE' ORDER BY id", MOVIE);
    }

    public Models.Movie publicMovie(long id) {
        Models.Movie value = movie(id);
        if (!"ACTIVE".equals(value.status())) throw new ApiException(HttpStatus.NOT_FOUND, "电影暂不展示");
        return value;
    }

    public List<Models.Showtime> publicShowtimes(Long movieId, Long cinemaId, Long hallId) {
        String sql = "SELECT s.* FROM showtime s JOIN movie m ON m.id=s.movie_id WHERE m.status='ACTIVE' AND s.status='SCHEDULED' AND s.sale_status='OPEN' AND s.initialized_version=s.version AND s.initialization_mode IN ("+(allowMock?"'FORMAL','MOCK'":"'FORMAL'")+") AND s.sale_cutoff>?";
        List<Object> args = new ArrayList<>();
        args.add(Timestamp.valueOf(rules.now()));
        if (movieId != null) { sql += " AND s.movie_id=?"; args.add(movieId); }
        if (cinemaId != null) { sql += " AND s.cinema_id=?"; args.add(cinemaId); }
        if (hallId != null) { sql += " AND s.hall_id=?"; args.add(hallId); }
        return jdbc.query(sql + " ORDER BY s.start_time,s.id", SHOWTIME, args.toArray());
    }

    public Models.Showtime publicShowtime(long id) {
        Models.Showtime value = showtime(id);
        if (!"SCHEDULED".equals(value.status()) || !"OPEN".equals(value.saleStatus()) || value.initializedVersion()!=value.version() || !("FORMAL".equals(value.initializationMode())||(allowMock&&"MOCK".equals(value.initializationMode()))) || !value.saleCutoff().isAfter(rules.now()))
            throw new ApiException(HttpStatus.NOT_FOUND, "场次暂不可售");
        publicMovie(value.movieId());
        return value;
    }

    public Models.Movie movie(long id) {
        return jdbc.query("SELECT * FROM movie WHERE id=?", MOVIE, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "电影不存在"));
    }

    Models.Movie lockMovie(long id) {
        return jdbc.query("SELECT * FROM movie WHERE id=? FOR UPDATE", MOVIE, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "电影不存在"));
    }

    Models.Hall lockHall(long id) {
        return jdbc.query("SELECT * FROM hall WHERE id=? FOR UPDATE",HALL,id).stream().findFirst()
                .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"影厅不存在"));
    }

    @Transactional
    public Models.Movie createMovie(Models.MovieInput input) {
        if(input.duration()<1||input.duration()>rules.duration)throw new ApiException(HttpStatus.BAD_REQUEST,"片长超出配置上限");
        long id = insert("INSERT INTO movie(title,duration,genre,description,poster_url,status) VALUES (?,?,?,?,?,'ACTIVE')",
                input.title(), input.duration(), input.genre(), input.description(), input.posterUrl());
        return movie(id);
    }

    @Transactional
    public Models.Movie updateMovie(long id, Models.MovieInput input) {
        if(input.duration()<1||input.duration()>rules.duration)throw new ApiException(HttpStatus.BAD_REQUEST,"片长超出配置上限");
        Models.Movie existing = lockMovie(id);
        if (existing.duration() != input.duration()
                && jdbc.queryForObject("SELECT COUNT(*) FROM showtime WHERE movie_id=? AND status IN ('SCHEDULED','CANCELLING')", Integer.class, id) > 0)
            throw new ApiException(HttpStatus.CONFLICT, "电影已有有效场次，不能修改片长");
        jdbc.update("UPDATE movie SET title=?,duration=?,genre=?,description=?,poster_url=? WHERE id=?",
                input.title(), input.duration(), input.genre(), input.description(), input.posterUrl(), id);
        return movie(id);
    }

    public Models.Movie unlistMovie(long id) {return lifecycle.getObject().unlist(id,lifecycle.getObject().newId());}
    public Models.Movie unlistMovie(long id,String operation) {return lifecycle.getObject().unlist(id,operation);}

    public List<Models.Cinema> cinemas() {
        return jdbc.query("SELECT * FROM cinema ORDER BY id", (r, n) ->
                new Models.Cinema(r.getLong("id"), r.getString("name"), r.getString("address")));
    }

    public List<Models.Hall> halls(Long cinemaId) {
        return cinemaId == null ? jdbc.query("SELECT * FROM hall ORDER BY id", HALL)
                : jdbc.query("SELECT * FROM hall WHERE cinema_id=? ORDER BY id", HALL, cinemaId);
    }

    public Models.Hall hall(long id) {
        return jdbc.query("SELECT * FROM hall WHERE id=?", HALL, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "影厅不存在"));
    }

    @Transactional
    public Models.Hall createHall(long cinemaId, Models.HallInput input) {
        rules.hall(input);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM cinema WHERE id=?", Integer.class, cinemaId) == 0)
            throw new ApiException(HttpStatus.NOT_FOUND, "影院不存在");
        long id = insert("INSERT INTO hall(cinema_id,name,rows_count,seats_per_row) VALUES (?,?,?,?)",
                cinemaId, input.name(), input.rowsCount(), input.seatsPerRow());
        populateSeats(id,input.rowsCount(),input.seatsPerRow());
        return hall(id);
    }

    @Transactional
    public Models.Hall updateHall(long id, Models.HallInput input) {
        rules.hall(input);
        if (jdbc.query("SELECT * FROM hall WHERE id=? FOR UPDATE", HALL, id).isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND, "影厅不存在");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM showtime WHERE hall_id=?", Integer.class, id) > 0)
            throw new ApiException(HttpStatus.CONFLICT, "影厅已有场次记录，不能修改物理布局");
        jdbc.update("UPDATE seat SET enabled=FALSE WHERE hall_id=?",id);
        jdbc.update("UPDATE hall SET name=?, rows_count=?, seats_per_row=? WHERE id=?",
                input.name(), input.rowsCount(), input.seatsPerRow(), id);
        populateSeats(id,input.rowsCount(),input.seatsPerRow());
        return hall(id);
    }

    private void populateSeats(long hallId,int rows,int columns){
        for(int row=1;row<=rows;row++)for(int seat=1;seat<=columns;seat++)
            jdbc.update("INSERT INTO seat(hall_id,row_no,seat_no,enabled) VALUES(?,?,?,TRUE) ON DUPLICATE KEY UPDATE enabled=TRUE",hallId,row,seat);
    }
    public List<Models.Seat> seats(long hallId) {
        hall(hallId);
        return jdbc.query("SELECT id,row_no,seat_no FROM seat WHERE hall_id=? AND enabled=TRUE ORDER BY row_no,seat_no",(r,n)->{
            String code=r.getInt("row_no")+"-"+r.getInt("seat_no");
            return new Models.Seat(r.getLong("id"),code,code,r.getInt("row_no"),r.getInt("seat_no"));
        },hallId);
    }

    public Models.Showtime showtime(long id) {
        return jdbc.query("SELECT * FROM showtime WHERE id=?", SHOWTIME, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "场次不存在"));
    }

    public List<Models.Showtime> showtimes(Long movieId, Long cinemaId, Long hallId) {
        StringBuilder sql = new StringBuilder("SELECT * FROM showtime WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (movieId != null) { sql.append(" AND movie_id=?"); args.add(movieId); }
        if (cinemaId != null) { sql.append(" AND cinema_id=?"); args.add(cinemaId); }
        if (hallId != null) { sql.append(" AND hall_id=?"); args.add(hallId); }
        sql.append(" ORDER BY start_time,id");
        return jdbc.query(sql.toString(), SHOWTIME, args.toArray());
    }

    private LocalDateTime validateAndLock(Models.ShowtimeInput input, long excludeId) {
        Models.Movie movie = lockMovie(input.movieId());
        if (!"ACTIVE".equals(movie.status()))
            throw new ApiException(HttpStatus.CONFLICT, "电影已下架");
        if (input.startTime() == null || input.price() == null || input.price().compareTo(BigDecimal.ZERO) < 0)
            throw new ApiException(HttpStatus.BAD_REQUEST, "场次时间或票价不合法");
        // Every writer locks the same hall row before the overlap query. This serializes inserts per hall.
        List<Models.Hall> locked = jdbc.query("SELECT * FROM hall WHERE id=? FOR UPDATE", HALL, input.hallId());
        if (locked.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "影厅不存在");
        LocalDateTime end = input.startTime().plusMinutes(movie.duration());
        int overlap = jdbc.queryForObject("SELECT COUNT(*) FROM showtime WHERE hall_id=? AND status IN ('SCHEDULED','CANCELLING') AND id<>? AND start_time<? AND end_time>?",
                Integer.class, input.hallId(), excludeId, Timestamp.valueOf(end.plusMinutes(rules.clearance)), Timestamp.valueOf(input.startTime().minusMinutes(rules.clearance)));
        if (overlap > 0) throw new ApiException(HttpStatus.CONFLICT, "同一影厅的场次时间重叠");
        return end;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Models.Showtime createShowtime(Models.ShowtimeInput input) {
        if (input.startTime() == null || !input.startTime().isAfter(rules.now()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "新建场次必须在未来");
        LocalDateTime end = validateAndLock(input, -1);
        long cinemaId = hall(input.hallId()).cinemaId();
        long id = insert("INSERT INTO showtime(movie_id,cinema_id,hall_id,start_time,end_time,price,status,sale_cutoff) VALUES (?,?,?,?,?,?,'SCHEDULED',?)",
                input.movieId(), cinemaId, input.hallId(), Timestamp.valueOf(input.startTime()), Timestamp.valueOf(end), input.price(),Timestamp.valueOf(input.startTime().minusMinutes(rules.stopSale)));
        return showtime(id);
    }

    public Models.Showtime updateShowtime(long id,Models.ShowtimeInput input){return lifecycle.getObject().update(id,input,lifecycle.getObject().newId(),null);}
    public Models.Showtime updateShowtime(long id,Models.ShowtimeInput input,String op,Long version){return lifecycle.getObject().update(id,input,op,version);}
    void applyUpdateUnderLock(long id,Models.ShowtimeInput input){
        if(input.startTime()==null||!input.startTime().isAfter(rules.now()))throw new ApiException(HttpStatus.CONFLICT,"修改后的场次必须在未来");
        LocalDateTime end=validateAndLock(input,id);
        jdbc.update("UPDATE showtime SET movie_id=?,cinema_id=?,hall_id=?,start_time=?,end_time=?,price=?,sale_cutoff=? WHERE id=?",
            input.movieId(),hall(input.hallId()).cinemaId(),input.hallId(),input.startTime(),end,input.price(),input.startTime().minusMinutes(rules.stopSale),id);
    }
    public Models.Showtime cancelShowtime(long id){return lifecycle.getObject().cancel(id,lifecycle.getObject().newId(),null);}
    public Models.Showtime cancelShowtime(long id,String operation,Long version){return lifecycle.getObject().cancel(id,operation,version);}

    public List<Models.SeatStatus> seatsForShowtime(long id) {
        publicShowtime(id);
        return orderPort.seatsForShowtime(id);
    }
}
