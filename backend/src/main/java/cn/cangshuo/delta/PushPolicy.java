package cn.cangshuo.delta;

import java.time.LocalDateTime;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Db.*;

// 从短窗口内仍有效的业务事实产生候选。入队、领用和网络发送前使用同一授权与偏好判断。
@Service
final class PushPolicy {
    record Event(String category,long id,String revision,boolean silent) {}
    private final Db db;
    private final Gateway gateway;
    private final BoosterShifts boosters;
    private final ObjectMapper json;
    PushPolicy(Db db,Gateway gateway,BoosterShifts boosters,ObjectMapper json) {
        this.db=db; this.gateway=gateway; this.boosters=boosters; this.json=json;
    }

    boolean permitted(long club,long user,String role,String privacy) {
        if(!gateway.canVisit(user,club) || gateway.maintenance()) return false;
        if(db.find("""
            SELECT 1 FROM plat_system_config p WHERE p.config_key='privacy_version' AND BINARY p.config_value=BINARY ?
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request WHERE pending_user_id=?)
              AND NOT EXISTS(SELECT 1 FROM club_member_binding WHERE club_id=? AND user_id=? AND mute_notifications<>0)
              AND NOT EXISTS(SELECT 1 FROM usr_push_preference WHERE club_id=? AND user_id=? AND role_scope=?
                    AND master_push_enabled=0)
            """,privacy,user,club,user,club,user,role)==null) return false;
        return switch(role) {
            case "PLAYER" -> true;
            case "MERCHANT" -> db.find("""
                SELECT 1 FROM club_staff s JOIN club_staff_role_rel x USING(club_id,staff_id)
                JOIN club_role r USING(club_id,role_id) WHERE s.club_id=? AND s.user_id=? AND s.staff_status='ACTIVE'
                AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('staff.duty')) LIMIT 1
                """,club,user)!=null;
            case "BOOSTER" -> db.find("""
                SELECT 1 FROM club_player_profile p JOIN usr_account a USING(user_id)
                WHERE p.club_id=? AND p.user_id=? AND p.audit_status='APPROVED' AND a.age_status='ADULT_VERIFIED'
                """,club,user)!=null;
            default -> false;
        };
    }

    private boolean merchant(long club,long user,String permission,String scope) {
        return db.find("""
            SELECT 1 FROM club_staff s JOIN club_staff_role_rel x USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE s.club_id=? AND s.user_id=? AND s.staff_status='ACTIVE' AND s.work_duty_status='ON_DUTY'
              AND NOT EXISTS(SELECT 1 FROM merchant_shift h WHERE h.club_id=s.club_id AND h.staff_id=s.staff_id
                AND h.state='STARTED' AND h.end_at<=UTC_TIMESTAMP(3))
            GROUP BY s.staff_id
            HAVING MAX(JSON_CONTAINS(r.permissions_json,JSON_QUOTE(?)))=1
              AND MAX(JSON_CONTAINS(r.push_event_scopes_json,JSON_QUOTE(?)))=1
            """,club,user,permission,scope)!=null;
    }

    private JsonNode parse(Object raw,String fallback) {
        try { return json.readTree(Objects.toString(raw,fallback)); }
        catch(Exception invalid) { throw new IllegalStateException("Invalid push preference"); }
    }

    private static LocalDateTime time(Object value) {
        return value instanceof java.sql.Timestamp t?t.toLocalDateTime():(LocalDateTime)value;
    }

    List<Event> events(Map<String,Object> device) {
        long club=num(device,"club_id"),user=num(device,"user_id");
        String role=device.get("role_scope").toString();
        if(!permitted(club,user,role,device.get("privacy_version").toString())) return List.of();
        if(device.get("verified_at")==null)
            return List.of(new Event("verify",num(device,"device_id"),"1",true));
        var prefs=db.one("""
            SELECT t.is_official_demo,p.category_settings_json,p.player_listen_games_json,p.player_voice_enabled,
              COALESCE(p.player_min_amount_cents,0) minCents,p.dnd_enabled,p.dnd_start_time,p.dnd_end_time,
              DATE_FORMAT(UTC_TIMESTAMP()+INTERVAL 8 HOUR,'%H:%i') wallClock
            FROM club_tenant t LEFT JOIN usr_push_preference p ON p.club_id=t.club_id AND p.user_id=? AND p.role_scope=?
            WHERE t.club_id=? AND t.club_status='ACTIVE' AND COALESCE(p.master_push_enabled,1)=1
            """,user,role,club);
        if(flag(prefs,"dnd_enabled") && BoosterShifts.quiet(prefs.get("wallClock").toString(),
            prefs.get("dnd_start_time").toString(),prefs.get("dnd_end_time").toString())) return List.of();
        var categories=parse(prefs.get("category_settings_json"),"{}");
        if(!categories.isObject()) return List.of();
        boolean demo=flag(prefs,"is_official_demo");
        var found=new ArrayList<Event>();
        var start=time(device.get("verified_at"));
        var since=db.jdbcTime().minusSeconds(90);
        if(start.isAfter(since)) since=start;
        if("PLAYER".equals(role) || "MERCHANT".equals(role) && merchant(club,user,"cs.lock","chat")) {
            for(var message:db.list("""
                SELECT m.conversation_id,m.message_id FROM chat_participant p
                JOIN chat_conversation c USING(club_id,conversation_id)
                JOIN direct_chat dc USING(club_id,conversation_id)
                JOIN chat_message m USING(club_id,conversation_id)
                JOIN chat_participant sender ON sender.club_id=m.club_id AND sender.conversation_id=m.conversation_id
                  AND sender.user_id=m.sender_id AND sender.left_at IS NULL
                JOIN usr_account a ON a.user_id=m.sender_id AND a.account_status='ACTIVE'
                WHERE p.club_id=? AND p.user_id=? AND p.left_at IS NULL AND c.closed_at IS NULL
                  AND dc.archived_id=0 AND m.sent_at>=? AND m.sender_id<>p.user_id AND m.message_id>p.last_read_id
                  AND dc.first_user_id=LEAST(p.user_id,m.sender_id) AND dc.second_user_id=GREATEST(p.user_id,m.sender_id)
                  AND ((dc.channel='DIRECT' AND c.customer_id IS NULL AND c.staff_user_id IS NULL)
                    OR (dc.channel IN ('PRESALE','AFTERSALE')
                      AND ((c.customer_id=p.user_id AND c.staff_user_id=m.sender_id)
                        OR (c.customer_id=m.sender_id AND c.staff_user_id=p.user_id))))
                  AND ((c.staff_user_id=m.sender_id AND EXISTS(
                      SELECT 1 FROM club_staff s JOIN club_staff_role_rel sr USING(club_id,staff_id)
                      JOIN club_role r USING(club_id,role_id) WHERE s.club_id=m.club_id AND s.user_id=m.sender_id
                      AND s.staff_status='ACTIVE' AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('cs.lock'))))
                    OR ((c.staff_user_id IS NULL OR c.customer_id=m.sender_id) AND (
                      (? AND NOT EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id
                        AND b.user_id=m.sender_id AND b.member_status='BLOCKED') AND NOT EXISTS(
                        SELECT 1 FROM club_member_binding z JOIN club_tenant tenant USING(club_id)
                        WHERE z.user_id=m.sender_id AND z.member_status='JOINED' AND tenant.is_official_demo=0))
                      OR (NOT ? AND EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id
                        AND b.user_id=m.sender_id AND b.member_status='JOINED')))))
                  AND IF(?,c.staff_user_id=p.user_id,c.customer_id IS NULL OR c.customer_id=p.user_id)
                ORDER BY m.sent_at DESC LIMIT 40
                """,club,user,since,demo,demo,"MERCHANT".equals(role))) {
                add(found,categories,"chat",num(message,"conversation_id"),message.get("message_id").toString());
            }
        }

        if("PLAYER".equals(role)) {
            if(demo) {
                for(var row:db.list("""
                    SELECT e.order_id,e.event_id,e.event_type FROM demo_order o JOIN demo_event e USING(club_id,order_id)
                    WHERE o.club_id=? AND o.buyer=? AND e.created_at>=? AND e.actor<>? ORDER BY e.created_at DESC LIMIT 40
                    """,club,user,since,user)) {
                    String category=Set.of("PENDING_FIRST","PENDING_FINAL","REJECTED","RETURNED").contains(row.get("event_type"))
                        ?"refund":"order";
                    add(found,categories,category,num(row,"order_id"),row.get("event_id").toString());
                }
            } else {
                for(var row:db.list("""
                    SELECT order_id,order_status FROM trd_order WHERE club_id=? AND customer_user_id=?
                      AND updated_at>=? AND order_status NOT IN ('WAIT_PAY','REFUNDED') ORDER BY updated_at DESC LIMIT 40
                    """,club,user,since))
                    add(found,categories,"order",num(row,"order_id"),row.get("order_status").toString());
                for(var row:db.list("""
                    SELECT refund_id,refund_status FROM trd_order_refund WHERE club_id=? AND customer_user_id=?
                      AND updated_at>=? AND refund_status IN ('REJECTED','SUCCEEDED','FAILED') ORDER BY updated_at DESC LIMIT 40
                    """,club,user,since))
                    add(found,categories,"refund",num(row,"refund_id"),row.get("refund_status").toString());
            }
        } else if("BOOSTER".equals(role)) {
            var games=parse(prefs.get("player_listen_games_json"),"[]");
            if(!games.isArray()) return List.of();
            long profile=db.number("SELECT player_profile_id FROM club_player_profile WHERE club_id=? AND user_id=?",club,user);
            for(var row:boosters.hall(club,profile,demo)) {
                if(row.get("paidAt")==null || time(row.get("paidAt")).isBefore(start)) continue;
                boolean matched=games.isEmpty();
                for(var game:games) if(game.asText().equals(row.get("gameName"))) matched=true;
                if(!flag(row,"priority") && !flag(row,"highValue") && (!matched || num(row,"amountCents")<num(prefs,"minCents")))continue;
                String category=row.get("playerId")==null?"hall":"assign";
                if("VOICE_TTS".equals(categories.path(category).asText("VOICE_TTS")) && prefs.get("player_voice_enabled")!=null
                   && !flag(prefs,"player_voice_enabled")) continue;
                add(found,categories,category,num(row,"orderId"),"1");
            }
        } else if(!demo && merchant(club,user,"dispatch.write","dispatch")) {
            for(var row:db.list("""
                SELECT o.order_id FROM trd_order o JOIN club_dispatch_push_policy x USING(club_id)
                 WHERE o.club_id=? AND o.order_status='WAIT_GRAB' AND o.refund_pending_cents=0 AND o.paid_at>=?
                  AND o.customer_user_id<>? AND TIMESTAMPDIFF(SECOND,o.paid_at,UTC_TIMESTAMP(3))>=x.ungrabbed_escalate_sec
                 ORDER BY o.paid_at DESC LIMIT 40
                """,club,start,user))
                add(found,categories,"dispatch",num(row,"order_id"),"1");
        }
        return found;
    }

    private static void add(List<Event> found,JsonNode categories,String category,long id,String revision) {
        String fallback=("hall".equals(category)||"assign".equals(category))?"VOICE_TTS":"SOUND_VIBRATE";
        String mode=categories.has(category)?categories.path(category).asText(""):fallback;
        if(Set.of("SOUND_VIBRATE","VOICE_TTS","SILENT_BANNER").contains(mode))
            found.add(new Event(category,id,revision,"SILENT_BANNER".equals(mode)));
    }
}
