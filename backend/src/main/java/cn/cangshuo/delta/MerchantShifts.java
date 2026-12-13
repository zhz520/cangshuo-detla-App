package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

import java.time.LocalDateTime;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/merchant-api/v1")
class MerchantShifts {
    private final Session s;
    private final Db db;
    private final Writes writes;
    MerchantShifts(Session s,Db db,Writes writes){this.s=s;this.db=db;this.writes=writes;}
    record Shift(@NotNull LocalDateTime start,@NotNull LocalDateTime end){}

    @GetMapping("/shifts") @Access(value=MERCHANT,permission="rbac.manage")
    Api<?> upcoming(){
        return ok(db.list("""
            SELECT x.staff_id staffId,st.staff_name name,x.start_at+INTERVAL 8 HOUR startAt,
                x.end_at+INTERVAL 8 HOUR endAt,x.state
            FROM merchant_shift x JOIN club_staff st USING(club_id,staff_id)
            WHERE x.club_id=? AND st.staff_status='ACTIVE' AND x.state IN ('PLANNED','STARTED')
            ORDER BY x.start_at LIMIT 100
            """,s.club()));
    }
    @PostMapping("/staff/{id}/shifts") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> plan(@PathVariable long id,@RequestBody @Valid Shift body){
        return writes.run(List.of(id,body),()->{
            var start=body.start().minusHours(8).withNano(0);
            var end=body.end().minusHours(8).withNano(0);
            var now=db.jdbcTime();
            require(start.isAfter(now) && end.isAfter(start) && !end.isAfter(start.plusDays(1)) && end.isBefore(now.plusYears(1)),40000);
            db.one("SELECT 1 FROM club_staff WHERE club_id=? AND staff_id=? AND staff_status='ACTIVE' FOR UPDATE",s.club(),id);
            require(db.find("""
                SELECT 1 FROM merchant_shift WHERE club_id=? AND staff_id=? AND state IN ('PLANNED','STARTED')
                  AND start_at<? AND end_at>? LIMIT 1 FOR UPDATE
                """,s.club(),id,end,start)==null,40907);
            db.update("INSERT INTO merchant_shift(club_id,staff_id,start_at,end_at) VALUES(?,?,?,?)",s.club(),id,start,end);
            return body;
        });
    }
    @PostMapping("/staff/{id}/cancel-shift") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> cancel(@PathVariable long id,@RequestBody @Valid Shift body){
        return writes.run(List.of(id,body),()->{
            require(db.update("""
                UPDATE merchant_shift SET state='CANCELLED' WHERE club_id=? AND staff_id=? AND start_at=? AND end_at=?
                AND state='PLANNED' AND start_at>UTC_TIMESTAMP(3)
                """,s.club(),id,body.start().minusHours(8),body.end().minusHours(8))==1,40907);
            return body;
        });
    }
    // A manual duty change lasts until the next boundary. Never replay missed ON events.
    @Transactional
    public int applyDue(long clubId){
        int n=db.update("""
            UPDATE merchant_shift x JOIN club_staff st USING(club_id,staff_id)
            SET st.work_duty_status=IF(x.state='STARTED','OFF_DUTY',st.work_duty_status),x.state='FINISHED'
            WHERE x.club_id=? AND x.end_at<=UTC_TIMESTAMP(3) AND x.state IN ('STARTED','PLANNED')
            """,clubId);
        return n+db.update("""
            UPDATE merchant_shift x JOIN club_staff st USING(club_id,staff_id) JOIN club_tenant t USING(club_id)
            SET st.work_duty_status='ON_DUTY',x.state='STARTED'
            WHERE x.club_id=? AND x.start_at<=UTC_TIMESTAMP(3) AND x.end_at>UTC_TIMESTAMP(3)
            AND x.state='PLANNED' AND st.staff_status='ACTIVE' AND t.club_status='ACTIVE'
            """,clubId);
    }
}
