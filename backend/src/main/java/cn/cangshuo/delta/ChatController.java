package cn.cangshuo.delta;

import java.sql.SQLException;
import java.util.*;
import java.util.function.Supplier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.SupportChat.ON_DUTY;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@Access(MEMBER)
class ChatController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final ApplicationEventPublisher events;
    private static final String USER="/api/v1/conversations", STAFF="/merchant-api/v1/conversations";
    private final SupportChat supportChat;
    ChatController(Db db,Session s,Writes writes,ApplicationEventPublisher events,SupportChat supportChat) {
        this.supportChat=supportChat;
        this.db=db;this.s=s;this.writes=writes;this.events=events;
    }
    enum Channel { DIRECT, PRESALE, AFTERSALE }
    record Direct(@Pattern(regexp="[0-9]{7,8}") String bossShortId,@Positive Long playerId,Channel channel) {}
    record Message(@NotBlank @Size(max=64) String clientMessageId,@Size(max=2000) String body,
        @Positive Long mediaId,@Positive Long productId,@Positive Long orderId) {}
    record NewMessage(long club,long conversation,long messageId) {}
    record Score(@Min(1) @Max(5) int stars) {}
    record Read(@PositiveOrZero long messageId) {}

    @PostMapping(USER) @Access(value=MEMBER,write=true)
    Api<?> direct(@Valid @RequestBody Direct body) {
        Channel channel=body.channel()==null?Channel.DIRECT:body.channel();
        boolean support=channel!=Channel.DIRECT;
        require(support?body.playerId()==null && body.bossShortId()==null:(body.bossShortId()==null)!=(body.playerId()==null),40000);
        Supplier<Long> target=()->{
            if(body.playerId()!=null) {
                // Recheck even on a retry, before returning a previous direct-conversation ID.
                // Display-only official cards cannot be resolved to a same-numbered real account.
                db.one(StoreMapper.VISIBLE_BY_ID+"""
                    AND b.member_status='JOINED' AND NOT EXISTS (
                        SELECT 1 FROM demo_talent d WHERE d.club_id=p.club_id AND t.is_official_demo=1
                    ) FOR SHARE OF p,b
                    """,s.club(),body.playerId());
            }
            return s.club();
        };
        Supplier<Object> open=()->{
            long uid=s.user();
            Map<String,Object> other;
            if(support) {
                if(channel==Channel.AFTERSALE)OpsPolicy.assertAfterSaleOpen(db,s.club(),uid);
                var existing=currentSupport(s.club(),uid,channel);
                if(existing!=null)return existing;
                other=db.find(ON_DUTY+"""
                    AND f.user_id<>? ORDER BY EXISTS(
                        SELECT 1 FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
                        WHERE c.club_id=f.club_id AND c.customer_id=? AND c.staff_user_id=f.user_id
                        AND d.channel=? AND c.closed_at IS NULL) DESC,f.staff_id LIMIT 1 FOR SHARE
                    """,s.club(),uid,uid,channel.name());
                require(other!=null,50300);
            } else other=db.one("""
                SELECT u.user_id FROM usr_account u JOIN club_member_binding b USING(user_id)
                LEFT JOIN club_player_profile p USING(club_id,user_id)
                WHERE b.club_id=? AND u.account_status='ACTIVE' AND b.member_status='JOINED' AND
                 (u.boss_short_id=? OR (p.player_profile_id=? AND p.audit_status='APPROVED' AND u.age_status='ADULT_VERIFIED'))
                """,s.club(),body.bossShortId(),body.playerId());
            long peer=num(other,"user_id");
            require(peer!=uid,40000);
            long a=Math.min(uid,peer),b=Math.max(uid,peer);
            var prior=db.find("""
                SELECT d.conversation_id conversationId,c.subject name,c.customer_id customerId
                FROM direct_chat d JOIN chat_conversation c USING(club_id,conversation_id)
                WHERE d.club_id=? AND first_user_id=? AND second_user_id=? AND d.channel=? AND d.archived_id=0 FOR UPDATE
                """,s.club(),a,b,channel.name());
            if(prior!=null) {
                require(!support || num(prior,"customerId")==uid,40907);
                return Map.of("conversationId",prior.get("conversationId"),"name",prior.get("name"),"channel",channel);
            }
            if(channel!=Channel.AFTERSALE)OpsPolicy.assertNewBusiness(db,uid);
            long cid=id();
            String name=switch(channel) { case DIRECT->"私聊";case PRESALE->"售前客服";case AFTERSALE->"售后客服"; };
            db.update("INSERT INTO chat_conversation(club_id,conversation_id,subject,customer_id,staff_user_id) VALUES(?,?,?,?,?)",
                s.club(),cid,name,support?uid:null,support?peer:null);
            db.update("INSERT INTO direct_chat(club_id,first_user_id,second_user_id,conversation_id,channel) VALUES(?,?,?,?,?)",
                s.club(),a,b,cid,channel.name());
            for(long u:List.of(a,b)) db.update("INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(?,?,?)",s.club(),cid,u);
            return Map.of("conversationId",cid,"name",name,"channel",channel);
        };
        return support?retryChat(target,body,open):writes.run(target,body,open);
    }

    // A transfer changes the active custodian, not the buyer's route back to the same case.
    // Never score a different assignee while any case for this buyer/channel is still open.
    private Map<String,Object> currentSupport(long club,long buyer,Channel channel) {
        var rows=db.list("""
            SELECT c.conversation_id conversationId,c.subject name,c.staff_user_id
            FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
            WHERE c.club_id=? AND c.customer_id=? AND d.channel=?
              AND c.closed_at IS NULL AND d.archived_id=0
            LIMIT 2 FOR UPDATE
            """,club,buyer,channel.name());
        require(rows.size()<=1,40907);
        if(rows.isEmpty())return null;
        var row=rows.getFirst();
        require(row.get("staff_user_id")!=null,40907);
        long staff=num(row,"staff_user_id"),room=num(row,"conversationId");
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR SHARE",club)!=null
            && SupportChat.assigned(db,club,staff,room,false,false),40907);
        require(db.find(ON_DUTY+" AND f.user_id=? LIMIT 1 FOR SHARE",club,staff)!=null
            || supportChat.canReplyToWebDesk(club,staff,room),50300);
        return Map.of("conversationId",room,"name",row.get("name"),"channel",channel);
    }
    @PostMapping("/api/v1/orders/{id}/conversation") @Access(value=MEMBER,write=true)
    Api<?> orderRoom(@PathVariable long id) {
        return writes.run(()->{
            OrderRooms.eligible(db,s.club(),id,s.user());
            return s.club();
        },id,()->OrderRooms.open(db,s.club(),id,s.user()));
    }

    private boolean merchant(){return s.access().value()==MERCHANT;}
    private List<Map<String,Object>> rows() {
        return db.list("""
            SELECT c.conversation_id conversationId,IF(c.customer_id IS NOT NULL AND NOT ?,c.subject,COALESCE(IF(b.member_status='JOINED',b.club_nickname,NULL),c.subject)) name,
              IF(?,u.boss_short_id,NULL) bossShortId,COALESCE(d.channel,'ORDER') channel,g.order_id orderId,c.closed_at IS NOT NULL closed,c.rating,
              lastMessage.sent_at lastAt,COALESCE(lastMessage.body,IF(lastMessage.media_id IS NULL,'','[图片]')) preview,
              (SELECT COUNT(*) FROM chat_message m WHERE m.club_id=c.club_id AND m.conversation_id=c.conversation_id
                 AND m.sender_id<>p.user_id AND m.message_id>p.last_read_id) unread
            FROM chat_participant p JOIN chat_conversation c USING(club_id,conversation_id)
            LEFT JOIN direct_chat d USING(club_id,conversation_id)
            LEFT JOIN order_chat g USING(club_id,conversation_id)
            LEFT JOIN chat_participant q ON q.club_id=p.club_id AND q.conversation_id=p.conversation_id AND q.user_id<>p.user_id
              AND d.conversation_id IS NOT NULL AND q.left_at IS NULL
            LEFT JOIN usr_account u ON u.user_id=q.user_id
            JOIN club_tenant t ON t.club_id=c.club_id
            LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=q.user_id
            LEFT JOIN chat_message lastMessage ON lastMessage.club_id=c.club_id AND lastMessage.conversation_id=c.conversation_id
              AND lastMessage.message_id>p.visible_after_id
              AND lastMessage.message_id=(SELECT MAX(m.message_id) FROM chat_message m
                 WHERE m.club_id=c.club_id AND m.conversation_id=c.conversation_id)
            WHERE p.club_id=? AND p.user_id=? AND p.left_at IS NULL
              AND ((d.conversation_id IS NOT NULL AND q.user_id IS NOT NULL) OR g.conversation_id IS NOT NULL)
              AND (%s) AND IF(?,c.staff_user_id=p.user_id AND c.customer_id=q.user_id AND q.left_at IS NULL
                AND (%s) AND d.channel IN ('PRESALE','AFTERSALE') AND d.archived_id=0 AND c.closed_at IS NULL
                AND d.first_user_id=LEAST(c.customer_id,c.staff_user_id) AND d.second_user_id=GREATEST(c.customer_id,c.staff_user_id),
                c.customer_id IS NULL OR c.customer_id=p.user_id)
            ORDER BY lastAt DESC,c.created_at DESC LIMIT 100
            """.formatted(OrderRooms.VISIBLE,SupportChat.BUYER)+(merchant()?" FOR SHARE":""),merchant(),merchant(),s.club(),s.user(),merchant());
    }
    @GetMapping(USER)
    Api<?> inbox(){return ok(rows());}
    @GetMapping(STAFF) @Access(value=MERCHANT,permission="cs.lock")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4)
    public Api<?> queue(){
        var desk=supportChat.lockStaff(s.club(),s.user());
        var queued=rows();
        supportChat.observe(desk,s.club());
        return ok(queued);
    }

    // 双方可能同时锁住自己的账号，再为同一会话复验对方。只重试已确定回滚的 MySQL 死锁；
    // 整个 Writes 事务重新鉴权、使用原幂等键。这里只做数据库写，游标通知仅在提交后发送。
    private static final class Attempt implements TransactionSynchronization {
        boolean rolledBack;
        @Override public void afterCompletion(int status) { rolledBack=status==STATUS_ROLLED_BACK; }
    }
    private static boolean deadlock(DataAccessException error) {
        for(Throwable cause=error;cause!=null;cause=cause.getCause())
            if(cause instanceof SQLException sql)
                return sql.getErrorCode()==1213 && "40001".equals(sql.getSQLState());
        return false;
    }
    private Api<?> writeRoom(long id,boolean closing,Object input,Supplier<Object> work) {
        return retryChat(()->target(id,closing),input,work);
    }
    private Api<?> retryChat(Supplier<Long> target,Object input,Supplier<Object> work) {
        for(int attempt=1;;attempt++) {
            var tx=new Attempt();
            try {
                return writes.run(()->{
                    TransactionSynchronizationManager.registerSynchronization(tx);
                    return target.get();
                },input,work);
            } catch(DataAccessException error) {
                if(attempt>=3 || !tx.rolledBack || TransactionSynchronizationManager.isActualTransactionActive()
                        || !deadlock(error)) throw error;
            }
        }
    }

    // 在幂等键回放之前也要重新确认授权；按账号、店内角色、会话顺序锁定。
    private long target(long id,boolean closing) {
        if(merchant()) {
            var desk=supportChat.lockStaff(s.club(),s.user());
            require(SupportChat.assigned(db,s.club(),s.user(),id,closing,true),40400);
            if(!closing)supportChat.observe(desk,s.club());
        } else access(id,true);
        return s.club();
    }

    private Map<String,Object> access(long id,boolean write) {
        return db.one("""
            SELECT c.subject name,c.staff_user_id,c.closed_at IS NOT NULL closed,c.rating,COALESCE(d.channel,'ORDER') channel,
                g.order_id orderId
            FROM chat_conversation c JOIN chat_participant p USING(club_id,conversation_id)
            LEFT JOIN direct_chat d USING(club_id,conversation_id)
            LEFT JOIN order_chat g USING(club_id,conversation_id)
            WHERE c.club_id=? AND c.conversation_id=? AND p.user_id=? AND p.left_at IS NULL
            AND (d.conversation_id IS NOT NULL OR g.conversation_id IS NOT NULL)
            AND IF(?,c.staff_user_id=p.user_id,c.customer_id IS NULL OR c.customer_id=p.user_id)
            AND (%s)
            """.formatted(OrderRooms.VISIBLE)+(write?"FOR UPDATE":"FOR SHARE"),s.club(),id,s.user(),merchant());
    }
    @GetMapping(USER+"/{id}")
    Api<?> details(@PathVariable long id) {
        var row=access(id,false);
        row.remove("staff_user_id");
        return ok(row);
    }
    @GetMapping(STAFF+"/{id}/messages") @Access(value=MERCHANT,permission="cs.lock")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4)
    public Api<?> staffMessages(@PathVariable long id,@RequestParam(defaultValue="0") long after,
        @RequestParam(defaultValue="0") long before,@RequestParam(defaultValue="false") boolean latest) {
        require(after>=0 && before>=0 && !(before>0 && after>0) && (!latest || (after==0 && before==0)),40000);
        var desk=supportChat.lockStaff(s.club(),s.user());
        require(SupportChat.assigned(db,s.club(),s.user(),id,false,false),40400);
        var messages=page(id,after,before,latest);
        supportChat.observe(desk,s.club());
        return messages;
    }
    @GetMapping(USER+"/{id}/messages")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4)
    public Api<?> messages(@PathVariable long id,@RequestParam(defaultValue="0") long after) {
        require(after>=0,40000);
        access(id,false);
        return page(id,after,0,false);
    }
    private Api<?> page(long id,long after,long before,boolean latest) {
        boolean descending=latest || before>0;
        String cursor=before>0?" AND m.message_id<?":" AND m.message_id>?";
        var messages=db.list("""
            SELECT m.message_id messageId,m.body,m.sent_at sentAt,(m.sender_id=?) mine,f.mime_type mime,
             CONCAT(?,m.club_id,'/',m.media_id) url,m.product_id productId,m.order_id orderId,
             CASE WHEN g.buyer_id=m.sender_id THEN '下单人'
                  WHEN g.order_id IS NOT NULL THEN COALESCE(pr.stage_nickname,'服务达人')
                  WHEN c.customer_id IS NOT NULL AND c.customer_id<>m.sender_id THEN '客服' END senderLabel
            FROM chat_message m LEFT JOIN media_file f USING(club_id,media_id)
            JOIN chat_participant p ON p.club_id=m.club_id AND p.conversation_id=m.conversation_id
            JOIN chat_conversation c ON c.club_id=m.club_id AND c.conversation_id=m.conversation_id
            LEFT JOIN order_chat g ON g.club_id=m.club_id AND g.conversation_id=m.conversation_id
            LEFT JOIN club_player_profile pr ON pr.club_id=g.club_id AND pr.user_id=m.sender_id AND pr.audit_status='APPROVED'
            WHERE p.user_id=? AND p.left_at IS NULL AND m.message_id>p.visible_after_id
              AND m.club_id=? AND m.conversation_id=?
            """+cursor+" ORDER BY m.message_id "+(descending?"DESC":"ASC")+" LIMIT 100",
            s.user(),merchant()?"/merchant-api/v1/club/media/":"/api/v1/club/media/",s.user(),s.club(),id,before>0?before:after);
        if(descending) Collections.reverse(messages);
        return ok(messages);
    }

    @PostMapping(STAFF+"/{id}/read") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> staffRead(@PathVariable long id,@Valid @RequestBody Read body){return read(id,body);}
    @PostMapping(USER+"/{id}/read") @Access(value=MEMBER,write=true)
    Api<?> read(@PathVariable long id,@Valid @RequestBody Read body) {
        return writeRoom(id,false,List.of(id,body),()->{
            access(id,true);
            db.update("""
                UPDATE chat_participant SET last_read_id=GREATEST(last_read_id,LEAST(?,(
                    SELECT COALESCE(MAX(message_id),0) FROM chat_message WHERE club_id=? AND conversation_id=?)))
                WHERE club_id=? AND conversation_id=? AND user_id=?
                """,body.messageId(),s.club(),id,s.club(),id,s.user());
            return Map.of("read",true);
        });
    }
    @PostMapping(USER+"/read-all") @Access(value=MEMBER,write=true)
    Api<?> readAll() {
        return writes.run("all",()->db.update("""
            UPDATE chat_participant p JOIN chat_conversation c USING(club_id,conversation_id)
            SET p.last_read_id=GREATEST(p.last_read_id,(SELECT COALESCE(MAX(m.message_id),0)
                FROM chat_message m WHERE m.club_id=p.club_id AND m.conversation_id=p.conversation_id))
            WHERE p.club_id=? AND p.user_id=? AND p.left_at IS NULL AND (c.customer_id IS NULL OR c.customer_id=p.user_id)
              AND (%s)
            """.formatted(OrderRooms.VISIBLE),s.club(),s.user()));
    }

    @PostMapping(STAFF+"/{id}/messages") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> staffSend(@PathVariable long id,@RequestBody @Valid Message msg){return send(id,msg);}
    @PostMapping(USER+"/{id}/messages") @Access(value=MEMBER,write=true)
    Api<?> send(@PathVariable long id,@RequestBody @Valid Message msg){
        return writeRoom(id,false,List.of(id,msg),()->{
            var room=access(id,true);
            require(!flag(room,"closed"),40907);
            // A merchant sender is already locked and matched to the current assignment in target().
            // A native buyer can reply to an assigned desk that was actually observed in this same club.
            if(!merchant() && room.get("staff_user_id")!=null) {
                long recipient=num(room,"staff_user_id");
                require(db.find(ON_DUTY+" AND f.user_id=? FOR SHARE",s.club(),recipient)!=null
                    || supportChat.canReplyToWebDesk(s.club(),recipient,id),50300);
            }
            String text=Objects.toString(msg.body(),"").strip();
            int extras=(msg.mediaId()!=null?1:0)+(msg.productId()!=null?1:0)+(msg.orderId()!=null?1:0);
            require(extras==0?!text.isEmpty():extras==1 && text.isEmpty(),40000);
            OpsPolicy.assertSend(db,s,id,"AFTERSALE".equals(room.get("channel")),text,extras);
            if(msg.mediaId()!=null) MediaController.requireImage(db,s.club(),s.user(),msg.mediaId(),"CHAT");
            // A Web support agent is not a customer catalog client. These
            // merchant cards target the Android storefront, as proxy orders do.
            String cardClient=merchant() && "MERCHANT_WEB".equals(s.client())?"APP_ANDROID":s.client();
            if(msg.productId()!=null) text="[商品] "+db.one("SELECT p.title "+StoreController.ADMITTED+
                " AND p.product_id=? LIMIT 1",s.club(),cardClient,msg.productId()).get("title");
            if(msg.orderId()!=null) {
                require(!merchant() && room.get("staff_user_id")!=null,40302);
                boolean demo=db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1",s.club())!=null;
                var order=db.one(demo?"SELECT title FROM demo_order WHERE club_id=? AND buyer=? AND order_id=?":
                    "SELECT product_snapshot_json->>'$.title' title FROM trd_order WHERE club_id=? AND customer_user_id=? AND order_id=?",
                    s.club(),s.user(),msg.orderId());
                text="[订单] "+order.get("title");
            }
            long mid=db.number("SELECT COALESCE(MAX(message_id),0)+1 FROM chat_message WHERE club_id=? AND conversation_id=? FOR UPDATE",s.club(),id);
            db.update("""
                INSERT INTO chat_message(club_id,conversation_id,message_id,sender_id,client_message_id,body,media_id,product_id,order_id)
                VALUES(?,?,?,?,?,?,?,?,?)
                """,s.club(),id,mid,s.user(),msg.clientMessageId(),text.isEmpty()?null:text,msg.mediaId(),msg.productId(),msg.orderId());
            events.publishEvent(new NewMessage(s.club(),id,mid));
            return Map.of("messageId",mid);
        });
    }

    @PostMapping(STAFF+"/{id}/close") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> staffClose(@PathVariable long id){return close(id);}
    @PostMapping(USER+"/{id}/close") @Access(value=MEMBER,write=true)
    Api<?> close(@PathVariable long id){
        return writeRoom(id,true,id,()->{
            var room=access(id,true);
            require(room.get("staff_user_id")!=null && !flag(room,"closed"),40907);
            db.update("UPDATE chat_conversation SET closed_at=UTC_TIMESTAMP(3) WHERE club_id=? AND conversation_id=?",s.club(),id);
            db.update("UPDATE direct_chat SET archived_id=conversation_id WHERE club_id=? AND conversation_id=?",s.club(),id);
            events.publishEvent(new NewMessage(s.club(),id,0));
            return Map.of("closed",true);
        });
    }
    @PostMapping(USER+"/{id}/rating") @Access(value=MEMBER,write=true)
    Api<?> rate(@PathVariable long id,@Valid @RequestBody Score body) {
        return writes.run(List.of(id,body),()->{
            access(id,true);
            require(db.update("""
                UPDATE chat_conversation SET rating=? WHERE club_id=? AND conversation_id=? AND customer_id=?
                AND closed_at IS NOT NULL AND rating IS NULL
                """,body.stars(),s.club(),id,s.user())==1,40907);
            return Map.of("rating",body.stars());
        });
    }
}
