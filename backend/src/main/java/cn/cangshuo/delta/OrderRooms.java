package cn.cangshuo.delta;

import java.util.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.Api.*;

/** The caller holds the order row from checkout, assignment, replacement or explicit opening. */
final class OrderRooms {
    private OrderRooms() {}

    // Additional live qualification for order rooms only. A roster display card or designation
    // does not grant a conversation. Support and direct conversations keep their own policy.
    static final String VISIBLE="""
        NOT EXISTS(
          SELECT 1 FROM order_chat g JOIN club_tenant t USING(club_id)
          WHERE g.club_id=p.club_id AND g.conversation_id=p.conversation_id AND (
             t.is_official_demo<>(g.demo_id IS NOT NULL) OR
             (p.user_id<>g.buyer_id AND NOT EXISTS(
               SELECT 1 FROM club_player_profile pr JOIN usr_account a USING(user_id)
               WHERE pr.club_id=g.club_id AND pr.user_id=p.user_id AND pr.audit_status='APPROVED'
                 AND a.account_status='ACTIVE' AND a.age_status='ADULT_VERIFIED'
                 AND (EXISTS(SELECT 1 FROM chat_conversation c WHERE c.club_id=g.club_id
                          AND c.conversation_id=g.conversation_id AND c.closed_at IS NOT NULL)
                   OR EXISTS(SELECT 1 FROM order_player w WHERE w.club_id=g.club_id AND w.order_id=g.trade_id
                          AND w.player_profile_id=pr.player_profile_id AND w.state IN ('SERVING','COMPLETED'))
                   OR EXISTS(SELECT 1 FROM demo_order d WHERE d.club_id=g.club_id AND d.order_id=g.demo_id
                          AND d.worker=p.user_id AND d.status IN ('SERVING','WAIT_ACCEPT','COMPLETED'))
                   OR EXISTS(SELECT 1 FROM player_team_member m JOIN player_team tm USING(club_id,order_id)
                          WHERE m.club_id=g.club_id AND tm.demo_id=g.demo_id AND m.user_id=p.user_id
                          AND m.status IN ('SERVING','COMPLETED')))))))
        """;

    static void create(Db db,long club,long order,long buyer,boolean demo,boolean closed) {
        long room=id();
        String tail=Long.toString(order);
        db.update("""
            INSERT INTO chat_conversation(club_id,conversation_id,subject,closed_at)
            VALUES(?,?,?,IF(?,UTC_TIMESTAMP(3),NULL))
            """,club,room,"订单协同 · "+tail.substring(Math.max(0,tail.length()-6)),closed);
        db.update("""
            INSERT INTO order_chat(club_id,order_id,trade_id,demo_id,buyer_id,conversation_id)
            VALUES(?,?,?,?,?,?)
            """,club,order,demo?null:order,demo?order:null,buyer,room);
        db.update("INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(?,?,?)",club,room,buyer);
    }

    // The real assignment ledger is authoritative. An invited or accepted but not-yet-started
    // teammate is not a participant. Demo's single worker need not have a player_team row.
    private static Set<Long> workers(Db db,long club,long order,boolean demo) {
        var current=new TreeSet<Long>();
        if(demo) {
            var lead=db.find("""
                SELECT worker FROM demo_order WHERE club_id=? AND order_id=? AND worker IS NOT NULL
                  AND status IN ('SERVING','WAIT_ACCEPT','COMPLETED')
                """,club,order);
            if(lead!=null) current.add(num(lead,"worker"));
        }
        for(var row:db.list(demo?"""
            SELECT m.user_id FROM player_team_member m JOIN player_team t USING(club_id,order_id)
            WHERE m.club_id=? AND t.demo_id=? AND m.status IN ('SERVING','COMPLETED')
            """:"""
            SELECT p.user_id FROM order_player o JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE o.club_id=? AND o.order_id=? AND o.state IN ('SERVING','COMPLETED')
            """,club,order)) current.add(num(row,"user_id"));
        return current;
    }

    static void sync(Db db,long club,long order,boolean demo) {
        var binding=db.find("""
            SELECT g.conversation_id,g.buyer_id,g.demo_id FROM order_chat g JOIN chat_conversation c USING(club_id,conversation_id)
            WHERE g.club_id=? AND g.order_id=? AND c.closed_at IS NULL FOR UPDATE
            """,club,order);
        if(binding==null) return; // Pre-existing orders can open their own room on demand.
        require((binding.get("demo_id")!=null)==demo,40907);
        long room=num(binding,"conversation_id");
        Set<Long> members=workers(db,club,order,demo);
        members.add(num(binding,"buyer_id"));
        for(var row:db.list("""
            SELECT user_id FROM chat_participant WHERE club_id=? AND conversation_id=? AND left_at IS NULL
            ORDER BY user_id FOR UPDATE
            """,club,room)) {
            long user=num(row,"user_id");
            if(!members.remove(user)) db.update("""
                UPDATE chat_participant SET left_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND conversation_id=? AND user_id=?
                """,club,room,user);
        }
        if(members.isEmpty()) return;
        long floor=db.number("SELECT COALESCE(MAX(message_id),0) FROM chat_message WHERE club_id=? AND conversation_id=?",club,room);
        for(long user:members) db.update("""
            INSERT INTO chat_participant(club_id,conversation_id,user_id,last_read_id,visible_after_id)
            VALUES(?,?,?,?,?) AS n ON DUPLICATE KEY UPDATE left_at=NULL,
              last_read_id=n.last_read_id,visible_after_id=n.visible_after_id
            """,club,room,user,floor,floor);
    }

    static void eligible(Db db,long club,long order,long user) {
        boolean demo=flag(db.one("SELECT is_official_demo FROM club_tenant WHERE club_id=? AND club_status='ACTIVE'",club),
            "is_official_demo");
        var source=db.one(demo?
            "SELECT buyer,status FROM demo_order WHERE club_id=? AND order_id=? AND channel='DEMO_SIMULATED' FOR UPDATE":
            "SELECT customer_user_id buyer,order_status status FROM trd_order WHERE club_id=? AND order_id=? FOR UPDATE",club,order);
        long buyer=num(source,"buyer");
        if(user!=buyer) {
            require(workers(db,club,order,demo).contains(user),40400);
            db.one("""
                SELECT 1 FROM club_player_profile p JOIN usr_account u USING(user_id)
                WHERE p.club_id=? AND p.user_id=? AND p.audit_status='APPROVED' AND u.age_status='ADULT_VERIFIED' FOR SHARE
                """,club,user);
        }
    }

    static Object open(Db db,long club,long order,long user) {
        if(db.find("SELECT 1 FROM order_chat WHERE club_id=? AND order_id=?",club,order)==null) {
            boolean demo=flag(db.one("SELECT is_official_demo FROM club_tenant WHERE club_id=?",club),"is_official_demo");
            var source=db.one(demo?
                "SELECT buyer,status FROM demo_order WHERE club_id=? AND order_id=?":
                "SELECT customer_user_id buyer,order_status status FROM trd_order WHERE club_id=? AND order_id=?",club,order);
            create(db,club,order,num(source,"buyer"),demo,false);
            sync(db,club,order,demo);
            if(Set.of("COMPLETED","CANCELLED","REFUNDED").contains(source.get("status"))) db.update("""
                UPDATE chat_conversation c JOIN order_chat g USING(club_id,conversation_id)
                SET c.closed_at=UTC_TIMESTAMP(3) WHERE g.club_id=? AND g.order_id=?
                """,club,order);
        }
        return db.one("""
            SELECT g.conversation_id conversationId,'ORDER' channel,g.order_id orderId
            FROM order_chat g JOIN chat_participant p USING(club_id,conversation_id)
            WHERE g.club_id=? AND g.order_id=? AND p.user_id=? AND p.left_at IS NULL
            """,club,order,user);
    }
}
