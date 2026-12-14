package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class BoosterShifts {
    private final Db db;
    private final ObjectMapper json;
    BoosterShifts(Db db,ObjectMapper json){this.db=db;this.json=json;}

    // Workweeks are Shanghai local time. A shift crossing midnight belongs to its start day.
    record Schedule(boolean enabled,@NotNull @Size(max=7) Set<@NotNull @Min(1) @Max(7) Integer> days,
        @NotNull @Pattern(regexp=PushController.TIME) String start,@NotNull @Pattern(regexp=PushController.TIME) String end) {}
    record Slot(boolean on,LocalDateTime nextUtc) {}
    static Slot slot(Schedule plan,LocalDateTime utc) {
        if(!plan.enabled())return new Slot(false,null);
        require(!plan.days().isEmpty() && !plan.start().equals(plan.end()),40000);
        var now=utc.plusHours(8);
        var start=LocalTime.parse(plan.start());
        var end=LocalTime.parse(plan.end());
        for(int offset=-1;offset<=7;offset++) {
            var day=now.toLocalDate().plusDays(offset);
            if(!plan.days().contains(day.getDayOfWeek().getValue()))continue;
            var from=day.atTime(start);
            var until=day.atTime(end).plusDays(end.isBefore(start)?1:0);
            if(now.isBefore(from))return new Slot(false,from.minusHours(8));
            if(now.isBefore(until))return new Slot(true,until.minusHours(8));
        }
        throw fail(40000);
    }
    Schedule schedule(long club,long player) {
        var row=db.one("SELECT auto_duty_schedule_json plan FROM club_player_profile WHERE club_id=? AND player_profile_id=?",club,player);
        if(row.get("plan")==null)return new Schedule(false,Set.of(),"09:00","18:00");
        try{return json.readValue(row.get("plan").toString(),Schedule.class);}
        catch(Exception e){throw fail(40907);}
    }
    Schedule save(long club,long player,Schedule plan) {
        db.one("SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",club,player);
        var slot=slot(plan,db.jdbcTime());
        String encoded;
        try{encoded=json.writeValueAsString(plan);}catch(Exception e){throw fail(40000);}
        db.update("""
            UPDATE club_player_profile SET auto_duty_schedule_json=?,next_duty_at=?,
             work_duty_status=IF(?, ?,work_duty_status) WHERE club_id=? AND player_profile_id=?
            """,encoded,slot.nextUtc(),plan.enabled(),slot.on()?"ON_DUTY":"OFF_DUTY",club,player);
        return plan;
    }
    @Transactional
    public int applyDue(long club) {
        var due=db.list("""
            SELECT player_profile_id FROM club_player_profile WHERE club_id=? AND next_duty_at<=UTC_TIMESTAMP(3)
             AND audit_status='APPROVED' ORDER BY next_duty_at LIMIT 100 FOR UPDATE SKIP LOCKED
            """,club);
        for(var row:due) {
            long player=num(row,"player_profile_id");
            save(club,player,schedule(club,player));
        }
        return due.size();
    }
    // Never let a stale ON_DUTY row leak a push, even while the scheduled worker is behind.
    // Debt blocks withdrawals and deposit refunds, not work. Settlement offsets only this club/profile.
    static final String QUALIFIED="""
        p.audit_status='APPROVED' AND p.work_duty_status='ON_DUTY'
        AND (p.next_duty_at IS NULL OR p.next_duty_at>UTC_TIMESTAMP(3))
        AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND t.club_status='ACTIVE'
        AND p.deposit_paid_cents>=IF(p.deposit_required_cents<0,t.default_deposit_cents,p.deposit_required_cents)
        AND NOT EXISTS(SELECT 1 FROM player_deposit d WHERE d.club_id=p.club_id
          AND d.player_profile_id=p.player_profile_id AND d.state IN ('WAIT_AUDIT','REFUNDING'))
        """;
    // Unlike an explicit foreground visit, a locked listener may not retain a previous tenant's workbench.
    private static final String LOCKED_SCOPE="""
        AND u.last_active_club_id=p.club_id
        AND NOT EXISTS(SELECT 1 FROM usr_delete_request dr WHERE dr.pending_user_id=p.user_id)
        AND ((t.is_official_demo=0 AND EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=p.club_id
                    AND b.user_id=p.user_id AND b.member_status='JOINED')) OR (t.is_official_demo=1
              AND NOT EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=p.club_id AND b.user_id=p.user_id
                             AND b.member_status='BLOCKED')
              AND NOT EXISTS(SELECT 1 FROM club_member_binding b JOIN club_tenant c ON c.club_id=b.club_id
                             WHERE b.user_id=p.user_id AND b.member_status='JOINED' AND c.is_official_demo=0)))
        """;
    static final String DEMO="""
        SELECT o.club_id,o.order_id orderId,CONCAT('D',o.order_id) orderNo,o.channel,o.sku_id skuId,o.title,
          o.sku_name skuName,o.status,o.urgent,o.quantity,o.amount_cents-o.returned_cents amountCents,
          o.paid_at paidAt,o.designation playerId,o.created_at createdAt,o.buyer buyerId,pr.game gameName,0 designated
        FROM demo_order o JOIN product_sku sk USING(club_id,sku_id) JOIN product pr USING(club_id,product_id)
        WHERE o.club_id=? AND o.status='WAIT_GRAB' AND o.reserved_cents=0
        """;
    static final String TRADE="""
        SELECT o.club_id,o.order_id orderId,o.order_no orderNo,o.order_status status,o.is_urgent urgent,
          o.pay_amount_cents-o.refunded_online_cents amountCents,o.paid_at paidAt,o.customer_user_id buyerId,
          o.product_snapshot_json->>'$.title' title,o.product_snapshot_json->>'$.name' skuName,
          o.primary_player_profile_id playerId,pr.game gameName,COALESCE(o.primary_player_profile_id,0) designated
        FROM trd_order o JOIN product pr USING(club_id,product_id)
        WHERE o.club_id=? AND o.order_status='WAIT_GRAB' AND o.refund_pending_cents=0
        """;
    private List<Map<String,Object>> offers(long club,long profile,boolean demo,Long order,boolean locked) {
        String select=(demo?DEMO:TRADE)+(order==null?"":" AND o.order_id=?");
        String sql="""
            SELECT q.orderId,q.orderNo,q.title,q.skuName,q.status,q.urgent,q.amountCents,q.paidAt,q.playerId,q.gameName,
             COALESCE(x.high_value_remind_enabled AND q.amountCents>=x.high_value_threshold_cents,0) highValue,
             COALESCE(x.urgent_remind_enabled AND q.urgent,0) priority
            FROM (
            """+select+"""
            ) q JOIN club_player_profile p USING(club_id)
            JOIN usr_account u ON u.user_id=p.user_id JOIN club_tenant t ON t.club_id=p.club_id
            JOIN usr_player_global_busy_state g ON g.user_id=p.user_id
            LEFT JOIN club_dispatch_push_policy x ON x.club_id=p.club_id
            WHERE p.player_profile_id=? AND p.user_id<>q.buyerId AND q.designated IN (0,p.player_profile_id)
            AND (g.active_serving_count=0 OR g.serving_club_id=p.club_id)
            AND NOT EXISTS (SELECT 1 FROM player_team_member m WHERE m.club_id=p.club_id AND m.order_id=q.orderId
                AND m.player_profile_id=p.player_profile_id AND m.status='REPLACED')
            AND (
              x.club_id IS NULL OR x.dispatch_mode='ALL_INSTANT' OR q.designated=p.player_profile_id
              OR (x.high_value_remind_enabled=1 AND q.amountCents>=x.high_value_threshold_cents)
              OR (x.urgent_remind_enabled=1 AND q.urgent=1)
              OR TIMESTAMPDIFF(SECOND,q.paidAt,UTC_TIMESTAMP(3)) >= x.ungrabbed_escalate_sec *
                 COALESCE((SELECT tier.pos-1 FROM JSON_TABLE(COALESCE(x.tiers_json,JSON_ARRAY()),'$[*]'
                     COLUMNS(pos FOR ORDINALITY,lvl BIGINT PATH '$')) tier WHERE tier.lvl=p.level_id LIMIT 1),JSON_LENGTH(x.tiers_json),0))
            AND
            """+QUALIFIED+(locked?LOCKED_SCOPE:"")+" ORDER BY priority DESC,highValue DESC,q.paidAt LIMIT 100";
        return order==null?db.list(sql,club,profile):db.list(sql,club,order,profile);
    }
    List<Map<String,Object>> hall(long club,long profile,boolean demo){return offers(club,profile,demo,null,false);}
    boolean eligible(long club,long profile,long order,boolean demo){return !offers(club,profile,demo,order,false).isEmpty();}

    private JsonNode parse(Object raw) {
        try{return json.readTree(Objects.toString(raw,"{}"));}catch(Exception e){throw fail(40907);}
    }
    static boolean quiet(String now,String start,String end){
        return start.compareTo(end)<0 ? now.compareTo(start)>=0 && now.compareTo(end)<0
            : now.compareTo(start)>=0 || now.compareTo(end)<0;
    }
    Object announcements(long club,long player){return announcements(club,player,false);}
    Object lockedAnnouncements(long club,long player){return announcements(club,player,true);}
    private Object announcements(long club,long player,boolean locked) {
        var pref=db.find("""
            SELECT t.club_name,t.is_official_demo,x.voice_template,f.master_push_enabled,f.player_voice_enabled,
             f.dnd_enabled,f.dnd_start_time,f.dnd_end_time,f.player_listen_games_json,f.category_settings_json,
             COALESCE(f.player_min_amount_cents,0) minCents,
             DATE_FORMAT(UTC_TIMESTAMP()+INTERVAL 8 HOUR,'%H:%i') wallClock,
             COALESCE(TIMESTAMPDIFF(MICROSECOND,UTC_TIMESTAMP(3),p.next_duty_at) DIV 1000,60000) remainingMs
            FROM club_player_profile p JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
             LEFT JOIN usr_push_preference f ON f.club_id=p.club_id AND f.user_id=p.user_id AND f.role_scope='BOOSTER'
             LEFT JOIN club_dispatch_push_policy x ON x.club_id=p.club_id
            WHERE p.club_id=? AND p.player_profile_id=? AND
            """+QUALIFIED+(locked?LOCKED_SCOPE:""),club,player);
        if(pref==null)return Map.of("on",false,"offers",List.of());
        boolean disabled=pref.get("master_push_enabled")!=null &&
            (!flag(pref,"master_push_enabled") || !flag(pref,"player_voice_enabled"));
        if(locked && disabled)return Map.of("on",false,"offers",List.of());
        boolean muted=disabled || flag(pref,"dnd_enabled") &&
            quiet(pref.get("wallClock").toString(),pref.get("dnd_start_time").toString(),pref.get("dnd_end_time").toString());
        JsonNode games=parse(pref.get("player_listen_games_json")),categories=parse(pref.get("category_settings_json"));
        var rows=offers(club,player,flag(pref,"is_official_demo"),null,locked);
        for(var row:rows) {
            boolean force=flag(row,"priority")||flag(row,"highValue");
            boolean match=games.isEmpty();
            for(var game:games)if(game.asText().equals(row.get("gameName")))match=true;
            String category=row.get("playerId")==null?"hall":"assign";
            if(muted || !"VOICE_TTS".equals(categories.path(category).asText("VOICE_TTS"))
                    || !force && (!match || num(row,"amountCents")<num(pref,"minCents")))continue;
            String voice=Objects.toString(pref.get("voice_template"),"有新订单，{gameName}，{amountYuan}元")
                .replace("{clubName}",pref.get("club_name").toString()).replace("{gameName}",row.get("gameName").toString())
                .replace("{amountYuan}",java.math.BigDecimal.valueOf(num(row,"amountCents"),2).toPlainString());
            row.put("voice",(flag(row,"priority")?"加急，":"")+(flag(row,"highValue")?"高价单，":"")+voice);
        }
        Object result=locked?rows.stream().map(row->Map.of("orderId",row.get("orderId"),
            "permitted",row.containsKey("voice"),"assigned",row.get("playerId") instanceof Number assigned && assigned.longValue()>0)).toList():rows;
        return Map.of("on",true,"remainingMs",pref.get("remainingMs"),"offers",result);
    }
}
